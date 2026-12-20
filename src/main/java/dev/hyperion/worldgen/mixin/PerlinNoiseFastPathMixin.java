package dev.hyperion.worldgen.mixin;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Uses the backing array for Minecraft's amplitude lists without changing octave arithmetic. */
@Mixin(PerlinNoise.class)
public abstract class PerlinNoiseFastPathMixin {

    @Redirect(
            method = "getValue(DDDDDZ)D",
            at = @At(
                    value = "INVOKE",
                    target = "Lit/unimi/dsi/fastutil/doubles/DoubleList;getDouble(I)D",
                    remap = false
            )
    )
    private double hyperion$getAmplitude(DoubleList amplitudes, int index) {
        // Keep the original method as the fallback for subclasses, other List
        // implementations, and invalid indices. elements() is read afresh so
        // backing-array replacement remains visible.
        if (amplitudes.getClass() == DoubleArrayList.class) {
            DoubleArrayList arrayList = (DoubleArrayList) amplitudes;
            if (index >= 0 && index < arrayList.size()) {
                return arrayList.elements()[index];
            }
        }
        return amplitudes.getDouble(index);
    }
}
