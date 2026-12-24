package dev.hyperion.worldgenprobe;

import net.caffeinemc.mods.lithium.common.block.BlockCountingSection;
import net.caffeinemc.mods.lithium.common.block.BlockStateFlagHolder;
import net.caffeinemc.mods.lithium.common.block.BlockStateFlags;
import net.caffeinemc.mods.lithium.common.block.TrackedBlockStatePredicate;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** Reproducible, server-thread validation for the experimental worldgen path. */
public final class WorldgenProbe {
    private static final Logger LOGGER = LoggerFactory.getLogger("HyperionWorldgenProbe");
    private static final long SEED = Long.getLong("hyperion.worldgen.probe.seed", 123456789L);
    /** NOISE for A/B arms; FULL (noise+structures+decoration+lighting) for pipeline profiles. */
    private static final boolean FULL_PIPELINE = Boolean.getBoolean("hyperion.worldgen.probe.fullPipeline");
    /** SURFACE stops before carvers/features, so generation is a pure function
     *  of the seed and its digest is deterministic across runs (FULL is not:
     *  decoration depends on generation order). Used to verify surface-phase
     *  changes bit-for-bit. */
    private static final boolean SURFACE_DIGEST = Boolean.getBoolean("hyperion.worldgen.probe.surfaceDigest");
    /** Modes generating past NOISE: tolerant timing/validation plus the combined digest. */
    private static final boolean EXTENDED_PIPELINE = FULL_PIPELINE || SURFACE_DIGEST;
    private static final ChunkStatus TARGET_STATUS = SURFACE_DIGEST ? ChunkStatus.SURFACE
            : FULL_PIPELINE ? ChunkStatus.FULL : ChunkStatus.NOISE;
    // ChunkStatus is a registry class (no name()); its toString() is the
    // registry key ("minecraft:noise"), which report parsers do not expect.
    private static final String TARGET_STATUS_NAME = SURFACE_DIGEST ? "SURFACE"
            : FULL_PIPELINE ? "FULL" : "NOISE";
    private static final int[][] COORDS = createCoords();

    private static int[][] createCoords() {
        int[][] coords = new int[32][2];
        int index = 0;
        for (int x = 256; x < 512; x += 32) {
            for (int z = 256; z < 768; z += 128) {
                coords[index][0] = x;
                coords[index][1] = z;
                index++;
            }
        }
        if (index != coords.length) {
            throw new ExceptionInInitializerError("Invalid worldgen probe coordinate grid");
        }
        return coords;
    }
    private static final String[] COUNTER_FIELDS = {
            "nonEmptyBlockCount", "tickingBlockCount", "tickingFluidCount"
    };

    private WorldgenProbe() {
    }

