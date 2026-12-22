package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sampler.sample evaluates six density functions at a quart position. It
 * is a pure function of (sampler instance, quartX, quartY, quartZ), but
 * the surface biome lookup repeats it for every block of the quart.
 * Memoize per (instance, coordinates); misses compute the vanilla sample
 * and store it on return, so results are identical.
 */
@Mixin(Climate.Sampler.class)
public abstract class ClimateSamplerCacheMixin {

    @Inject(method = "sample", at = @At("HEAD"), cancellable = true)
    private void hyperion$cachedSample(int quartX, int quartY, int quartZ,
                                       CallbackInfoReturnable<Climate.TargetPoint> cir) {
        Object cached = WorldgenExactCaches.getSample(this, quartX, quartY, quartZ);
        if (cached != null) {
            cir.setReturnValue((Climate.TargetPoint) cached);
        }
    }

    @Inject(method = "sample", at = @At("RETURN"))
    private void hyperion$storeSample(int quartX, int quartY, int quartZ,
                                      CallbackInfoReturnable<Climate.TargetPoint> cir) {
        WorldgenExactCaches.putSample(this, quartX, quartY, quartZ, cir.getReturnValue());
    }
}
