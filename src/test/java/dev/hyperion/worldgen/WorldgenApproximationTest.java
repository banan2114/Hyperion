package dev.hyperion.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ultra tier implies the approximation tier: with ultra on, every
 * isEnabled() consumer takes the approximation path, and clearing ultra
 * restores the plain balanced state. Static state is restored afterwards
 * so sibling tests see the production defaults.
 */
class WorldgenApproximationTest {
    @Test
    void ultraImpliesApproximationAndCanBeCleared() {
        boolean previousEnabled = WorldgenApproximation.isEnabled();
        try {
            WorldgenApproximation.setEnabledFromConfig(false);
            WorldgenApproximation.setUltraFromConfig(true);
            assertTrue(WorldgenApproximation.isUltraEnabled());
            assertTrue(WorldgenApproximation.isEnabled());

            WorldgenApproximation.setUltraFromConfig(false);
            assertFalse(WorldgenApproximation.isUltraEnabled());
            assertFalse(WorldgenApproximation.isEnabled());
        } finally {
            WorldgenApproximation.setUltraFromConfig(false);
            WorldgenApproximation.setEnabledFromConfig(previousEnabled);
        }
    }
}
