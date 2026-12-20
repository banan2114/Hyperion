package dev.hyperion.upscaling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Fsr1MathTest {
    @Test
    void nativePathIsExplicitlyBypassed() {
        assertFalse(Fsr1Math.isScaling(false, 75));
        assertFalse(Fsr1Math.isScaling(true, 100));
        assertTrue(Fsr1Math.isScaling(true, 75));
    }

    @Test
    void dimensionsAreReducedAndNeverExceedNativeSize() {
        assertEquals(1440, Fsr1Math.scaleDimension(1920, 75));
        assertEquals(810, Fsr1Math.scaleDimension(1080, 75));
        assertEquals(960, Fsr1Math.scaleDimension(1920, 50));
        assertEquals(1920, Fsr1Math.scaleDimension(1920, 100));
        assertEquals(1, Fsr1Math.scaleDimension(1, 50));
    }

    @Test
    void invalidDimensionsAndScalesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> Fsr1Math.scaleDimension(0, 75));
        assertThrows(IllegalArgumentException.class, () -> Fsr1Math.scaleDimension(1920, 49));
        assertThrows(IllegalArgumentException.class, () -> Fsr1Math.scaleDimension(1920, 101));
    }
}
