package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ParameterList.findValue runs an RTree nearest search. The surface system
 * asks for the biome at every block, so the identical TargetPoint of a
 * quart is searched dozens of times. Memoize per (list instance, all six
 * TargetPoint values); misses run the vanilla search and store its exact
 * result.
 */
@Mixin(Climate.ParameterList.class)
public abstract class ClimateFindValueCacheMixin {

    @Inject(method = "findValue", at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("rawtypes")
    private void hyperion$cachedFindValue(Climate.TargetPoint point, CallbackInfoReturnable cir) {
        Object cached = WorldgenExactCaches.getBiome(
                this,
                point.temperature(), point.humidity(), point.continentalness(),
                point.erosion(), point.depth(), point.weirdness());
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "findValue", at = @At("RETURN"))
    @SuppressWarnings("rawtypes")
    private void hyperion$storeFindValue(Climate.TargetPoint point, CallbackInfoReturnable cir) {
        WorldgenExactCaches.putBiome(
                this,
                point.temperature(), point.humidity(), point.continentalness(),
                point.erosion(), point.depth(), point.weirdness(),
                cir.getReturnValue());
    }
}
