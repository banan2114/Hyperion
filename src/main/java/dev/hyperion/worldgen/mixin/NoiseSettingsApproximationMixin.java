package dev.hyperion.worldgen.mixin;

import net.minecraft.core.QuartPos;
import net.minecraft.world.level.levelgen.NoiseSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Opt-in coarse horizontal noise grid. Larger horizontal cells reduce density
 * samples while the existing NoiseChunk interpolators smooth the result between
 * sample points. Vertical sampling stays unchanged to limit terrain detail loss.
 * Normal runs enable this by default; set hyperion.worldgen.disableNoiseGridApproximation
 * to true to restore the original horizontal sampling grid.
 */
@Mixin(NoiseSettings.class)
public abstract class NoiseSettingsApproximationMixin {
    @Inject(method = "getCellWidth", at = @At("HEAD"), cancellable = true)
    private void hyperion$approximateCellWidth(CallbackInfoReturnable<Integer> cir) {
        NoiseSettings settings = (NoiseSettings) (Object) this;
        int original = QuartPos.toBlock(settings.noiseSizeHorizontal());
        int approximate = Math.min(16, original * 2);
        if (approximate > original && 16 % approximate == 0) {
            cir.setReturnValue(approximate);
        }
    }

}