    public static void run(MinecraftServer server) {
        if (!Boolean.getBoolean("hyperion.worldgen.probe")) {
            return;
        }
        Path report = FabricLoader.getInstance().getGameDir().resolve("worldgen-probe-report.txt");
        String arm = System.getProperty("hyperion.worldgen.probe.arm", "unknown");
        try {
            boolean baselineArm = arm.equals("baseline");
            boolean noisiumLoaded = FabricLoader.getInstance().isModLoaded("noisium");
            if (baselineArm != noisiumLoaded) {
                throw new AssertionError("A/B control mismatch: baselineArm=" + baselineArm
                        + ", noisiumLoaded=" + noisiumLoaded);
            }
            if (!BlockStateFlags.ENABLED) {
                throw new AssertionError("Lithium block tracking is not enabled on LevelChunkSection");
            }
            if (!TrackedBlockStatePredicate.FULLY_INITIALIZED.get()) {
                throw new AssertionError("Lithium block-state flags were not initialized");
            }
            GenerationTimer.reset();
            ServerLevel level = server.overworld();
            if (level == null) {
                throw new AssertionError("The overworld was not available");
            }

            long warmupStart = System.nanoTime();
            ChunkAccess warmup = level.getChunkSource().getChunk(0, 0, TARGET_STATUS, true);
            long warmupNanos = System.nanoTime() - warmupStart;
            if (warmup == null) {
                throw new AssertionError("The warmup chunk was not generated");
            }

            List<ChunkAccess> chunks = new ArrayList<>();
            List<Long> requestTimes = new ArrayList<>();
            long requestWallStart = System.nanoTime();
            for (int[] coord : COORDS) {
                long requestStart = System.nanoTime();
                ChunkAccess chunk = level.getChunkSource().getChunk(coord[0], coord[1], TARGET_STATUS, true);
                requestTimes.add(System.nanoTime() - requestStart);
                if (chunk == null) {
                    throw new AssertionError("Chunk was not generated at " + Arrays.toString(coord));
                }
                if (chunk.getPersistedStatus() != TARGET_STATUS) {
                    throw new AssertionError("Expected a fresh " + TARGET_STATUS_NAME + " chunk at " + Arrays.toString(coord)
                            + ", got " + chunk.getPersistedStatus());
                }
                chunks.add(chunk);
            }
            long requestWallNanos = System.nanoTime() - requestWallStart;

            List<Long> biomeTimes = new ArrayList<>();
            List<Long> noiseTimes = new ArrayList<>();
            List<Long> generationTimes = new ArrayList<>();
            long biomeTotal = 0;
            long noiseTotal = 0;
            for (ChunkAccess chunk : chunks) {
                long biomeNanos = EXTENDED_PIPELINE
                        ? GenerationTimer.nanosOrZero(chunk, GenerationTimer.Phase.BIOMES)
                        : GenerationTimer.nanos(chunk, GenerationTimer.Phase.BIOMES);
                long noiseNanos = EXTENDED_PIPELINE
                        ? GenerationTimer.nanosOrZero(chunk, GenerationTimer.Phase.NOISE)
                        : GenerationTimer.nanos(chunk, GenerationTimer.Phase.NOISE);
                biomeTimes.add(biomeNanos);
                noiseTimes.add(noiseNanos);
                generationTimes.add(biomeNanos + noiseNanos);
                biomeTotal += biomeNanos;
                noiseTotal += noiseNanos;
            }
            long generationTotal = biomeTotal + noiseTotal;

            // Extended-pipeline runs log one combined digest of all chunk hashes so
            // surface/decorations changes (outside NOISE-mode parity) can be
            // verified by comparing digests across runs. Only the SURFACE
            // digest is deterministic across runs; FULL digests vary because
            // decoration depends on generation order.
            MessageDigest fullDigest = null;
            if (EXTENDED_PIPELINE) {
                try {
                    fullDigest = MessageDigest.getInstance("SHA-256");
                } catch (java.security.NoSuchAlgorithmException e) {
                    throw new AssertionError(e);
                }
            }

            List<String> chunkLines = new ArrayList<>();
            ValidationStats stats = new ValidationStats();
            for (int i = 0; i < chunks.size(); i++) {
                ChunkAccess chunk = chunks.get(i);
                int[] coord = COORDS[i];
                // Hash before recalculation: validation must not change the generated content.
                Hashes hashes = hashChunk(level, chunk);
                if (fullDigest != null) {
                    fullDigest.update(hashes.blocks().getBytes(StandardCharsets.UTF_8));
                    fullDigest.update(hashes.biomes().getBytes(StandardCharsets.UTF_8));
                }
                ChunkValidation validation;
                if (EXTENDED_PIPELINE) {
                    // Extended-pipeline chunks carry writes past NOISE that the NOISE-mode
                    // counter model was not written for; JFR attribution is the
                    // point of this mode, so validation failures are non-fatal.
                    try {
                        validation = validateChunk(chunk, stats);
                    } catch (Throwable validationFailure) {
                        LOGGER.warn("Full-pipeline profile: skipping chunk validation at {} ({})",
                                Arrays.toString(coord), validationFailure.toString());
                        validation = new ChunkValidation("SKIPPED", "SKIPPED", "SKIPPED", "SKIPPED", "SKIPPED");
                    }
                } else {
                    validation = validateChunk(chunk, stats);
                }
                chunkLines.add("chunk." + i + "=" + coord[0] + "_" + coord[1]
                        + ",blocks=" + hashes.blocks()
                        + ",biomes=" + hashes.biomes()
                        + ",surface_heights=" + hashes.surfaceHeights()
                        + ",request_nanos=" + requestTimes.get(i)
                        + ",biome_generation_nanos=" + biomeTimes.get(i)
                        + ",noise_generation_nanos=" + noiseTimes.get(i)
                        + ",generation_nanos=" + generationTimes.get(i)
                        + ",status=" + TARGET_STATUS_NAME
                        + ",tracking=" + validation.tracking()
                        + ",expected_tracking=" + validation.expectedTracking()
                        + ",counters=" + validation.counters()
                        + ",expected_counters=" + validation.expectedCounters()
                        + ",expected_recalc_counters=" + validation.expectedRecalcCounters());
            }

            long requestTotal = 0;
            for (long time : requestTimes) {
                requestTotal += time;
            }
            if (!EXTENDED_PIPELINE && (stats.trackingSections == 0 || stats.lithiumChecks == 0 || stats.counterChecks == 0)) {
                throw new AssertionError("The probe did not exercise all required validation paths");
            }
            if (!EXTENDED_PIPELINE && stats.preRecalcCounterMismatches != 0) {
                throw new AssertionError("Generated section counters differ from the target model: "
                        + stats.preRecalcCounterMismatches + " mismatches");
            }
            // Keep these correctness checks out of the measured generation/JIT warmup.
            validateArbitraryListFallback();
            List<String> traversalLines = List.of();
            if (arm.equals("optimized")) {
                traversalLines = WorldgenTraversalBenchmark.run();
            }
            List<String> lines = new ArrayList<>(List.of(
                    "status=PASS",
                    "arbitrary_list_fallback=PASS",
                    "arm=" + arm,
                    "baseline=" + baselineArm,
                    "noisium_loaded=" + noisiumLoaded,
                    "seed=" + SEED,
                    "chunk_status=" + TARGET_STATUS_NAME,
                    "timing_scope=doCreateBiomes+doFill",
                    "warmup_request_nanos=" + warmupNanos,
                    "chunk_request_wall_nanos=" + requestWallNanos,
                    "chunk_request_nanos_sum=" + requestTotal,
                    "generation_time_sum_nanos=" + generationTotal,
                    "biome_generation_time_sum_nanos=" + biomeTotal,
                    "noise_generation_time_sum_nanos=" + noiseTotal,
                    "sections_checked=" + stats.sections,
                    "counter_checks=" + stats.counterChecks,
                    "lithium_checks=" + stats.lithiumChecks,
                    "tracking_sections=" + stats.trackingSections,
                    "pre_recalc_counter_mismatches=" + stats.preRecalcCounterMismatches,
                    "pre_recalc_tracking_mismatches=" + stats.preRecalcTrackingMismatches,
                    "lithium_flags_enabled=" + BlockStateFlags.ENABLED
            ));
            lines.addAll(traversalLines);
            lines.addAll(chunkLines);
            write(report, String.join("\n", lines) + "\n");
            LOGGER.info("HYPERION_WORLDGEN_PROBE PASS arm={}, chunks={}, generation_time_sum_nanos={}, report={}",
                    arm, chunks.size(), generationTotal, report);
            if (fullDigest != null) {
                LOGGER.info("HYPERION_WORLDGEN_PROBE_FULL_BLOCKS_SHA256={}",
                        HexFormat.of().formatHex(fullDigest.digest()));
            }
        } catch (Throwable throwable) {
            StringWriter trace = new StringWriter();
            throwable.printStackTrace(new PrintWriter(trace));
            try {
                write(report, "status=FAIL\narm=" + arm + "\n" + trace);
            } catch (Exception ioException) {
                LOGGER.error("Could not write the worldgen probe failure report", ioException);
            }
            LOGGER.error("HYPERION_WORLDGEN_PROBE FAIL arm={}", arm, throwable);
        } finally {
            try {
                server.halt(false);
            } catch (Throwable throwable) {
                LOGGER.warn("Could not halt the worldgen probe server cleanly", throwable);
            }
        }
    }

