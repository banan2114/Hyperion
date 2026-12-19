package dev.hyperion.ui.mixin.hud;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.client.DeltaTracker;
import dev.hyperion.ui.FastUi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: после каждого слоя HUD — сброс батча.
 */
@Mixin(LayeredDraw.class)
public abstract class MixinLayeredDrawer {

    @Inject(
            method = "renderInner",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/LayeredDraw$Layer;render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V", shift = At.Shift.AFTER)
    )
    private void renderBatch(final GuiGraphics context, final DeltaTracker tickCounter, final CallbackInfo ci) {
        if (FastUi.runtimeConfig.hud_batching) {
            context.flush();
        }
    }
}
