package dev.hyperion.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FastUiCompatibilityTest {
    @Test
    void fastUiRequiresSodiumAndTheConfigToggle() {
        assertTrue(FastUiCompatibility.shouldApply(true, false, false, true));
        assertFalse(FastUiCompatibility.shouldApply(false, false, false, true));
        assertFalse(FastUiCompatibility.shouldApply(true, false, false, false));
    }

    @Test
    void irisDisablesFastUiWithoutDisablingSodiumAndIrisItself() {
        assertFalse(FastUiCompatibility.shouldApply(true, true, false, true));
        assertFalse(FastUiCompatibility.shouldApply(true, true, false, false));
    }

    @Test
    void immediatelyFastRemainsMutuallyExclusive() {
        assertFalse(FastUiCompatibility.shouldApply(true, false, true, true));
        assertFalse(FastUiCompatibility.shouldApply(true, true, true, true));
    }

    @Test
    void irisWithoutSodiumDoesNotEnableFastUi() {
        assertFalse(FastUiCompatibility.shouldApply(false, true, false, true));
    }
}
