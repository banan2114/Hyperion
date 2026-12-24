package dev.hyperion.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier implication chain: ultra implies the approximation, turbo
 * implies ultra, turbo-max implies turbo; clearing a tier restores
 * the plain state below it. Static state is restored to the
 * production defaults afterwards so sibling tests are unaffected.
 */
class WorldgenApproximationTest {
    @Test
    void ultraImpliesApproximationAndCanBeCleared() {
        try {
            WorldgenApproximation.setEnabledFromConfig(false);
            WorldgenApproximation.setUltraFromConfig(true);
            assertTrue(WorldgenApproximation.isUltraEnabled());
            assertTrue(WorldgenApproximation.isEnabled());

            WorldgenApproximation.setUltraFromConfig(false);
            assertFalse(WorldgenApproximation.isUltraEnabled());
            assertFalse(WorldgenApproximation.isEnabled());
        } finally {
            restoreDefaults();
        }
    }

    @Test
    void turboImpliesUltraAndApproximationAndCanBeCleared() {
        try {
            WorldgenApproximation.setEnabledFromConfig(false);
            WorldgenApproximation.setUltraFromConfig(false);
            WorldgenApproximation.setTurboFromConfig(true);
            assertTrue(WorldgenApproximation.isTurboEnabled());
            assertTrue(WorldgenApproximation.isUltraEnabled());
            assertTrue(WorldgenApproximation.isEnabled());

            WorldgenApproximation.setTurboFromConfig(false);
            assertFalse(WorldgenApproximation.isTurboEnabled());
            assertFalse(WorldgenApproximation.isUltraEnabled());
            assertFalse(WorldgenApproximation.isEnabled());
        } finally {
            restoreDefaults();
        }
    }

    @Test
    void turboMaxImpliesAllLowerTiersAndCanBeCleared() {
        try {
            WorldgenApproximation.setEnabledFromConfig(false);
            WorldgenApproximation.setUltraFromConfig(false);
            WorldgenApproximation.setTurboFromConfig(false);
            WorldgenApproximation.setTurboMaxFromConfig(true);
            assertTrue(WorldgenApproximation.isTurboMaxEnabled());
            assertTrue(WorldgenApproximation.isTurboEnabled());
            assertTrue(WorldgenApproximation.isUltraEnabled());
            assertTrue(WorldgenApproximation.isEnabled());

            WorldgenApproximation.setTurboMaxFromConfig(false);
            assertFalse(WorldgenApproximation.isTurboMaxEnabled());
            assertFalse(WorldgenApproximation.isTurboEnabled());
            assertFalse(WorldgenApproximation.isUltraEnabled());
            assertFalse(WorldgenApproximation.isEnabled());
        } finally {
            restoreDefaults();
        }
    }

    private void restoreDefaults() {
        WorldgenApproximation.setTurboMaxFromConfig(false);
        WorldgenApproximation.setTurboFromConfig(false);
        WorldgenApproximation.setUltraFromConfig(false);
        WorldgenApproximation.setEnabledFromConfig(true);
    }
}
