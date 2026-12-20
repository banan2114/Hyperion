package dev.hyperion.profiler;

import dev.hyperion.Hyperion;
import dev.hyperion.mixin.sodium.SodiumWorldRendererAccessor;
import dev.hyperion.sodiumCompat.IHyperionWorldRendererGetter;
import dev.hyperion.sodiumCompat.IrisCheck;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Client-only paired whole-frame benchmark, started with /hyperion benchmark.
 * All renderer changes and frame hooks run on Minecraft's render thread.
 */
public final class HyperionProfilerClient {
    private static final int WARMUP_FRAMES = 300;
    private static final int SAMPLE_FRAMES = 600;
    private static final int APPLY_TIMEOUT_FRAMES = 100_000;
    private static final long APPLY_TIMEOUT_NANOS = 60_000_000_000L;
    private static final DateTimeFormatter RUN_ID_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneId.systemDefault());

    private static HyperionProfilerClient active;

    private final Minecraft minecraft;
    private final Path outputDirectory;
    private final String runId;
    private final boolean originalForceDisable;
    private final Object worldIdentity;
    private final Map<String, String> initialMetadata;

    private Stage stage = Stage.APPLY_ENABLED;
    private boolean requestedHyperionEnabled = true;
    private boolean reloadRequested = true;
    private int applyFrames;
    private long applyStartedNanos;
    private FrameTimeRecorder recorder;
    private Map<String, String> runMetadata;
    private Map<String, String> enabledMetadata;
    private Map<String, String> disabledMetadata;
    private ProfilerReport.Run enabledRun;
    private ProfilerReport.Run disabledRun;
    private boolean lastActualHyperionEnabled;
    private boolean lastRendererPresent;
    private String failureReason;
    private String restorationReason;
    private boolean finished;

    private HyperionProfilerClient(Minecraft minecraft) throws Exception {
        this.minecraft = minecraft;
        this.outputDirectory = FabricLoader.getInstance().getGameDir().resolve("hyperion-profiler");
        this.runId = "benchmark-" + RUN_ID_FORMAT.format(Instant.now());
        this.originalForceDisable = Hyperion.FORCE_DISABLE;
        this.worldIdentity = minecraft.level;
        this.initialMetadata = ProfilerMetadata.capture(minecraft);
    }

    /** Returns true when the command belongs to Hyperion and was handled locally. */
    public static boolean onCommand(String command) {
        if (command == null) {
            return false;
        }
        String normalized = command.trim();
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        String[] parts = normalized.split("\\s+");
        if (parts.length == 0 || !"hyperion".equals(parts[0])) {
            return false;
        }
        if (parts.length == 2 && "benchmark".equals(parts[1])) {
            startBenchmark();
        } else if (parts.length == 2 && "cancel".equals(parts[1])) {
            cancelBenchmark();
        } else if (parts.length == 2 && "status".equals(parts[1])) {
            status();
        } else {
            feedback("Usage: /hyperion benchmark, /hyperion cancel, /hyperion status");
        }
        return true;
    }

    /** Called by the production Minecraft runTick mixin after every frame. */
    public static void onFrameEnd(Minecraft minecraft) {
        HyperionProfilerClient current = active;
        if (current == null || current.finished) {
            return;
        }
        try {
            current.frameEnd();
        } catch (Throwable throwable) {
            Hyperion.LOGGER.error("Hyperion profiler frame hook failed", throwable);
            current.fail("Profiler error: " + describe(throwable));
        }
    }

    private static void startBenchmark() {
        if (active != null && !active.finished) {
            feedback("A Hyperion benchmark is already running: " + active.stage);
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            feedback("Load a world before starting /hyperion benchmark");
            return;
        }
        if (SodiumWorldRenderer.instanceNullable() == null) {
            feedback("The benchmark requires Sodium's world renderer");
            return;
        }
        if (!Hyperion.IS_COMPATIBLE) {
            feedback("Cannot compare Hyperion: the GPU does not pass Hyperion's capability checks");
            return;
        }
        if (IrisCheck.isShaderPackInUse()) {
            feedback("Cannot compare Hyperion while an Iris shader pack is active");
            return;
        }
        try {
            HyperionProfilerClient benchmark = new HyperionProfilerClient(minecraft);
            active = benchmark;
            // The original value is restored after both runs. This is deliberately
            // transient, just like the existing Sodium GUI option.
            Hyperion.FORCE_DISABLE = false;
            benchmark.reloadRequested = true;
            feedback("Started paired benchmark; 300 warmup + 600 measured frames per mode. Reports: "
                    + benchmark.outputDirectory);
        } catch (Throwable throwable) {
            Hyperion.LOGGER.error("Could not start Hyperion benchmark", throwable);
            feedback("Could not start Hyperion benchmark: " + describe(throwable));
        }
    }

    private static void cancelBenchmark() {
        HyperionProfilerClient current = active;
        if (current == null || current.finished) {
            feedback("No Hyperion benchmark is running");
        } else if (current.stage == Stage.RESTORE) {
            feedback("The benchmark is already restoring the original Hyperion setting");
        } else {
            current.fail("Cancelled by user");
        }
    }

    private static void status() {
        HyperionProfilerClient current = active;
        if (current == null || current.finished) {
            feedback("Hyperion benchmark: idle");
        } else {
            feedback("Hyperion benchmark: " + current.stage
                    + (current.failureReason == null ? "" : " (invalid: " + current.failureReason + ")")
                    + (current.restorationReason == null ? "" : " (restore: " + current.restorationReason + ")"));
        }
    }

    private void frameEnd() {
        boolean worldChanged = minecraft.level == null || minecraft.level != worldIdentity;
        if (worldChanged && stage != Stage.RESTORE) {
            fail("The world changed or unloaded during the benchmark");
            return;
        }
        if (minecraft.level == null) {
            if (stage == Stage.RESTORE) {
                restorationReason = "The world unloaded before the renderer could be restored";
                finishRestore();
            }
            return;
        }
        if (reloadRequested) {
            try {
                if (stage == Stage.RESTORE) {
                    Hyperion.FORCE_DISABLE = originalForceDisable;
                }
                SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
                if (renderer == null) {
                    throw new IllegalStateException("Sodium world renderer disappeared");
                }
                // Sodium recreates RenderSectionManager here. Hyperion's mixin
                // then creates/destroys its pipeline as part of that lifecycle.
                // The benchmark hook runs after Minecraft.runTick(), outside
                // Sodium's normal managed-code scope, so enter it explicitly.
                RenderDevice.enterManagedCode();
                try {
                    renderer.reload();
                } finally {
                    RenderDevice.exitManagedCode();
                }
                reloadRequested = false;
                applyFrames = 0;
            } catch (Throwable throwable) {
                Hyperion.LOGGER.error("Could not reload the Sodium renderer", throwable);
                fail("Could not reload the Sodium renderer: " + describe(throwable));
                return;
            }
        }

        RendererState state = readRendererState();
        lastActualHyperionEnabled = state.actualHyperionEnabled();
        lastRendererPresent = state.rendererPresent();
        switch (stage) {
            case APPLY_ENABLED, APPLY_DISABLED -> applyFrame(state);
            case RUN_ENABLED, RUN_DISABLED -> runFrame(state);
            case RESTORE -> restoreFrame(state);
        }
    }

    private void applyFrame(RendererState state) {
        if (state.actualHyperionEnabled() == requestedHyperionEnabled
                && state.rendererPresent() == requestedHyperionEnabled) {
            beginRun();
            return;
        }
        if (applyTimeoutReached()) {
            fail("Timed out waiting for Hyperion mode " + requestedHyperionEnabled
                    + "; actual=" + state.actualHyperionEnabled()
                    + ", rendererPresent=" + state.rendererPresent());
            return;
        }
        applyFrames++;
    }

    private boolean applyTimeoutReached() {
        long now = System.nanoTime();
        if (applyFrames == 0) {
            applyStartedNanos = now;
        }
        return applyFrames >= APPLY_TIMEOUT_FRAMES
                || now - applyStartedNanos >= APPLY_TIMEOUT_NANOS;
    }

    private void beginRun() {
        try {
            runMetadata = ProfilerMetadata.capture(minecraft);
            if (requestedHyperionEnabled) {
                enabledMetadata = runMetadata;
            } else {
                disabledMetadata = runMetadata;
            }
            recorder = new FrameTimeRecorder();
            recorder.start(requestedHyperionEnabled, WARMUP_FRAMES, SAMPLE_FRAMES);
            stage = requestedHyperionEnabled ? Stage.RUN_ENABLED : Stage.RUN_DISABLED;
            applyFrames = 0;
            feedback((requestedHyperionEnabled ? "Hyperion-enabled" : "Hyperion-disabled")
                    + " run started: 300 warmup + 600 measured frames");
        } catch (Throwable throwable) {
            fail("Could not start frame recording: " + describe(throwable));
        }
    }

    private void runFrame(RendererState state) {
        if (recorder == null) {
            fail("Frame recorder was not initialized");
            return;
        }
        recorder.onFrameEnd(System.nanoTime(), state.actualHyperionEnabled(), state.rendererPresent());
        if (recorder.invalidReason() != null) {
            fail(recorder.invalidReason());
            return;
        }
        if (!recorder.isComplete()) {
            return;
        }
        try {
            Map<String, String> endMetadata = ProfilerMetadata.capture(minecraft);
            if (!endMetadata.equals(runMetadata)) {
                recorder.invalidate("GPU, world, render-distance, or settings metadata changed during the run");
                fail(recorder.invalidReason());
                return;
            }
        } catch (Throwable throwable) {
            recorder.invalidate("Could not verify final metadata: " + describe(throwable));
            fail(recorder.invalidReason());
            return;
        }
        completeRun();
    }

    private void completeRun() {
        boolean completedEnabled = requestedHyperionEnabled;
        try {
            ProfilerReport.Run run = ProfilerReport.writeRun(
                    outputDirectory,
                    runId + (completedEnabled ? "-enabled" : "-disabled"),
                    runMetadata,
                    recorder,
                    lastActualHyperionEnabled,
                    lastRendererPresent);
            if (completedEnabled) {
                enabledRun = run;
                if (RenderPerformanceProfiler.isEnabled()) {
                    ProfilerReport.writePerformanceSummary(
                            outputDirectory,
                            runId + "-enabled-performance",
                            runMetadata,
                            RenderPerformanceProfiler.snapshot(),
                            recorder.statistics());
                }
            } else {
                disabledRun = run;
            }
        } catch (Throwable throwable) {
            fail("Could not write frame report: " + describe(throwable));
            return;
        }
        recorder = null;

        if (completedEnabled) {
            requestedHyperionEnabled = false;
            Hyperion.FORCE_DISABLE = true;
            stage = Stage.APPLY_DISABLED;
            reloadRequested = true;
            applyFrames = 0;
            feedback("Hyperion-enabled run saved; starting Hyperion-disabled run");
            return;
        }

        try {
            ProfilerReport.Comparison comparison = ProfilerReport.writeComparison(
                    outputDirectory, runId + "-comparison", enabledRun, disabledRun);
            if (comparison.comparable()) {
                feedback("Paired benchmark complete: " + comparison.path());
            } else {
                failureReason = comparison.invalidReason();
                feedback("Paired benchmark invalid: " + comparison.invalidReason()
                        + "; report: " + comparison.path());
            }
        } catch (Throwable throwable) {
            fail("Could not write paired comparison: " + describe(throwable));
            return;
        }
        stage = Stage.RESTORE;
        reloadRequested = true;
        applyFrames = 0;
    }

    private void restoreFrame(RendererState state) {
        boolean targetEnabled = !originalForceDisable && Hyperion.IS_COMPATIBLE
                && IrisCheck.isGpuRendererAllowed();
        if (state.actualHyperionEnabled() == targetEnabled
                && state.rendererPresent() == targetEnabled) {
            finishRestore();
            return;
        }
        if (applyTimeoutReached()) {
            fail("Could not restore the original Hyperion setting; actual="
                    + state.actualHyperionEnabled() + ", rendererPresent=" + state.rendererPresent());
            return;
        }
        applyFrames++;
    }

    private void finishRestore() {
        // Also restore the flag when a world unload prevented a renderer reload.
        Hyperion.FORCE_DISABLE = originalForceDisable;
        finished = true;
        if (active == this) {
            active = null;
        }
        if (restorationReason != null) {
            feedback("Benchmark finished; " + restorationReason);
        } else if (failureReason == null) {
            feedback("Restored the original Hyperion setting");
        } else {
            feedback("Benchmark finished invalid: " + failureReason);
        }
    }

    private void fail(String reason) {
        if (finished) {
            return;
        }
        if (stage == Stage.RESTORE) {
            restorationReason = reason == null || reason.isBlank() ? "Renderer restoration failed" : reason;
            Hyperion.LOGGER.error("Hyperion profiler restoration failure: {}", restorationReason);
            finishRestore();
            return;
        }
        if (failureReason != null) {
            Hyperion.LOGGER.error("Hyperion profiler failure during restoration: {}", reason);
            return;
        }
        failureReason = reason == null || reason.isBlank() ? "Unknown profiler failure" : reason;
        Hyperion.LOGGER.error("Hyperion benchmark invalid: {}", failureReason);

        if (recorder != null) {
            recorder.invalidate(failureReason);
            try {
                ProfilerReport.Run run = ProfilerReport.writeRun(
                        outputDirectory,
                        runId + (requestedHyperionEnabled ? "-enabled" : "-disabled"),
                        runMetadata == null ? initialMetadata : runMetadata,
                        recorder,
                        lastActualHyperionEnabled,
                        lastRendererPresent);
                if (requestedHyperionEnabled) {
                    enabledRun = run;
                } else {
                    disabledRun = run;
                }
            } catch (Throwable throwable) {
                Hyperion.LOGGER.error("Could not write invalid frame report", throwable);
            }
            recorder = null;
        }

        Map<String, String> metadata = enabledMetadata != null ? enabledMetadata
                : disabledMetadata != null ? disabledMetadata : initialMetadata;
        try {
            if (enabledRun != null || disabledRun != null) {
                ProfilerReport.writeComparison(
                        outputDirectory, runId + "-comparison", enabledRun, disabledRun, failureReason);
            } else {
                ProfilerReport.writeInvalidReport(
                        outputDirectory, runId + "-comparison", metadata, failureReason);
            }
        } catch (Throwable throwable) {
            Hyperion.LOGGER.error("Could not write invalid comparison report", throwable);
        }
        stage = Stage.RESTORE;
        reloadRequested = true;
        applyFrames = 0;
        feedback("Benchmark invalid: " + failureReason);
    }

    private RendererState readRendererState() {
        boolean present = false;
        SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
        if (renderer != null) {
            RenderSectionManager manager = ((SodiumWorldRendererAccessor) renderer).getRenderSectionManager();
            present = manager != null && ((IHyperionWorldRendererGetter) manager).getRenderer() != null;
        }
        return new RendererState(Hyperion.IS_ENABLED, present);
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        return throwable.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    private static void feedback(String message) {
        Hyperion.LOGGER.info("[Profiler] {}", message);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.literal(message), false);
        }
    }

    private record RendererState(boolean actualHyperionEnabled, boolean rendererPresent) {
    }

    private enum Stage {
        APPLY_ENABLED,
        RUN_ENABLED,
        APPLY_DISABLED,
        RUN_DISABLED,
        RESTORE
    }
}
