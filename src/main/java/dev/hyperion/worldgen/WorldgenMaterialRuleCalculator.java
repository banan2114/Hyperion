package dev.hyperion.worldgen;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;

/** Generation-only material-rule evaluation for NoiseChunk's immutable lists. */
public final class WorldgenMaterialRuleCalculator {
    private WorldgenMaterialRuleCalculator() {
    }

    public static BlockState calculateImmutableList(ImmutableList<?> rules,
                                                     DensityFunction.FunctionContext context) {
        return calculateRulesFrom(rules, 0, context);
    }

    private static BlockState calculateRulesFrom(ImmutableList<?> rules, int startIndex,
                                                  DensityFunction.FunctionContext context) {
        // ImmutableList cannot change size while a rule is being evaluated.
        final int size = rules.size();
        for (int i = startIndex; i < size; i++) {
            NoiseChunk.BlockStateFiller rule = (NoiseChunk.BlockStateFiller) rules.get(i);
            BlockState state = rule.calculate(context);
            if (state != null) {
                return state;
            }
        }
        return null;
    }

    /**
     * Ore-vein results are never shared across a reuse tile: vanilla
     * NoiseChunk builds the rule list as [aquifer, oreVeinifier], and
     * the aquifer rule only ever returns fluids/air, so copper/iron
     * ore, raw blocks and the granite/tuff vein filler can only come
     * from the vein rule. Sharing one of those across 8x8 columns
     * paints a one-block-thick ore slab (or erases the vein for the
     * rest of the tile); skipping the cache store for vein results
     * makes those (rare) tiles evaluate per block instead, at
     * negligible total cost.
     */
    private static boolean isVeinState(BlockState state) {
        return state != null && (state.is(Blocks.COPPER_ORE)
                || state.is(Blocks.IRON_ORE)
                || state.is(Blocks.DEEPSLATE_IRON_ORE)
                || state.is(Blocks.RAW_COPPER_BLOCK)
                || state.is(Blocks.RAW_IRON_BLOCK)
                || state.is(Blocks.GRANITE)
                || state.is(Blocks.TUFF));
    }

    /**
     * Turbo deep misses: keep the cave/solid shape via the density
     * sign instead of filling deep caves with stone. Non-positive
     * density returns AIR directly, skipping the aquifer fluid search
     * (deep caves stay dry). Positive density means the aquifer rule
     * would return null, so only the remaining rules (ore veins) run,
     * exactly as vanilla would evaluate them for a solid block. Falls
     * back to the full rule list when the density accessor is absent.
     */
    private static BlockState calculateTurboDeep(ImmutableList<?> rules,
                                                  DensityFunction.FunctionContext context,
                                                  NoiseChunk chunk) {
        if (chunk instanceof FullNoiseAccess access) {
            DensityFunction fullNoise = access.hyperion$fullNoiseDensity();
            if (fullNoise != null) {
                if (fullNoise.compute(context) <= 0.0) {
                    return Blocks.AIR.defaultBlockState();
                }
                return calculateRulesFrom(rules, 1, context);
            }
        }
        return calculateImmutableList(rules, context);
    }

    // Approximation-mode reuse: material rules dominate per-block cost in
    // doFill. Share one result across each 8x8 column at the same Y. Y stays
    // exact, so surface banding (grass/dirt/stone by depth) is preserved;
    // material boundaries can shift by at most seven blocks horizontally. The
    // cache is direct-mapped and thread-local (generation threads each own
    // one), keyed by quantized position plus rule-list identity and size;
    // collisions only miss. Callers pin the filling thread's cache on the
    // NoiseChunk (NoiseChunkMaterialCacheMixin) and pass it in, so the
    // per-block probes read a field instead of paying ThreadLocal.get per
    // block; the storage itself stays thread-local. Lives outside the mixin
    // class because Mixin forbids referencing inner classes of a mixin
    // directly.
    // Ultra tier only: blocks this far above the preliminary surface are
    // answered with AIR on a material-cache miss, skipping the aquifer
    // fluid computation (and ore-vein evaluation) that vanilla runs for
    // every above-terrain tile. The margin covers the cell-height step of
    // the preliminary scan plus the jaggedness gap between preliminary
    // and final density. The turbo tier tightens the sky margin and adds
    // the deep shortcut below.
    private static final int ULTRA_SKY_MARGIN = 32;
    private static final int TURBO_SKY_MARGIN = 8;
    // Turbo tier only: misses this far below the preliminary surface use
    // the density-sign deep policy (calculateTurboDeep): cave shape and
    // ore veins are preserved, aquifer fluids are skipped (deep caves
    // stay dry). The preliminary surface level is quart-cached by
    // NoiseChunk, so one probe per material miss stays cheap.
    private static final int TURBO_DEEP_MARGIN = 48;

