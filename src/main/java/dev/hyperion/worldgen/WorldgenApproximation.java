package dev.hyperion.worldgen;

/**
 * Single source of truth for whether the near-vanilla approximation fast
 * paths (coarse noise grid, biome/material reuse) are active. The
 * experimental ultra tier ({@link #isUltraEnabled()}) implies the
 * approximation and strengthens several of its knobs (taller noise
 * cells, wider biome sharing, skipped sky material work); the turbo
 * tier ({@link #isTurboEnabled()}) implies ultra and additionally
 * simplifies deep underground material evaluation. Both experimental
 * tiers are off by default and only enabled explicitly (config toggle
 * in production, JVM property in probe runs).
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
    // Ultra tier: production default off (config opt-in); probe runs opt
    // in via the ultraNoiseGrid property. Implies isEnabled() below.
    private static volatile boolean ultraEnabled = !HARD_DISABLED
            && PROBE && Boolean.getBoolean("hyperion.worldgen.ultraNoiseGrid");
    // Turbo tier: same opt-in pattern via the turboNoiseGrid probe
    // property. Implies ultra (and therefore the approximation).
    private static volatile boolean turboEnabled = !HARD_DISABLED
            && PROBE && Boolean.getBoolean("hyperion.worldgen.turboNoiseGrid");
    // Turbo-max tier: same opt-in pattern via the turboMaxNoiseGrid
    // probe property. Implies turbo (and therefore ultra/approximation).
    private static volatile boolean turboMaxEnabled = !HARD_DISABLED
            && PROBE && Boolean.getBoolean("hyperion.worldgen.turboMaxNoiseGrid");

    static {
        // Probe A/B scripts verify arm gating from these log lines.
        if (PROBE) {
            org.slf4j.LoggerFactory.getLogger(WorldgenApproximation.class).info(
                    isEnabled() ? "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_ENABLED"
                            : "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_DISABLED");
            if (isUltraEnabled()) {
                org.slf4j.LoggerFactory.getLogger(WorldgenApproximation.class).info(
                        "HYPERION_WORLDGEN_ULTRA_NOISE_GRID_ENABLED");
            }
            if (isTurboEnabled()) {
                org.slf4j.LoggerFactory.getLogger(WorldgenApproximation.class).info(
                        "HYPERION_WORLDGEN_TURBO_NOISE_GRID_ENABLED");
            }
            if (turboMaxEnabled) {
                org.slf4j.LoggerFactory.getLogger(WorldgenApproximation.class).info(
                        "HYPERION_WORLDGEN_TURBO_MAX_NOISE_GRID_ENABLED");
            }
        }
    }

    private WorldgenApproximation() {
    }

    public static boolean isEnabled() {
        return enabled || ultraEnabled || turboEnabled || turboMaxEnabled;
    }

    /** Experimental ultra tier: implies {@link #isEnabled()}; off unless explicitly opted in. */
    public static boolean isUltraEnabled() {
        return ultraEnabled || turboEnabled || turboMaxEnabled;
    }

    /** Experimental turbo tier: implies {@link #isUltraEnabled()}; off unless explicitly opted in. */
    public static boolean isTurboEnabled() {
        return turboEnabled || turboMaxEnabled;
    }

    /** Experimental turbo-max tier: implies {@link #isTurboEnabled()}; off unless explicitly opted in. */
    public static boolean isTurboMaxEnabled() {
        return turboMaxEnabled;
    }

    /** Applies the in-game config toggle; ignored in probe runs and under the JVM hard-disable. */
    public static void setEnabledFromConfig(boolean value) {
        if (!PROBE && !HARD_DISABLED) {
            enabled = value;
        }
    }

    /** Applies the in-game ultra toggle; ignored in probe runs and under the JVM hard-disable. */
    public static void setUltraFromConfig(boolean value) {
        if (!PROBE && !HARD_DISABLED) {
            ultraEnabled = value;
        }
    }

    /** Applies the in-game turbo toggle; ignored in probe runs and under the JVM hard-disable. */
    public static void setTurboFromConfig(boolean value) {
        if (!PROBE && !HARD_DISABLED) {
            turboEnabled = value;
        }
    }

    /** Applies the in-game turbo-max toggle; ignored in probe runs and under the JVM hard-disable. */
    public static void setTurboMaxFromConfig(boolean value) {
        if (!PROBE && !HARD_DISABLED) {
            turboMaxEnabled = value;
        }
    }
}
