package dev.hyperion.worldgen;

/**
 * Duck interface for the per-chunk pinned material-cache reference
 * (see NoiseChunkMaterialCacheMixin). The pin points at the filling
 * thread's cache, so column-reuse probes read a plain field instead
 * of paying a ThreadLocal lookup per block.
 */
public interface MaterialCacheAccess {
    WorldgenMaterialRuleCalculator.MaterialCache hyperion$materialCache();
}
