package dev.hyperion.upscaling;

/** CPU-side dimension rules for the FSR 1.0 prototype. */
public final class Fsr1Math {
    public static final int MIN_RENDER_SCALE_PERCENT = 50;
    public static final int MAX_RENDER_SCALE_PERCENT = 100;

    private Fsr1Math() {
    }

    public static boolean isScaling(boolean enabled, int renderScalePercent) {
        return enabled && renderScalePercent < MAX_RENDER_SCALE_PERCENT;
    }

    public static int scaleDimension(int nativeSize, int renderScalePercent) {
        if (nativeSize <= 0) {
            throw new IllegalArgumentException("nativeSize must be positive");
        }
        if (renderScalePercent < MIN_RENDER_SCALE_PERCENT
                || renderScalePercent > MAX_RENDER_SCALE_PERCENT) {
            throw new IllegalArgumentException("renderScalePercent must be in [50, 100]");
        }
        long scaled = Math.round(nativeSize * (renderScalePercent / 100.0));
        return (int) Math.max(1L, Math.min(nativeSize, scaled));
    }
}
