package dev.hyperion.ui.mixin.core.compat.rei;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Порт ImmediatelyFast: REI рисует entry в буфере GUI, а не в общем.
 */
@SuppressWarnings("UnresolvedMixinReference")
@Mixin(targets = "me.shedaniel.rei.impl.client.gui.widget.BatchedEntryRendererManager", remap = false)
@Pseudo
public abstract class MixinRei_BatchedEntryRendererManager {

    @Redirect(
            method = "renderBatched",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBuffers;bufferSource()Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;")
    )
    private MultiBufferSource.BufferSource useCorrectVertexConsumerProvider(final RenderBuffers instance,
                                                                            @Local(argsOnly = true) final GuiGraphics context) {
        return context.bufferSource();
    }
}
