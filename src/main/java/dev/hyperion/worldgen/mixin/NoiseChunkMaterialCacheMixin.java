package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.MaterialCacheAccess;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Pins the filling thread's material cache on the NoiseChunk so the
 * per-block reuse prediction (NoiseChunkInterpolationMixin) and the
 * per-cell calculation (MaterialRuleListMixin) read a plain field
 * instead of ThreadLocal.get. A chunk's noise fill runs on a single
 * generation thread (chunk steps are sequential), and the cache keys
 * are world positions, so pinning per chunk loses no cross-chunk
 * hits; the thread check re-pins if a chunk instance is ever refilled
 * on a different thread. Cache storage stays thread-local, and the
 * calculator fully key-checks every entry, so even a stale pin can
 * only miss, never produce a wrong block.
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkMaterialCacheMixin implements MaterialCacheAccess {

    @Unique
    private WorldgenMaterialRuleCalculator.MaterialCache hyperion$materialCache;

    @Unique
    private Thread hyperion$materialCacheThread;

    @Override
    public WorldgenMaterialRuleCalculator.MaterialCache hyperion$materialCache() {
        Thread thread = Thread.currentThread();
        WorldgenMaterialRuleCalculator.MaterialCache cache = this.hyperion$materialCache;
        if (cache == null || this.hyperion$materialCacheThread != thread) {
            cache = WorldgenMaterialRuleCalculator.currentThreadCache();
            this.hyperion$materialCache = cache;
            this.hyperion$materialCacheThread = thread;
        }
        return cache;
    }
}
