package dev.hyperion.upscaling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The DRS adjustment step: scale down over budget, scale up with
 * headroom, hold inside the hysteresis deadband, always clamped to
 * [min, max]. Pure arithmetic - no GL or config state involved.
 */
class DrsControllerTest {
    @Test
    void scalesDownWhenOverBudget() {
        double next = DrsController.adjust(75.0, 30.0, 16.0, 50, 75);
        assertTrue(next < 75.0, "over-budget frames must reduce the scale");
        assertTrue(next >= 50.0);
    }

    @Test
    void scalesUpWithHeadroom() {
        double next = DrsController.adjust(50.0, 8.0, 16.0, 50, 75);
        assertTrue(next > 50.0, "headroom must raise the scale back up");
        assertTrue(next <= 75.0);
    }

    @Test
    void deadbandHoldsScale() {
        assertEquals(75.0, DrsController.adjust(75.0, 16.5, 16.0, 50, 75));
        assertEquals(60.0, DrsController.adjust(60.0, 14.0, 16.0, 50, 75));
    }

    @Test
    void clampsToMinAndMax() {
        assertEquals(50.0, DrsController.adjust(50.0, 100.0, 16.0, 50, 75));
        assertEquals(75.0, DrsController.adjust(75.0, 1.0, 16.0, 50, 75));
        // Out-of-range current values clamp first, then hold in deadband.
        assertEquals(75.0, DrsController.adjust(95.0, 16.0, 16.0, 50, 75));
        assertEquals(50.0, DrsController.adjust(20.0, 16.0, 16.0, 50, 75));
    }
}
