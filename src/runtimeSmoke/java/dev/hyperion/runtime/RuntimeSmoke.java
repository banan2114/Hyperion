package dev.hyperion.runtime;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.mojang.blaze3d.platform.NativeImage;
import dev.hyperion.Hyperion;
import dev.hyperion.exit.FastQuit;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class RuntimeSmoke implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("HyperionRuntimeSmoke");
    private static final String ENABLED_PROPERTY = "hyperion.runtime.smoke";
    private static final int WARMUP_FRAMES = Integer.getInteger("hyperion.runtime.smoke.warmupFrames", 300);
    private static final int SAMPLE_FRAMES = Integer.getInteger("hyperion.runtime.smoke.sampleFrames", 600);
    private static final int ACTIVITY_INTERVAL = 60;
    private static final long WORLD_TIMEOUT_NANOS = 5_000_000_000L * 60;

    private static volatile RuntimeSmoke instance;
    private static boolean started;

    private final Path gameDir = FabricLoader.getInstance().getGameDir();
    private final AtomicInteger serverCommands = new AtomicInteger();

    private MinecraftServer server;
    private int serverTicksAtStart;
    private String gpuRenderer = "unknown";
    private String gpuVendor = "unknown";
    private String gpuVersion = "unknown";
    private Path screenshot;

    private static final Object FAST_QUIT_MONITOR = new Object();
    private static MinecraftServer fastQuitServer;
    private static boolean fastQuitExitStarted;
    private static boolean fastQuitExitReturned;
    private static boolean fastQuitWasSaving;
    private static boolean fastQuitShutdownAtReturn;

    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean(ENABLED_PROPERTY)) {
            return;
        }
        instance = new RuntimeSmoke();
        LOGGER.info("Hyperion real-client smoke test enabled; warmup={} frames, sample={} frames", WARMUP_FRAMES, SAMPLE_FRAMES);
    }

    /** Called by the test-only mixin on the real render thread. */
    public static void onFrameStart(Minecraft minecraft) {
        RuntimeSmoke smoke = instance;
        if (smoke == null) {
            return;
        }
        RuntimeSmokeThreading.runClientTasks();
        if (!started && minecraft.getOverlay() == null) {
            started = true;
            Thread thread = new Thread(() -> smoke.run(minecraft), "Hyperion real-client smoke test");
            thread.setDaemon(true);
            RuntimeSmokeThreading.testThread = thread;
            thread.start();
        }
    }

    /** Called by the test-only mixin after every real frame. */
    public static void onFrameEnd() {
        if (instance != null) {
            RuntimeSmokeThreading.onFrameEnd();
        }
    }

    /** Test-only observation of FastQuit's shutdown wait. */
    public static void onFastQuitExitStart() {
        RuntimeSmoke smoke = instance;
        if (smoke == null || smoke.server == null) {
            return;
        }
        synchronized (FAST_QUIT_MONITOR) {
            if (fastQuitServer == null) {
                fastQuitServer = smoke.server;
                fastQuitWasSaving = FastQuit.savingWorlds.containsKey(smoke.server)
                        && !smoke.server.isShutdown();
                fastQuitExitStarted = true;
            }
        }
    }

    /** Test-only observation of FastQuit's shutdown wait. */
    public static void onFastQuitExitEnd() {
        synchronized (FAST_QUIT_MONITOR) {
            if (fastQuitServer != null && !fastQuitExitReturned) {
                fastQuitShutdownAtReturn = fastQuitServer.isShutdown();
                fastQuitExitReturned = true;
                FAST_QUIT_MONITOR.notifyAll();
            }
        }
    }

    private void run(Minecraft minecraft) {
        try {
            Files.deleteIfExists(resultPath());
            prepareAndOpenWorld();
            clickCreateWorld();
            awaitWorld();
            verifyProfilerCommands();

            server = computeOnClient(client -> client.getSingleplayerServer());
            if (server == null) {
                throw new AssertionError("The world loaded without an integrated server");
            }
            awaitChunks();
            captureGpuAndScreenshot();
            serverTicksAtStart = server.getTickCount();
            runServerCommand("time set day");

            warmUp();
            Measurement measurement = measure();
            int serverTicksAfter = server.getTickCount();
            if (serverTicksAfter <= serverTicksAtStart) {
                throw new AssertionError("The integrated server did not advance its tick counter");
            }
            List<String> losSummary = LosCacheRuntimeTest.run();
            writeFrameSamples(measurement);
            closeWorld();
            writeSummary(measurement, serverTicksAfter, losSummary);
            writeResult("PASS\n");
            LOGGER.info("HYPERION_RUNTIME_SMOKE PASS: integrated server ticked, world rendered, {} frames sampled", SAMPLE_FRAMES);
        } catch (Throwable throwable) {
            StringWriter trace = new StringWriter();
            throwable.printStackTrace(new PrintWriter(trace));
            LOGGER.error("HYPERION_RUNTIME_SMOKE FAIL", throwable);
            try {
                writeResult("FAIL\n" + trace);
            } catch (IOException ioException) {
                LOGGER.error("Could not write the smoke-test result", ioException);
            }
        } finally {
            RuntimeSmokeThreading.onClientLater(() -> Minecraft.getInstance().stop());
        }
    }

    private void prepareAndOpenWorld() throws Exception {
        onClient(client -> {
            client.setWindowActive(true);
            client.options.pauseOnLostFocus = false;
            client.options.onboardAccessibility = false;
            client.options.tutorialStep = TutorialSteps.NONE;
            client.options.cloudStatus().set(CloudStatus.OFF);
            client.options.renderDistance().set(5);
            CreateWorldScreen.openFresh(client, client.screen);
        });
        onClient(client -> {
            if (!(client.screen instanceof CreateWorldScreen screen)) {
                throw new AssertionError("CreateWorldScreen.openFresh did not open the Create World screen");
            }
            WorldCreationUiState settings = screen.getUiState();
            settings.setWorldType(new WorldCreationUiState.WorldTypeEntry(
                    settings.getSettings().worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT)));
            settings.setSeed("1");
            settings.setGenerateStructures(false);
        });
    }

    private void clickCreateWorld() throws Exception {
        clickButton("selectWorld.create");
    }

    private void awaitWorld() throws Exception {
        long deadline = System.nanoTime() + WORLD_TIMEOUT_NANOS;
        while (true) {
            if (computeOnClient(RuntimeSmoke::isExperimentalWarning)) {
                clickButton("gui.yes");
                continue;
            }
            if (computeOnClient(client -> client.screen instanceof BackupConfirmScreen)) {
                clickButton("selectWorld.backupJoinSkipButton");
                continue;
            }
            boolean loaded = computeOnClient(client -> client.level != null && client.player != null
                    && client.getSingleplayerServer() != null
                    && !(client.screen instanceof LevelLoadingScreen)
                    && !(client.screen instanceof ReceivingLevelScreen));
            if (loaded) {
                return;
            }
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("Timed out loading the isolated singleplayer world");
            }
            RuntimeSmokeThreading.waitFrames(1);
        }
    }

    private void verifyProfilerCommands() throws Exception {
        onClient(client -> {
            var dispatcher = ClientCommandManager.getActiveDispatcher();
            if (dispatcher == null) {
                throw new AssertionError("The client command dispatcher was not initialized");
            }
            var hyperion = dispatcher.getRoot().getChild("hyperion");
            if (hyperion == null) {
                throw new AssertionError("The /hyperion command was not registered");
            }
            for (String command : List.of("benchmark", "cancel", "status")) {
                if (hyperion.getChild(command) == null) {
                    throw new AssertionError("Missing /hyperion " + command + " command");
                }
            }
            LOGGER.info("Hyperion client commands registered for chat completion");
        });
    }

    private void awaitChunks() throws Exception {
        long deadline = System.nanoTime() + WORLD_TIMEOUT_NANOS;
        while (true) {
            boolean ready = computeOnClient(client -> {
                if (client.level == null || client.player == null || client.levelRenderer == null) {
                    return false;
                }
                var center = client.player.chunkPosition();
                return client.level.getChunkSource().hasChunk(center.x, center.z)
                        && client.levelRenderer.hasRenderedAllSections();
            });
            if (ready) {
                // Let the just-ready sections reach the framebuffer before taking the screenshot.
                RuntimeSmokeThreading.waitFrames(10);
                return;
            }
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("Timed out waiting for rendered chunks");
            }
            RuntimeSmokeThreading.waitFrames(1);
        }
    }

    private void captureGpuAndScreenshot() throws Exception {
        onClient(client -> {
            gpuRenderer = GL11.glGetString(GL11.GL_RENDERER);
            gpuVendor = GL11.glGetString(GL11.GL_VENDOR);
            gpuVersion = GL11.glGetString(GL11.GL_VERSION);
            Path folder = gameDir.resolve("screenshots");
            Files.createDirectories(folder);
            screenshot = folder.resolve("integrated-server.png");
            try (NativeImage image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
                image.writeToFile(screenshot);
            }
        });
    }

    private void warmUp() throws Exception {
        int completed = 0;
        while (completed < WARMUP_FRAMES) {
            int chunk = Math.min(ACTIVITY_INTERVAL, WARMUP_FRAMES - completed);
            rotateCamera();
            if (completed > 0) {
                scheduleBlockActivity();
            }
            RuntimeSmokeThreading.waitFrames(chunk);
            completed += chunk;
        }
    }

    private Measurement measure() throws Exception {
        int firstFrame = RuntimeSmokeThreading.frameCount();
        int remaining = SAMPLE_FRAMES;
        while (remaining > 0) {
            int chunk = Math.min(ACTIVITY_INTERVAL, remaining);
            rotateCamera();
            scheduleBlockActivity();
            RuntimeSmokeThreading.waitFrames(chunk);
            remaining -= chunk;
        }
        List<Long> allDurations = RuntimeSmokeThreading.frameDurations();
        int from = firstFrame;
        int to = firstFrame + SAMPLE_FRAMES;
        if (from < 0 || to > allDurations.size()) {
            throw new AssertionError("Frame clock did not produce the requested samples: " + allDurations.size());
        }
        return new Measurement(firstFrame, new ArrayList<>(allDurations.subList(from, to)));
    }

    private void rotateCamera() throws Exception {
        onClient(client -> {
            if (client.player != null) {
                client.player.setYRot(client.player.getYRot() + 0.35f);
            }
        });
    }

    private void scheduleBlockActivity() throws Exception {
        BlockPos pos = computeOnClient(client -> client.player.blockPosition().offset(3, 4, 3));
        String base = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        runServerCommand("setblock " + base + " minecraft:stone replace");
        runServerCommand("setblock " + base + " minecraft:air destroy");
    }

    private void runServerCommand(String command) throws Exception {
        serverCommands.incrementAndGet();
        RuntimeSmokeThreading.onServer(server, integrated -> {
            integrated.getCommands().performPrefixedCommand(integrated.createCommandSourceStack(), command);
            return null;
        });
    }

    private void closeWorld() throws Exception {
        onClient(client -> {
            if (client.level != null) {
                client.level.disconnect();
                client.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
            }
        });

        // Stop while FastQuit can still have a world saving in the background.
        onClient(client -> client.stop());

        long deadline = System.nanoTime() + WORLD_TIMEOUT_NANOS;
        synchronized (FAST_QUIT_MONITOR) {
            while (!fastQuitExitReturned && System.nanoTime() < deadline) {
                FAST_QUIT_MONITOR.wait(100);
            }
        }
        if (!fastQuitExitStarted || !fastQuitWasSaving || !fastQuitExitReturned
                || !fastQuitShutdownAtReturn) {
            throw new AssertionError("FastQuit shutdown wait was not verified: started="
                    + fastQuitExitStarted + ", saving=" + fastQuitWasSaving
                    + ", returned=" + fastQuitExitReturned
                    + ", shutdownAtReturn=" + fastQuitShutdownAtReturn);
        }
    }

    private void writeFrameSamples(Measurement measurement) throws IOException {
        Path path = gameDir.resolve("runtime-smoke-frames.csv");
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write("frame,duration_ns");
            writer.newLine();
            for (int i = 0; i < measurement.durations.size(); i++) {
                writer.write((measurement.firstFrame + i + 1) + "," + measurement.durations.get(i));
                writer.newLine();
            }
        }
    }

    private void writeSummary(Measurement measurement, int serverTicksAfter, List<String> losSummary) throws IOException {
        long totalNanos = 0;
        long minimum = Long.MAX_VALUE;
        long maximum = 0;
        for (long duration : measurement.durations) {
            totalNanos += duration;
            minimum = Math.min(minimum, duration);
            maximum = Math.max(maximum, duration);
        }
        List<Long> sorted = new ArrayList<>(measurement.durations);
        sorted.sort(Comparator.naturalOrder());
        long p95 = sorted.get(Math.max(0, (int) Math.ceil(sorted.size() * 0.95) - 1));
        double averageMs = totalNanos / (double) measurement.durations.size() / 1_000_000.0;
        double fps = totalNanos == 0 ? 0 : measurement.durations.size() * 1_000_000_000.0 / totalNanos;

        Path path = gameDir.resolve("runtime-smoke-summary.txt");
        List<String> lines = new ArrayList<>(List.of(
                "status=MEASURED",
                "minecraft=1.21.1",
                "java=" + System.getProperty("java.version"),
                "os=" + System.getProperty("os.name") + " " + System.getProperty("os.version"),
                "gpu_renderer=" + gpuRenderer,
                "gpu_vendor=" + gpuVendor,
                "gpu_version=" + gpuVersion,
                "hyperion_compatible=" + Hyperion.IS_COMPATIBLE,
                "hyperion_enabled=" + Hyperion.IS_ENABLED,
                "hyperion_sparse_buffer=" + Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER,
                "integrated_server=true",
                "server_ticks_at_start=" + serverTicksAtStart,
                "server_ticks_after=" + serverTicksAfter,
                "server_commands=" + serverCommands.get(),
                "warmup_frames=" + WARMUP_FRAMES,
                "sample_frames=" + measurement.durations.size(),
                "average_fps=" + fps,
                "average_frame_ms=" + averageMs,
                "minimum_frame_ms=" + minimum / 1_000_000.0,
                "maximum_frame_ms=" + maximum / 1_000_000.0,
                "p95_frame_ms=" + p95 / 1_000_000.0,
                "screenshot=" + (screenshot == null ? "missing" : gameDir.relativize(screenshot)),
                "frame_samples=runtime-smoke-frames.csv"
        ));
        lines.addAll(losSummary);
        Files.write(path, lines, StandardCharsets.UTF_8);
    }

    private Path resultPath() {
        return gameDir.resolve("runtime-smoke-result.txt");
    }

    private void writeResult(String result) throws IOException {
        Files.writeString(resultPath(), result, StandardCharsets.UTF_8);
    }

    private static boolean isExperimentalWarning(Minecraft client) {
        if (!(client.screen instanceof ConfirmScreen screen)
                || !(screen.getTitle().getContents() instanceof TranslatableContents title)) {
            return false;
        }
        return "selectWorld.warning.experimental.title".equals(title.getKey());
    }

    private static void clickButton(String translationKey) throws Exception {
        onClient(client -> {
            if (!clickButton(client.screen, translationKey)) {
                throw new AssertionError("Could not find button '" + translationKey + "' in screen '"
                        + (client.screen == null ? "null" : client.screen.getClass().getName()) + "'");
            }
        });
    }

    private static boolean clickButton(Screen screen, String translationKey) {
        if (screen == null) {
            return false;
        }
        String text = Component.translatable(translationKey).getString();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget && pressIfMatches(widget, text)) {
                return true;
            }
            if (child instanceof LayoutElement layout) {
                boolean[] found = {false};
                layout.visitWidgets(widget -> {
                    if (!found[0]) {
                        found[0] = pressIfMatches(widget, text);
                    }
                });
                if (found[0]) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean pressIfMatches(AbstractWidget widget, String text) {
        if (widget instanceof Button button && text.equals(button.getMessage().getString())) {
            button.onPress();
            return true;
        }
        return false;
    }

    private interface ClientAction {
        void run(Minecraft client) throws Throwable;
    }

    private interface ClientTask<T> {
        T run(Minecraft client) throws Throwable;
    }

    private static void onClient(ClientAction task) throws Exception {
        invokeClient(() -> {
            task.run(Minecraft.getInstance());
            return null;
        });
    }

    private static <T> T computeOnClient(ClientTask<T> task) throws Exception {
        return invokeClient(() -> task.run(Minecraft.getInstance()));
    }

    private static <T> T invokeClient(RuntimeSmokeThreading.Task<T> task) throws Exception {
        try {
            return RuntimeSmokeThreading.onClient(task);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable throwable) {
            if (throwable instanceof Exception exception) {
                throw exception;
            }
            throw new AssertionError(throwable);
        }
    }

    private record Measurement(int firstFrame, List<Long> durations) {
    }
}
