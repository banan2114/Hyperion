package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ParameterList.findValue runs an RTree nearest search. The surface system
 * asks for the biome at every block, so the identical TargetPoint of a
 * quart is searched dozens of times. Memoize per (list instance, all six
 * TargetPoint values). On a miss the answer comes from the vanilla
 * findValueIndex (which is all findValue delegates to) and is stored, so
 * hits return the identical nearest-biome result.
 */
@Mixin(Climate.ParameterList.class)
public abstract class ClimateFindValueCacheMixin {

    @Shadow
    public abstract Object findValueIndex(Climate.TargetPoint point);

    @Inject(method = "findValue", at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("rawtypes")
    private void hyperion$findValue(Climate.TargetPoint point, CallbackInfoReturnable cir) {
        long temperature = point.temperature();
        long humidity = point.humidity();
        long continentalness = point.continentalness();
        long erosion = point.erosion();
        long depth = point.depth();
        long weirdness = point.weirdness();
        Object value = WorldgenExactCaches.getBiome(
                this, temperature, humidity, continentalness, erosion, depth, weirdness);
        if (value == null) {
            value = this.findValueIndex(point);
            WorldgenExactCaches.putBiome(
                    this, temperature, humidity, continentalness, erosion, depth, weirdness, value);
        }
        cir.setReturnValue(value);
    }
}
