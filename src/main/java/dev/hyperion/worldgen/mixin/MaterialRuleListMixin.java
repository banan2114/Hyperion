package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenApproximation;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Avoids iterator allocation for the immutable lists built by NoiseChunk. */
@Mixin(MaterialRuleList.class)
public abstract class MaterialRuleListMixin {

    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    // Approximation-mode reuse: material rules are the dominant per-block cost
    // in doFill (profile: ~0.94s of ~1.3s interpolated-state time on the
    // seeded harness). When the approximation is enabled, share one result
    // across each 2x2 column at the same Y. Y stays exact, so surface
    // banding (grass/dirt/stone by depth) is preserved; material boundaries
    // can shift by at most one block horizontally. The cache is direct-mapped
    // and thread-local (generation threads each own one), keyed by quantized
    // position plus rule-list identity and size; collisions only miss.
    private static final int CACHE_SIZE = 16384;
    private static final int CACHE_MASK = CACHE_SIZE - 1;
    private static final ThreadLocal<MaterialCache> MATERIAL_CACHE = ThreadLocal.withInitial(MaterialCache::new);

    private static final class MaterialCache {
        final int[] xs = new int[CACHE_SIZE];
        final int[] ys = new int[CACHE_SIZE];
        final int[] zs = new int[CACHE_SIZE];
        final int[] identities = new int[CACHE_SIZE];
        final int[] sizes = new int[CACHE_SIZE];
        final BlockState[] values = new BlockState[CACHE_SIZE];
        final boolean[] present = new boolean[CACHE_SIZE];
    }

    /**
     * NoiseChunk.forChunk supplies an ImmutableList. Other List implementations
     * keep the original iterator path because indexed access is not universally
     * semantics-preserving for arbitrary List implementations.
     */
    @Inject(method = "calculate", at = @At("HEAD"), cancellable = true)
    private void hyperion$calculateImmutableList(DensityFunction.FunctionContext context,
                                                  CallbackInfoReturnable<BlockState> cir) {
        if (!(this.materialRuleList instanceof ImmutableList<?> rules)) {
            return;
        }

        if (!WorldgenApproximation.isEnabled()) {
            cir.setReturnValue(WorldgenMaterialRuleCalculator.calculateImmutableList(rules, context));
            return;
        }

        int qx = context.blockX() >> 1;
        int qy = context.blockY();
        int qz = context.blockZ() >> 1;
        int identity = System.identityHashCode(this.materialRuleList);
        int size = rules.size();
        MaterialCache cache = MATERIAL_CACHE.get();
        int slot = (qx * 374761393 ^ qz * 668265263 ^ qy * 1274126177 ^ identity * 1442695041) & CACHE_MASK;
        if (cache.present[slot] && cache.identities[slot] == identity && cache.sizes[slot] == size
                && cache.xs[slot] == qx && cache.ys[slot] == qy && cache.zs[slot] == qz) {
            cir.setReturnValue(cache.values[slot]);
            return;
        }

        BlockState state = WorldgenMaterialRuleCalculator.calculateImmutableList(rules, context);
        cache.present[slot] = true;
        cache.identities[slot] = identity;
        cache.sizes[slot] = size;
        cache.xs[slot] = qx;
        cache.ys[slot] = qy;
        cache.zs[slot] = qz;
        cache.values[slot] = state;
        cir.setReturnValue(state);
    }
}
