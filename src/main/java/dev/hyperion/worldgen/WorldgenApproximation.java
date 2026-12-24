package dev.hyperion.worldgen;

/**
 * Single source of truth for whether the near-vanilla approximation fast
 * paths (coarse noise grid, biome/material reuse) are active. Mirrors the
 * gating in HyperionMixinPlugin for NoiseSettingsApproximationMixin: normal
 * runs enable it unless explicitly disabled; probe runs only when the
 * approximation arm opts in, keeping probe reference arms vanilla-exact.
 */
public final class WorldgenApproximation {
    // Every supported run fixes these switches at JVM launch (production
    // flags and per-arm probe properties alike), so resolve the value
    // once. isEnabled() is consulted from per-block mixin paths; calling
    // Boolean.getBoolean on every call measured ~12% of pipeline profile
    // samples inside java.util.Properties.getProperty.
    private static final boolean ENABLED = compute();

    private WorldgenApproximation() {
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    private static boolean compute() {
        boolean probe = Boolean.getBoolean("hyperion.worldgen.probe");
        boolean disabled = Boolean.getBoolean("hyperion.worldgen.disableNoiseGridApproximation")
                || (probe && Boolean.getBoolean("hyperion.worldgen.probe.disableNoiseGridApproximation"));
        return !disabled && (!probe || Boolean.getBoolean("hyperion.worldgen.approximateNoiseGrid"));
    }
}
