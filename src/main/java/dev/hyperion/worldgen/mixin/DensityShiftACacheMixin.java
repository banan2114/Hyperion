package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ShiftA evaluates its offset noise at (blockX * 0.25, 0, blockZ * 0.25):
 * the result depends only on the column, but vanilla recomputes the Perlin
 * noise for every block. Memoize per (instance, x, z); misses compute the
 * vanilla value and store it on return, so results are identical.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$ShiftA")
public abstract class DensityShiftACacheMixin {

    @Inject(method = "compute", at = @At("HEAD"), cancellable = true)
    private void hyperion$cachedShiftA(DensityFunction.FunctionContext context,
                                       CallbackInfoReturnable<Double> cir) {
        double cached = WorldgenExactCaches.getShift(this, 0, context.blockX(), context.blockZ());
        if (!Double.isNaN(cached)) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "compute", at = @At("RETURN"))
    private void hyperion$storeShiftA(DensityFunction.FunctionContext context,
                                      CallbackInfoReturnable<Double> cir) {
        WorldgenExactCaches.putShift(this, 0, context.blockX(), context.blockZ(), cir.getReturnValue());
    }
}
