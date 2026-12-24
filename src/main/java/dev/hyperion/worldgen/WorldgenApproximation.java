package dev.hyperion.worldgen;

/**
 * Single source of truth for whether the near-vanilla approximation fast
 * paths (coarse noise grid, biome/material reuse) are active.
 *
 * <p>Initial value mirrors the historical JVM-property gating: normal runs
 * enable it unless explicitly disabled; probe runs only when the
 * approximation arm opts in, keeping probe reference arms vanilla-exact.
 * In production (non-probe) runs the in-game config toggle can flip the
 * value at runtime via {@link #setEnabledFromConfig}; the JVM hard-disable
 * property always wins. Cell size is snapshotted per chunk when its
 * NoiseChunk is constructed, so a mid-generation flip cannot tear a chunk:
 * the worst case is one chunk finishing on the slower path.</p>
 */
public final class WorldgenApproximation {
    private static final boolean PROBE = Boolean.getBoolean("hyperion.worldgen.probe");
    private static final boolean HARD_DISABLED =
            Boolean.getBoolean("hyperion.worldgen.disableNoiseGridApproximation")
                    || (PROBE && Boolean.getBoolean("hyperion.worldgen.probe.disableNoiseGridApproximation"));
    // Volatile: hot mixin paths read this per block/cell. A plain volatile
    // read stays far below the cost of the old per-call property lookups
    // (which measured ~12% of pipeline samples) while allowing the config
    // toggle to apply without a restart.
    private static volatile boolean enabled = !HARD_DISABLED
            && (!PROBE || Boolean.getBoolean("hyperion.worldgen.approximateNoiseGrid"));

    static {
        // Probe A/B scripts verify arm gating from these log lines.
        if (PROBE) {
            org.slf4j.LoggerFactory.getLogger(WorldgenApproximation.class).info(
                    enabled ? "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_ENABLED"
                            : "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_DISABLED");
        }
    }

    private WorldgenApproximation() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Applies the in-game config toggle; ignored in probe runs and under the JVM hard-disable. */
    public static void setEnabledFromConfig(boolean value) {
        if (!PROBE && !HARD_DISABLED) {
            enabled = value;
        }
    }
}
