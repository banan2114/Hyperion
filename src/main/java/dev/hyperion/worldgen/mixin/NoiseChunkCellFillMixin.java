package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Approximation mode only: skip the per-cell CacheAllInCell prefill.
 *
 * <p>Vanilla's selectCellYZ evaluates the whole final-density tree at every
 * block of the cell into CacheAllInCell.values. In approximation mode the
 * 4x4 column material reuse only ever reads 1/16 of those values, so the
 * prefill is mostly wasted work. This replicates selectCellYZ exactly
 * (interpolator selection, cell origins, interpolation counters) minus the
 * cell-cache fill loop; CacheAllInCellApproxMixin then computes the density
 * scalarly at the points the material rules actually query. The computed
 * values are the same function of the same inputs, so the approximation
 * output is unchanged up to floating-point lerp association. Inactive
 * whenever the approximation is disabled.</p>
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkCellFillMixin {

    @Shadow
    @Final
    List<NoiseChunk.NoiseInterpolator> interpolators;

    @Shadow
    @Final
    int cellNoiseMinY;

    @Shadow
    @Final
    private int firstCellZ;

    @Shadow
    @Final
    int cellWidth;

    @Shadow
    @Final
    int cellHeight;

    @Shadow
    int cellStartBlockY;

    @Shadow
    private int cellStartBlockZ;

    @Shadow
    boolean fillingCell;

    @Shadow
    long arrayInterpolationCounter;

    @Inject(method = "selectCellYZ", at = @At("HEAD"), cancellable = true)
    private void hyperion$selectCellYZWithoutPrefill(int cellY, int cellZ, CallbackInfo ci) {
        if (!WorldgenApproximation.isEnabled()) {
            return;
        }
        this.interpolators.forEach(interpolator -> interpolator.selectCellYZ(cellY, cellZ));
        this.fillingCell = true;
        this.cellStartBlockY = (cellY + this.cellNoiseMinY) * this.cellHeight;
        this.cellStartBlockZ = (this.firstCellZ + cellZ) * this.cellWidth;
        this.arrayInterpolationCounter++;
        // cellCaches prefill intentionally skipped in approximation mode;
        // CacheAllInCell computes scalarly on demand instead.
        this.arrayInterpolationCounter++;
        this.fillingCell = false;
        ci.cancel();
    }
}
