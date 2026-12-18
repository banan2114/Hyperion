package dev.hyperion.ui.mixin.core.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast (issue #265): see-through фон текстовых дисплеев
 * должен рисоваться до текста — принудительный flush батча.
 */
@Mixin(DisplayRenderer.TextDisplayRenderer.class)
public abstract class MixinTextDisplayEntityRenderer {

    @Inject(
            method = "renderInner(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/world/entity/Display$TextDisplay$TextRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Display$TextDisplay$CachedInfo;lines()Ljava/util/List;", ordinal = 1)
    )
    private void drawBackgroundImmediately(final Display.TextDisplay textDisplay, final Display.TextDisplay.TextRenderState data,
                                           final PoseStack matrixStack, final MultiBufferSource vertexConsumers, final int light,
                                           final float partialTick, final CallbackInfo ci) {
        if ((data.flags() & Display.TextDisplay.FLAG_SEE_THROUGH) != 0 && vertexConsumers instanceof MultiBufferSource.BufferSource immediate) {
            immediate.endBatch();
        }
    }
}