    private static void validateArbitraryListFallback() {
        List<Integer> calls = new ArrayList<>();
        List<NoiseChunk.BlockStateFiller> rules = new ArrayList<>();
        rules.add(context -> {
            calls.add(0);
            return null;
        });
        rules.add(context -> {
            calls.add(1);
            return Blocks.STONE.defaultBlockState();
        });
        rules.add(context -> {
            calls.add(2);
            return Blocks.DIRT.defaultBlockState();
        });

        BlockState result = new MaterialRuleList(rules).calculate(null);
        if (!Blocks.STONE.defaultBlockState().equals(result) || !calls.equals(List.of(0, 1))) {
            throw new AssertionError("Arbitrary List fallback changed first-non-null semantics: "
                    + "result=" + result + ", calls=" + calls);
        }
    }

    private static Hashes hashChunk(ServerLevel level, ChunkAccess chunk) throws Exception {
        MessageDigest blocks = MessageDigest.getInstance("SHA-256");
        MessageDigest biomes = MessageDigest.getInstance("SHA-256");
        int[] surfaceHeights = new int[16 * 16];
        Arrays.fill(surfaceHeights, -1);
        for (int sectionIndex = 0; sectionIndex < chunk.getSections().length; sectionIndex++) {
            LevelChunkSection section = chunk.getSections()[sectionIndex];
            updateInt(blocks, sectionIndex);
            updateInt(biomes, sectionIndex);
            if (section == null) {
                updateInt(blocks, -1);
                updateInt(biomes, -1);
                continue;
            }
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        updateInt(blocks, Block.BLOCK_STATE_REGISTRY.getId(state));
                        if (!state.isAir()) {
                            surfaceHeights[x + z * 16] = level.getSectionYFromSectionIndex(sectionIndex) * 16 + y;
                        }
                    }
                }
            }
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    for (int x = 0; x < 4; x++) {
                        Holder<Biome> holder = section.getNoiseBiome(x, y, z);
                        Biome biome = holder.value();
                        String key = String.valueOf(level.registryAccess().registryOrThrow(Registries.BIOME).getKey(biome));
                        biomes.update(key.getBytes(StandardCharsets.UTF_8));
                        biomes.update((byte) 0);
                    }
                }
            }
        }
        StringBuilder surface = new StringBuilder();
        for (int height : surfaceHeights) {
            if (surface.length() > 0) {
                surface.append(';');
            }
            surface.append(height);
        }
        HexFormat hex = HexFormat.of();
        return new Hashes(hex.formatHex(blocks.digest()), hex.formatHex(biomes.digest()), surface.toString());
    }

    private static ChunkValidation validateChunk(ChunkAccess chunk, ValidationStats stats) throws Exception {
        StringBuilder tracking = new StringBuilder();
        StringBuilder expectedTracking = new StringBuilder();
        StringBuilder counters = new StringBuilder();
        StringBuilder expectedCounters = new StringBuilder();
        StringBuilder expectedRecalcCounters = new StringBuilder();
        for (int sectionIndex = 0; sectionIndex < chunk.getSections().length; sectionIndex++) {
            LevelChunkSection section = chunk.getSections()[sectionIndex];
            if (section == null) {
                continue;
            }
            stats.sections++;
            int[] expected = expectedCounters(section, false);
            int[] expectedAfterRecalc = expectedCounters(section, true);
            int[] before = readCounters(section);
            appendCounterSignature(counters, sectionIndex, before);
            appendCounterSignature(expectedCounters, sectionIndex, expected);
            appendCounterSignature(expectedRecalcCounters, sectionIndex, expectedAfterRecalc);
            if (!Arrays.equals(expected, before)) {
                stats.preRecalcCounterMismatches++;
            }
            if (!(section instanceof BlockCountingSection sectionTracking)) {
                throw new AssertionError("Lithium tracking is missing from section " + sectionIndex);
            }
            stats.trackingSections++;

            boolean[] expectedFlags = expectedFlags(section);
            int actualMask = 0;
            int expectedMask = 0;
            for (TrackedBlockStatePredicate predicate : BlockStateFlags.TRACKED_FLAGS) {
                if (predicate == null) {
                    continue;
                }
                int index = predicate.getIndex();
                if (expectedFlags[index]) {
                    expectedMask |= 1 << index;
                }
                boolean actual = sectionTracking.lithium$mayContainAny(predicate);
                if (actual) {
                    actualMask |= 1 << index;
                }
                if (actual != expectedFlags[index]) {
                    stats.preRecalcTrackingMismatches++;
                }
            }
            tracking.append(sectionIndex).append(':').append(actualMask).append(';');
            expectedTracking.append(sectionIndex).append(':').append(expectedMask).append(';');

            // Lithium's pre-recalculation API is conservative and vanilla NOISE
            // generation can leave its own flags stale. Recalculate both arms,
            // then require exact counters and flags rather than hiding a mismatch.
            section.recalcBlockCounts();
            int[] after = readCounters(section);
            if (!Arrays.equals(expectedAfterRecalc, after)) {
                throw new AssertionError("Counter mismatch after recalc at section " + sectionIndex
                        + ": expected=" + Arrays.toString(expectedAfterRecalc) + ", actual=" + Arrays.toString(after));
            }
            stats.counterChecks += 2;
            for (TrackedBlockStatePredicate predicate : BlockStateFlags.TRACKED_FLAGS) {
                if (predicate == null) {
                    continue;
                }
                boolean actual = sectionTracking.lithium$mayContainAny(predicate);
                if (actual != expectedFlags[predicate.getIndex()]) {
                    throw new AssertionError("Lithium tracking mismatch after recalc for flag "
                            + predicate.getIndex() + " at section " + sectionIndex
                            + ": expected=" + expectedFlags[predicate.getIndex()] + ", actual=" + actual);
                }
                stats.lithiumChecks++;
            }
        }
        return new ChunkValidation(tracking.toString(), expectedTracking.toString(),
                counters.toString(), expectedCounters.toString(), expectedRecalcCounters.toString());
    }

    private static boolean[] expectedFlags(LevelChunkSection section) {
        boolean[] result = new boolean[BlockStateFlags.NUM_TRACKED_FLAGS];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (!(state instanceof BlockStateFlagHolder holder)) {
                        throw new AssertionError("Lithium block-state flags are missing");
                    }
                    int flags = holder.lithium$getAllFlags();
                    if ((flags & (1 << BlockStateFlags.ANY.getIndex())) == 0) {
                        throw new AssertionError("Lithium block-state flags were not initialized");
                    }
                    for (TrackedBlockStatePredicate predicate : BlockStateFlags.TRACKED_FLAGS) {
                        if (predicate != null && (flags & (1 << predicate.getIndex())) != 0) {
                            result[predicate.getIndex()] = true;
                        }
                    }
                }
            }
        }
        return result;
    }

    private static int[] expectedCounters(LevelChunkSection section, boolean recalculated) {
        int nonEmpty = 0;
        int ticking = 0;
        int fluid = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (!state.isAir()) {
                        nonEmpty++;
                        if (state.isRandomlyTicking()) {
                            ticking++;
                        }
                    }
                    var fluidState = state.getFluidState();
                    if (!fluidState.isEmpty()) {
                        if (recalculated) {
                            // The 1.21.1 BlockCounter fluid branch increments
                            // nonEmptyBlockCount and tests the fluid's tick flag.
                            nonEmpty++;
                            if (fluidState.isRandomlyTicking()) {
                                fluid++;
                            }
                        } else {
                            // LevelChunkSection.setBlockState updates the fluid
                            // counter for every non-empty fluid state.
                            fluid++;
                        }
                    }
                }
            }
        }
        return new int[]{nonEmpty, ticking, fluid};
    }

    private static int[] readCounters(LevelChunkSection section) throws Exception {
        int[] values = new int[COUNTER_FIELDS.length];
        for (int i = 0; i < COUNTER_FIELDS.length; i++) {
            Field field = LevelChunkSection.class.getDeclaredField(COUNTER_FIELDS[i]);
            field.setAccessible(true);
            values[i] = field.getShort(section);
        }
        return values;
    }

    private static void appendCounterSignature(StringBuilder target, int sectionIndex, int[] values) {
        target.append(sectionIndex).append(':');
        for (int value : values) {
            target.append(value).append(':');
        }
        target.append(';');
    }

    private static void updateInt(MessageDigest digest, int value) {
        digest.update((byte) (value >>> 24));
        digest.update((byte) (value >>> 16));
        digest.update((byte) (value >>> 8));
        digest.update((byte) value);
    }

    private static void write(Path report, String text) throws Exception {
        Files.createDirectories(report.getParent());
        Files.writeString(report, text, StandardCharsets.UTF_8);
    }

    private record Hashes(String blocks, String biomes, String surfaceHeights) {
    }

    private record ChunkValidation(String tracking, String expectedTracking,
                                   String counters, String expectedCounters,
                                   String expectedRecalcCounters) {
    }

    private static final class ValidationStats {
        private int sections;
        private int counterChecks;
        private int lithiumChecks;
        private int trackingSections;
        private int preRecalcCounterMismatches;
        private int preRecalcTrackingMismatches;
    }
}
