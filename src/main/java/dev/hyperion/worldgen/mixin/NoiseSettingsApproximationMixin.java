package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.levelgen.NoiseSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Coarse noise grid. Larger cells reduce density-function samples while the
 * existing NoiseChunk interpolators smooth the result between sample points.
 * Horizontal cells grow up to 4x (capped at 16 blocks); vertical cells grow
 * 2x (also capped at 16), or 4x in the experimental ultra tier (still capped
 * at 16, which halves the number of vertical cell slices again). Only
 * divisors of 16 are substituted, so chunk and
 * section alignment stays intact. Normal runs enable this by default; set
 * hyperion.worldgen.disableNoiseGridApproximation to true to restore the
 * original sampling grid. Terrain, caves and aquifers deviate from vanilla
 * (near-vanilla by design, not vanilla-exact).
 */
@Mixin(NoiseSettings.class)
public abstract class NoiseSettingsApproximationMixin {
    @Inject(method = "getCellWidth", at = @At("HEAD"), cancellable = true)
    private void hyperion$approximateCellWidth(CallbackInfoReturnable<Integer> cir) {
        if (!WorldgenApproximation.isEnabled()) {
            return;
        }
        NoiseSettings settings = (NoiseSettings) (Object) this;
        int original = QuartPos.toBlock(settings.noiseSizeHorizontal());
        int approximate = Math.min(16, original * 4);
        if (approximate > original && 16 % approximate == 0) {
            cir.setReturnValue(approximate);
        }
    }

    @Inject(method = "getCellHeight", at = @At("HEAD"), cancellable = true)
    private void hyperion$approximateCellHeight(CallbackInfoReturnable<Integer> cir) {
        if (!WorldgenApproximation.isEnabled()) {
            return;
        }
        NoiseSettings settings = (NoiseSettings) (Object) this;
        // Never call getCellHeight() here: that is the injected method itself.
        int original = QuartPos.toBlock(settings.noiseSizeVertical());
        int multiplier = WorldgenApproximation.isUltraEnabled() ? 4 : 2;
        int approximate = Math.min(16, original * multiplier);
        if (original > 0 && approximate > original && 16 % approximate == 0) {
            cir.setReturnValue(approximate);
        }
    }

}
