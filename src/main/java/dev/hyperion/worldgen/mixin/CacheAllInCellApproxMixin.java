package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Approximation-mode companion to NoiseChunkCellFillMixin: with the cell
 * prefill skipped, evaluate the wrapped density function directly instead
 * of reading prefetched values. Vanilla already falls back to exactly
 * this for out-of-cell positions and non-NoiseChunk contexts; here it
 * applies to in-cell queries during the doFill loop, where the
 * interpolators are already positioned at the queried block. Inactive
 * whenever the approximation is disabled.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$CacheAllInCell")
public abstract class CacheAllInCellApproxMixin {

    @Shadow
    @Final
    DensityFunction noiseFiller;

    @Inject(method = "compute", at = @At("HEAD"), cancellable = true)
    private void hyperion$approxScalarCompute(DensityFunction.FunctionContext context,
                                              CallbackInfoReturnable<Double> cir) {
        if (context instanceof NoiseChunk && WorldgenApproximation.isEnabled()) {
            cir.setReturnValue(this.noiseFiller.compute(context));
        }
    }
}
