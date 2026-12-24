package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenApproximation;
import dev.hyperion.worldgen.MaterialCacheAccess;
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

    /**
     * NoiseChunk.forChunk supplies an ImmutableList. Other List implementations
     * keep the original iterator path because indexed access is not universally
     * semantics-preserving for arbitrary List implementations. In
     * approximation mode the result is shared across each 8x8 column at the
     * same Y (see WorldgenMaterialRuleCalculator.calculateWithColumnReuse).
     */
    @Inject(method = "calculate", at = @At("HEAD"), cancellable = true)
    private void hyperion$calculateImmutableList(DensityFunction.FunctionContext context,
                                                  CallbackInfoReturnable<BlockState> cir) {
        if (!(this.materialRuleList instanceof ImmutableList<?> rules)) {
            return;
        }

        if (WorldgenApproximation.isEnabled()) {
            // Vanilla feeds the NoiseChunk itself as the context; pinning
            // is available exactly then. Exotic contexts keep the plain
            // thread-local path (identical cache, fetched per call).
            WorldgenMaterialRuleCalculator.MaterialCache cache =
                    context instanceof MaterialCacheAccess access
                            ? access.hyperion$materialCache()
                            : WorldgenMaterialRuleCalculator.currentThreadCache();
            cir.setReturnValue(WorldgenMaterialRuleCalculator.calculateWithColumnReuse(cache, rules, context));
        } else {
            cir.setReturnValue(WorldgenMaterialRuleCalculator.calculateImmutableList(rules, context));
        }
    }
}
