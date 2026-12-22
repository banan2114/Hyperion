package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ShiftA evaluates its offset noise at (blockX * 0.25, 0, blockZ * 0.25):
 * the result depends only on the column, but vanilla recomputes the Perlin
 * noise for every block. Memoize per (instance, x, z). On a miss the value
 * is computed with the exact vanilla formula
 * (ShiftNoise.compute(blockX, 0, blockZ)) and stored, so results are
 * identical bit for bit.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$ShiftA")
public abstract class DensityShiftACacheMixin {

    @Shadow
    public abstract DensityFunction.NoiseHolder offsetNoise();

    @Inject(method = "compute", at = @At("HEAD"), cancellable = true)
    private void hyperion$shiftA(DensityFunction.FunctionContext context,
                                 CallbackInfoReturnable<Double> cir) {
        int x = context.blockX();
        int z = context.blockZ();
        double value = WorldgenExactCaches.getShift(this, 0, x, z);
        if (Double.isNaN(value)) {
            value = this.offsetNoise().getValue(x * 0.25, 0.0, z * 0.25) * 4.0;
            WorldgenExactCaches.putShift(this, 0, x, z, value);
        }
        cir.setReturnValue(value);
    }
}
