package dev.hyperion.overlay;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure formatting of the info overlay lines and the window-title suffix:
 * no GL, config or Minecraft instance state involved.
 */
class OverlayFormatTest {
    @Test
    void linesIncludeScaleBiomeAndCoords() {
        List<String> lines = InfoOverlay.buildLines(144, 16.7, 80, true, "plains", 12, 64, -34);
        assertEquals(4, lines.size());
        assertTrue(lines.get(0).startsWith("FPS: 144"));
        assertTrue(lines.get(0).contains("16.7 ms"));
        assertEquals("Render scale: 80% (DRS)", lines.get(1));
        assertEquals("Biome: plains", lines.get(2));
        assertEquals("XYZ: 12 / 64 / -34", lines.get(3));
    }

    @Test
    void linesOmitScaleAndBiomeWhenAbsent() {
        List<String> lines = InfoOverlay.buildLines(60, -1.0, -1, false, null, 0, 70, 0);
        assertEquals(2, lines.size());
        assertEquals("FPS: 60", lines.get(0));
        assertEquals("XYZ: 0 / 70 / 0", lines.get(1));
    }

    @Test
    void titleSuffixRoundTrips() {
        String titled = WindowTitleStats.appendStats("Minecraft 1.21.1", 144, 12, 64, -34);
        assertEquals("Minecraft 1.21.1", WindowTitleStats.stripStatsSuffix(titled));
        assertEquals("Minecraft 1.21.1", WindowTitleStats.stripStatsSuffix("Minecraft 1.21.1"));
        // Re-appending after a strip must not stack suffixes (resizeDisplay title preservation).
        String retitled = WindowTitleStats.appendStats(
                WindowTitleStats.stripStatsSuffix(titled), 98, 1, 2, 3);
        assertEquals("Minecraft 1.21.1 | 98 FPS | 1 2 3", retitled);
    }
}
