package dev.hyperion.ui.mixin.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.hyperion.ui.batching.BatchingBuffers;

/**
 * Порт ImmediatelyFast (LGPL-3.0, RK_01/RaphiMC): universal batching —
 * GameRenderer получает отложенные буферы вместо немедленных.
 */
@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {

    @Redirect(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBuffers;bufferSource()Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;")
    )
    private MultiBufferSource.BufferSource returnNonBatchingVertexConsumer(final RenderBuffers instance) {
        return BatchingBuffers.getNonBatchingEntityVertexConsumers();
    }

    @Inject(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;flush()V", shift = At.Shift.AFTER)
    )
    private void drawDataFromModsWhichRenderIntoTheWrongBuffer(final DeltaTracker tickCounter,
                                                               final boolean tick, final CallbackInfo ci) {
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        Minecraft.getInstance().renderBuffers().outlineBufferSource().endOutlineBatch();
    }
}
