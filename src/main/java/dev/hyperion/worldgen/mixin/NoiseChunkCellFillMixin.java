package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Approximation mode only: skip the per-cell CacheAllInCell prefill in
 * NoiseChunk.selectCellYZ.
 *
 * <p>Vanilla evaluates the whole wrapped density tree at every block of
 * the cell into CacheAllInCell.values. In approximation mode the 4x4
 * column material reuse only ever reads 1/16 of those values, so the
 * prefill is mostly wasted work (~12% of generation CPU in the
 * production-mode profile). Redirecting the fillArray call to a no-op in
 * approximation mode keeps the rest of selectCellYZ (interpolator
 * selection, cell origins, interpolation counters) exactly vanilla;
 * CacheAllInCellApproxMixin then computes the density scalarly at the
 * points the material rules actually query. The computed values are the
 * same function of the same inputs, so the approximation output is
 * unchanged up to floating-point lerp association. Inactive whenever the
 * approximation is disabled.</p>
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkCellFillMixin {

    @Redirect(
            method = "selectCellYZ",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/DensityFunction;fillArray([DLnet/minecraft/world/level/levelgen/DensityFunction$ContextProvider;)V"
            )
    )
    private void hyperion$skipCellPrefill(DensityFunction filler, double[] values,
                                          DensityFunction.ContextProvider contextProvider) {
        if (!WorldgenApproximation.isEnabled()) {
            filler.fillArray(values, contextProvider);
        }
    }
}
