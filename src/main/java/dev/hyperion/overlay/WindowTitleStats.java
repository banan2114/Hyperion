package dev.hyperion.overlay;

import dev.hyperion.Hyperion;
import dev.hyperion.config.HyperionConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.regex.Pattern;

/**
 * Appends FPS and player coordinates to the game window title (OptiFine
 * style), applied inside {@code Window.setTitle} via mixin.
 *
 * <p>The appended suffix is stripped again whenever a title passes
 * through, so reconstructing the title from the current one (vanilla
 * {@code Minecraft.resizeDisplay} preserves the title verbatim) can
 * never stack multiple suffixes.</p>
 */
public final class WindowTitleStats {
    private static final Pattern STATS_SUFFIX =
            Pattern.compile(" \\| \\d+ FPS \\| -?\\d+ -?\\d+ -?\\d+$");

    private WindowTitleStats() {
    }

    /** Removes a previously appended stats suffix, if present. */
    public static String stripStatsSuffix(String title) {
        if (title == null) {
            return null;
        }
        return STATS_SUFFIX.matcher(title).replaceFirst("");
    }

    /** {@code base | 144 FPS | 12 64 -34} */
    public static String appendStats(String baseTitle, int fps, int x, int y, int z) {
        return baseTitle + " | " + fps + " FPS | " + x + " " + y + " " + z;
    }

    /**
     * Window.setTitle hook: captures the clean base title and returns the
     * title to actually show. Never throws - early startup calls (before
     * the Minecraft instance or config exist) just get the clean base.
     */
    public static String applyToTitle(String title, Minecraft mc) {
        String base = stripStatsSuffix(title);
        if (base == null) {
            return null;
        }
        try {
            HyperionConfig config = Hyperion.config;
            if (config == null || !config.title_stats_enabled || mc == null || mc.player == null) {
                return base;
            }
            BlockPos pos = mc.player.blockPosition();
            return appendStats(base, InfoOverlay.currentFps(), pos.getX(), pos.getY(), pos.getZ());
        } catch (Throwable t) {
            return base;
        }
    }
}
