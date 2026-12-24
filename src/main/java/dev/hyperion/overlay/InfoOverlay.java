package dev.hyperion.overlay;

import dev.hyperion.Hyperion;
import dev.hyperion.config.HyperionConfig;
import dev.hyperion.config.UpscalingMode;
import dev.hyperion.upscaling.DrsController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Optional in-game info overlay (top-left corner): FPS, smoothed frame
 * time, effective render scale, biome under the player and coordinates.
 * Lines are recomputed twice a second and drawn from the cached copy in
 * between. The FPS sampler is shared with the window-title stats.
 * All entry points run on the render thread from the Gui render hook.
 */
public final class InfoOverlay {
    private static final long SAMPLE_INTERVAL_NANOS = 500_000_000L;

    private static volatile int currentFps;
    private static long samplerStartNanos;
    private static int framesInWindow;

    private static long lastLinesNanos;
    private static List<String> cachedLines = List.of();

    private InfoOverlay() {
    }

    public static int currentFps() {
        return currentFps;
    }

    /** Resets the FPS sampling window (used after a hi-res capture hitch). */
    public static void resetSampler() {
        samplerStartNanos = System.nanoTime();
        framesInWindow = 0;
    }

    /** Counts one rendered frame; refreshes {@link #currentFps()} twice a second. */
    public static void tickSampler() {
        long now = System.nanoTime();
        if (samplerStartNanos == 0L) {
            samplerStartNanos = now;
            framesInWindow = 0;
            return;
        }
        framesInWindow++;
        long elapsed = now - samplerStartNanos;
        if (elapsed >= SAMPLE_INTERVAL_NANOS) {
            currentFps = (int) Math.round(framesInWindow * 1_000_000_000.0 / elapsed);
            samplerStartNanos = now;
            framesInWindow = 0;
        }
    }

    /**
     * Pure line formatting (unit-testable). A negative {@code scalePercent}
     * omits the scale line; a null/empty biome omits the biome line.
     */
    public static List<String> buildLines(int fps, double frameMs, int scalePercent,
                                          boolean drsActive, String biomeName,
                                          int x, int y, int z) {
        List<String> lines = new ArrayList<>(4);
        if (frameMs >= 0.0) {
            lines.add("FPS: " + fps + "  |  "
                    + String.format(Locale.ROOT, "%.1f", frameMs) + " ms");
        } else {
            lines.add("FPS: " + fps);
        }
        if (scalePercent >= 0) {
            lines.add("Render scale: " + scalePercent + "%" + (drsActive ? " (DRS)" : ""));
        }
        if (biomeName != null && !biomeName.isEmpty()) {
            lines.add("Biome: " + biomeName);
        }
        lines.add("XYZ: " + x + " / " + y + " / " + z);
        return lines;
    }

    /** Gui-render hook: samples FPS when either HUD feature is on, draws the overlay when enabled. */
    public static void render(GuiGraphics graphics, Minecraft mc) {
        HyperionConfig config = Hyperion.config;
        if (config == null) {
            return;
        }
        if (config.info_overlay_enabled || config.title_stats_enabled) {
            tickSampler();
        }
        if (!config.info_overlay_enabled || mc.player == null || mc.level == null
                || mc.options.hideGui) {
            return;
        }

        long now = System.nanoTime();
        if (now - lastLinesNanos >= SAMPLE_INTERVAL_NANOS || cachedLines.isEmpty()) {
            lastLinesNanos = now;
            BlockPos pos = mc.player.blockPosition();
            String biome = mc.player.level().getBiome(pos).unwrapKey()
                    .map(key -> {
                        String id = key.location().toString();
                        return id.startsWith("minecraft:")
                                ? id.substring("minecraft:".length()) : id;
                    })
                    .orElse("unknown");
            boolean upscalingOn = config.upscaling_mode != UpscalingMode.OFF;
            int scale = upscalingOn ? DrsController.effectivePercent(config) : -1;
            cachedLines = buildLines(currentFps, DrsController.getEmaFrameMs(), scale,
                    upscalingOn && config.drs_enabled, biome,
                    pos.getX(), pos.getY(), pos.getZ());
        }

        Font font = mc.font;
        int width = 0;
        for (String line : cachedLines) {
            width = Math.max(width, font.width(line));
        }
        int x = 4;
        int y = 4;
        graphics.fill(x, y, x + width + 8, y + cachedLines.size() * 10 + 4, 0x70000000);
        for (int i = 0; i < cachedLines.size(); i++) {
            graphics.drawString(font, cachedLines.get(i), x + 4, y + 3 + i * 10,
                    i == 0 ? 0xFFFF55 : 0xFFFFFF, true);
        }
    }
}
