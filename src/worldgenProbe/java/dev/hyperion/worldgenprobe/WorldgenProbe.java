package dev.hyperion.worldgenprobe;

import net.caffeinemc.mods.lithium.common.block.BlockCountingSection;
import net.caffeinemc.mods.lithium.common.block.BlockStateFlags;
import net.caffeinemc.mods.lithium.common.block.TrackedBlockStatePredicate;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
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

/** Fixed-seed, server-thread validation for the experimental worldgen path. */
public final class WorldgenProbe {
    private static final Logger LOGGER = LoggerFactory.getLogger("HyperionWorldgenProbe");
    private static final long SEED = 123456789L;
    private static final int[][] COORDS = {
            {256, 256}, {257, 256}, {256, 257}, {257, 257}
    };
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
            ServerLevel level = server.overworld();
            if (level == null) {
                throw new AssertionError("The overworld was not available");
            }

            long warmupStart = System.nanoTime();
            ChunkAccess warmup = level.getChunkSource().getChunk(0, 0, ChunkStatus.NOISE, true);
            long warmupNanos = System.nanoTime() - warmupStart;
            if (warmup == null) {
                throw new AssertionError("The warmup chunk was not generated");
            }

            List<ChunkAccess> chunks = new ArrayList<>();
            List<Long> requestTimes = new ArrayList<>();
            long generationStart = System.nanoTime();
            for (int[] coord : COORDS) {
                long requestStart = System.nanoTime();
                ChunkAccess chunk = level.getChunkSource().getChunk(coord[0], coord[1], ChunkStatus.NOISE, true);
                requestTimes.add(System.nanoTime() - requestStart);
                if (chunk == null) {
                    throw new AssertionError("Chunk was not generated at " + Arrays.toString(coord));
                }
                chunks.add(chunk);
            }
            long generationWallNanos = System.nanoTime() - generationStart;

            List<String> chunkLines = new ArrayList<>();
            ValidationStats stats = new ValidationStats();
            for (int i = 0; i < chunks.size(); i++) {
                ChunkAccess chunk = chunks.get(i);
                Hashes hashes = hashChunk(level, chunk);
                verifyChunk(chunk, stats);
                int[] coord = COORDS[i];
                chunkLines.add("chunk." + i + "=" + coord[0] + "," + coord[1]
                        + ",blocks=" + hashes.blocks()
                        + ",biomes=" + hashes.biomes()
                        + ",nanos=" + requestTimes.get(i));
            }

            long requestTotal = 0;
            for (long time : requestTimes) {
                requestTotal += time;
            }
            List<String> lines = new ArrayList<>(List.of(
                    "status=PASS",
                    "arm=" + arm,
                    "baseline=" + Boolean.getBoolean("hyperion.worldgen.probe.baseline"),
                    "seed=" + SEED,
                    "chunk_status=NOISE",
                    "warmup_nanos=" + warmupNanos,
                    "generation_wall_nanos=" + generationWallNanos,
                    "generation_request_nanos_sum=" + requestTotal,
                    "sections_checked=" + stats.sections,
                    "counter_checks=" + stats.counterChecks,
                    "lithium_checks=" + stats.lithiumChecks,
                    "tracking_sections=" + stats.trackingSections,
                    "lithium_flags_enabled=" + BlockStateFlags.ENABLED
            ));
            lines.addAll(chunkLines);
            write(report, String.join("\n", lines) + "\n");
            LOGGER.info("HYPERION_WORLDGEN_PROBE PASS arm={}, chunks={}, generation_wall_nanos={}, report={}",
                    arm, chunks.size(), generationWallNanos, report);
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

    private static Hashes hashChunk(ServerLevel level, ChunkAccess chunk) throws Exception {
        MessageDigest blocks = MessageDigest.getInstance("SHA-256");
        MessageDigest biomes = MessageDigest.getInstance("SHA-256");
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
                        updateInt(blocks, Block.BLOCK_STATE_REGISTRY.getId(section.getBlockState(x, y, z)));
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
        HexFormat hex = HexFormat.of();
        return new Hashes(hex.formatHex(blocks.digest()), hex.formatHex(biomes.digest()));
    }

    private static void verifyChunk(ChunkAccess chunk, ValidationStats stats) throws Exception {
        for (int sectionIndex = 0; sectionIndex < chunk.getSections().length; sectionIndex++) {
            LevelChunkSection section = chunk.getSections()[sectionIndex];
            if (section == null) {
                continue;
            }
            stats.sections++;
            verifyLithiumTracking(section, stats);

            int[] expected = expectedCounters(section);
            int[] before = readCounters(section);
            if (!Arrays.equals(expected, before)) {
                throw new AssertionError("Counter mismatch before recalc at section " + sectionIndex
                        + ": expected=" + Arrays.toString(expected) + ", actual=" + Arrays.toString(before));
            }
            section.recalcBlockCounts();
            int[] after = readCounters(section);
            if (!Arrays.equals(expected, after)) {
                throw new AssertionError("Counter mismatch after recalc at section " + sectionIndex
                        + ": expected=" + Arrays.toString(expected) + ", actual=" + Arrays.toString(after));
            }
            stats.counterChecks += 2;
        }
        if (stats.trackingSections == 0) {
            throw new AssertionError("Lithium block tracking was not applied to any generated section");
        }
    }

    private static void verifyLithiumTracking(LevelChunkSection section, ValidationStats stats) {
        if (!(section instanceof BlockCountingSection tracking)) {
            return;
        }
        stats.trackingSections++;
        for (TrackedBlockStatePredicate predicate : BlockStateFlags.TRACKED_FLAGS) {
            if (predicate == null) {
                continue;
            }
            boolean expected = false;
            for (int y = 0; y < 16 && !expected; y++) {
                for (int z = 0; z < 16 && !expected; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (predicate.test(section.getBlockState(x, y, z))) {
                            expected = true;
                            break;
                        }
                    }
                }
            }
            boolean actual = tracking.lithium$mayContainAny(predicate);
            if (actual != expected) {
                throw new AssertionError("Lithium tracking mismatch for flag " + predicate.getIndex()
                        + ": expected=" + expected + ", actual=" + actual);
            }
            stats.lithiumChecks++;
        }
    }

    private static int[] expectedCounters(LevelChunkSection section) {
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
                    if (!state.getFluidState().isEmpty()) {
                        fluid++;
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

    private record Hashes(String blocks, String biomes) {
    }

    private static final class ValidationStats {
        private int sections;
        private int counterChecks;
        private int lithiumChecks;
        private int trackingSections;
    }
}
