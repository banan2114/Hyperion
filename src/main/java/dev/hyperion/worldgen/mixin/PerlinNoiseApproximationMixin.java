package dev.hyperion.worldgen.mixin;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Opt-in approximation which omits the highest-frequency non-null octave.
 * The remaining octaves retain Minecraft's arithmetic and traversal order.
 */
@Mixin(PerlinNoise.class)
public abstract class PerlinNoiseApproximationMixin {
    @Shadow
    @Final
    private ImprovedNoise[] noiseLevels;

    @Shadow
    @Final
    private DoubleList amplitudes;

    @Shadow
    @Final
    private double lowestFreqInputFactor;

    @Shadow
    @Final
    private double lowestFreqValueFactor;

    @Inject(method = "getValue(DDDDDZ)D", at = @At("HEAD"), cancellable = true)
    private void hyperion$approximateGetValue(double x, double y, double z, double yScale, double yMax,
                                               boolean useOrigin, CallbackInfoReturnable<Double> cir) {
        int lastNonNull = this.noiseLevels.length - 1;
        while (lastNonNull > 0 && this.noiseLevels[lastNonNull] == null) {
            lastNonNull--;
        }
        boolean skipLast = lastNonNull > 0;

        double result = 0.0;
        double inputFactor = this.lowestFreqInputFactor;
        double valueFactor = this.lowestFreqValueFactor;
        for (int i = 0; i < this.noiseLevels.length; i++) {
            ImprovedNoise improvedNoise = this.noiseLevels[i];
            if (improvedNoise != null && !(skipLast && i == lastNonNull)) {
                double sample = improvedNoise.noise(
                        PerlinNoise.wrap(x * inputFactor),
                        useOrigin ? -improvedNoise.yo : PerlinNoise.wrap(y * inputFactor),
                        PerlinNoise.wrap(z * inputFactor),
                        yScale * inputFactor,
                        yMax * inputFactor
                );
                result += this.amplitudes.getDouble(i) * sample * valueFactor;
            }
            inputFactor *= 2.0;
            valueFactor /= 2.0;
        }
        cir.setReturnValue(result);
    }
}
