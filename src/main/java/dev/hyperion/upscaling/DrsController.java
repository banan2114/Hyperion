package dev.hyperion.upscaling;

import dev.hyperion.config.HyperionConfig;
import dev.hyperion.config.UpscalingMode;

/**
 * Dynamic resolution scaling for FSR 1.0/2.2: adjusts the effective
 * render-scale percentage between the configured minimum and the
 * user's configured scale based on an exponentially smoothed frame
 * time. The frame interval is measured in {@link FsrUpscaler#endFrame}
 * and the effective percentage is consumed when the scaled target
 * size is computed in {@code beginFrame}; FSR2's own resources are
 * allocated at native size, so scale changes only resize the small
 * scaled target (which beginFrame already recreates on dimension
 * changes) and never reallocate shader state.
 *
 * <p>With VSync on, measured frame times clamp at the refresh period,
 * so the target should be set to at least the refresh interval;
 * otherwise DRS reads every frame as over budget and settles at the
 * minimum. All state is touched only from the render thread (the
 * config-toggle path runs there too); volatiles keep the reads safe
 * regardless.</p>
 */
public final class DrsController {
    private static volatile double currentPercent = -1.0;
    private static volatile double emaFrameMs = -1.0;
    private static volatile long lastFrameNanos = -1L;
    private static int framesSinceAdjust;

    private DrsController() {
    }

    /**
     * The render-scale percentage to actually use this frame: the
     * user's configured scale when DRS is off (or upscaling is off),
     * otherwise the controller's current scale clamped into
     * [effective minimum, user scale].
     */
    public static int effectivePercent(HyperionConfig config) {
        if (config == null) {
            return 100;
        }
        int user = config.upscale_render_scale_percent;
        if (!config.drs_enabled || config.upscaling_mode == UpscalingMode.OFF) {
            currentPercent = -1.0;
            return user;
        }
        int min = Math.min(clampPercent(config.drs_min_scale_percent), user);
        double current = currentPercent < 0.0 ? user : currentPercent;
        current = Math.max(min, Math.min(user, current));
        currentPercent = current;
        return (int) Math.round(current);
    }

    /** Smoothed frame time in milliseconds, or -1 before the first sampled frame. */
    public static double getEmaFrameMs() {
        return emaFrameMs;
    }

    /**
     * Forgets the last frame timestamp so the next frame only re-initializes
     * timing instead of measuring an interval that spanned unrelated work
     * (e.g. a hi-res screenshot capture).
     */
    public static void resetTiming() {
        lastFrameNanos = -1L;
        framesSinceAdjust = 0;
    }

    /** Records one rendered frame's interval and periodically re-targets the scale. */
    public static void onFrame(HyperionConfig config) {
        long now = System.nanoTime();
        if (lastFrameNanos < 0L) {
            lastFrameNanos = now;
            return;
        }
        double dtMs = (now - lastFrameNanos) / 1_000_000.0;
        lastFrameNanos = now;
        if (dtMs <= 0.0 || dtMs > 250.0) {
            return;
        }
        emaFrameMs = emaFrameMs < 0.0 ? dtMs : emaFrameMs + (dtMs - emaFrameMs) * 0.08;
        if (config == null || !config.drs_enabled || config.upscaling_mode == UpscalingMode.OFF) {
            currentPercent = -1.0;
            return;
        }
        if (++framesSinceAdjust < 20) {
            return;
        }
        framesSinceAdjust = 0;
        int user = config.upscale_render_scale_percent;
        int min = Math.min(clampPercent(config.drs_min_scale_percent), user);
        double current = currentPercent < 0.0 ? user : currentPercent;
        currentPercent = adjust(current, emaFrameMs, config.drs_target_ms, min, user);
    }

    /**
     * One adjustment step: scale down (relatively large steps) while
     * the smoothed frame time is over budget, scale back up (smaller
     * steps) with clear headroom, hold inside a hysteresis deadband.
     * Always clamped to [minPercent, maxPercent].
     */
    static double adjust(double current, double emaMs, double budgetMs, int minPercent, int maxPercent) {
        double clamped = Math.max(minPercent, Math.min(maxPercent, current));
        if (emaMs > budgetMs * 1.08) {
            clamped -= Math.max(2.0, clamped * 0.06);
        } else if (emaMs < budgetMs * 0.85) {
            clamped += Math.max(1.0, clamped * 0.03);
        }
        return Math.max(minPercent, Math.min(maxPercent, clamped));
    }

    private static int clampPercent(int percent) {
        return Math.max(10, Math.min(100, percent));
    }
}
