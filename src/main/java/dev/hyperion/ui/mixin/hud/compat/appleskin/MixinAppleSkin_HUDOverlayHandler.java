package dev.hyperion.ui.mixin.hud.compat.appleskin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphics;
import dev.hyperion.ui.FastUi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: AppleSkin оверлей — сброс батча после отрисовки.
 */
@SuppressWarnings("UnresolvedMixinReference")
@Mixin(targets = "squeek.appleskin.client.HUDOverlayHandler", remap = false)
@Pseudo
public abstract class MixinAppleSkin_HUDOverlayHandler {

    @Inject(method = "drawExhaustionOverlay", at = @At("RETURN"))
    private void forceDrawBatch(final CallbackInfo ci, @Local(argsOnly = true) final GuiGraphics drawContext) {
        if (FastUi.runtimeConfig.hud_batching) {
            drawContext.flush();
        }
    }
}
