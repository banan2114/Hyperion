package dev.hyperion.ui.mixin.hud.compat.xaerominimap;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphics;
import dev.hyperion.ui.FastUi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: Xaero's миникарта — сброс батча перед отрисовкой.
 */
@SuppressWarnings("UnresolvedMixinReference")
@Mixin(targets = "xaero.common.events.ClientEvents", remap = false)
@Pseudo
public abstract class MixinXaerosMinimap_ClientEvents {

    @Inject(method = "handleRenderGameOverlayEventPre", at = @At("HEAD"))
    private void forceDrawBatch(final CallbackInfo ci, @Local(argsOnly = true) final GuiGraphics drawContext) {
        if (FastUi.runtimeConfig.hud_batching) {
            drawContext.flush();
        }
    }
}