    private static final int CACHE_SIZE = 16384;
    private static final int CACHE_MASK = CACHE_SIZE - 1;
    private static final ThreadLocal<MaterialCache> MATERIAL_CACHE = ThreadLocal.withInitial(MaterialCache::new);

    /** The calling generation thread's cache. Chunk mixins pin this once per
     *  chunk (NoiseChunkMaterialCacheMixin) instead of probing the
     *  ThreadLocal per block. */
    public static MaterialCache currentThreadCache() {
        return MATERIAL_CACHE.get();
    }

    public static final class MaterialCache {
        final int[] xs = new int[CACHE_SIZE];
        final int[] ys = new int[CACHE_SIZE];
        final int[] zs = new int[CACHE_SIZE];
        final int[] identities = new int[CACHE_SIZE];
        final int[] sizes = new int[CACHE_SIZE];
        final BlockState[] values = new BlockState[CACHE_SIZE];
        final boolean[] present = new boolean[CACHE_SIZE];
    }

    private static int slotFor(int identity, int qx, int qy, int qz) {
        return (qx * 374761393 ^ qz * 668265263 ^ qy * 1274126177 ^ identity * 1442695041) & CACHE_MASK;
    }

    /**
     * Read-only prediction of calculateWithColumnReuse cache outcome for a
     * block position, using the identical key computation. Lets the doFill
     * interpolation updates be skipped at blocks whose material result is
     * already cached (their density is never queried). Must stay in sync
     * with calculateWithColumnReuse.
     */
    public static boolean wouldReuseHit(MaterialCache cache, ImmutableList<?> rules, int blockX, int blockY, int blockZ) {
        int qx = blockX >> 3;
        int qy = blockY;
        int qz = blockZ >> 3;
        int identity = System.identityHashCode(rules);
        int slot = slotFor(identity, qx, qy, qz);
        return cache.present[slot] && cache.identities[slot] == identity && cache.sizes[slot] == rules.size()
                && cache.xs[slot] == qx && cache.ys[slot] == qy && cache.zs[slot] == qz;
    }

    public static BlockState calculateWithColumnReuse(MaterialCache cache, ImmutableList<?> rules,
                                                      DensityFunction.FunctionContext context) {
        int qx = context.blockX() >> 3;
        int qy = context.blockY();
        int qz = context.blockZ() >> 3;
        int identity = System.identityHashCode(rules);
        int size = rules.size();
        int slot = slotFor(identity, qx, qy, qz);
        if (cache.present[slot] && cache.identities[slot] == identity && cache.sizes[slot] == size
                && cache.xs[slot] == qx && cache.ys[slot] == qy && cache.zs[slot] == qz) {
            return cache.values[slot];
        }

        BlockState state;
        if (WorldgenApproximation.isUltraEnabled() && context instanceof NoiseChunk chunk) {
            int surface = chunk.preliminarySurfaceLevel(context.blockX(), context.blockZ());
            if (context.blockY() > surface + (WorldgenApproximation.isTurboEnabled()
                    ? TURBO_SKY_MARGIN : ULTRA_SKY_MARGIN)) {
                state = Blocks.AIR.defaultBlockState();
            } else if (WorldgenApproximation.isTurboEnabled()
                    && context.blockY() < surface - TURBO_DEEP_MARGIN) {
                state = calculateTurboDeep(rules, context, chunk);
            } else {
                state = calculateImmutableList(rules, context);
            }
        } else {
            state = calculateImmutableList(rules, context);
        }
        // Vein results bypass the tile cache (see isVeinState): the
        // next blocks in this tile re-evaluate instead of inheriting
        // the anchor block's ore/filler. Any colliding entry already
        // in the slot stays valid for its own key.
        if (!isVeinState(state)) {
            cache.present[slot] = true;
            cache.identities[slot] = identity;
            cache.sizes[slot] = size;
            cache.xs[slot] = qx;
            cache.ys[slot] = qy;
            cache.zs[slot] = qz;
            cache.values[slot] = state;
        }
        return state;
    }
}
