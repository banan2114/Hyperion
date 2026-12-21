package dev.hyperion.worldgen;

/**
 * Single source of truth for whether the near-vanilla approximation fast
 * paths (coarse noise grid, biome/material reuse) are active. Mirrors the
 * gating in HyperionMixinPlugin for NoiseSettingsApproximationMixin: normal
 * runs enable it unless explicitly disabled; probe runs only when the
 * approximation arm opts in, keeping probe reference arms vanilla-exact.
 */
public final class WorldgenApproximation {
    private WorldgenApproximation() {
    }

    public static boolean isEnabled() {
        boolean probe = Boolean.getBoolean("hyperion.worldgen.probe");
        boolean disabled = Boolean.getBoolean("hyperion.worldgen.disableNoiseGridApproximation")
                || (probe && Boolean.getBoolean("hyperion.worldgen.probe.disableNoiseGridApproximation"));
        return !disabled && (!probe || Boolean.getBoolean("hyperion.worldgen.approximateNoiseGrid"));
    }
}
