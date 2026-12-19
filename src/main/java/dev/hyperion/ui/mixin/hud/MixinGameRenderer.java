package dev.hyperion.ui.mixin.hud;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.DeltaTracker;
import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.batching.BatchingBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Порт ImmediatelyFast: весь HUD рендерится внутри батчинга.
 */
@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {

    @WrapOperation(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V")
    )
    private void hudBatching(final Gui instance, final GuiGraphics context, final DeltaTracker tickCounter, final Operation<Void> original) {
        if (FastUi.runtimeConfig.hud_batching) {
            BatchingBuffers.runBatched(context, () -> original.call(instance, context, tickCounter));
        } else {
            original.call(instance, context, tickCounter);
        }
    }
}
