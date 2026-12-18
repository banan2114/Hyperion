package dev.hyperion.ui.mixin.hud.consumer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.hyperion.ui.batching.BlendFuncDepthFuncState;
import dev.hyperion.ui.batching.BatchingRenderLayers;
import dev.hyperion.ui.batching.HudBatchingBufferSource;

/**
 * Порт ImmediatelyFast: заполнение текстур GUI идёт через батч-слои
 * с предварительным смешиванием цвета шейдера.
 */
@Mixin(value = GuiGraphics.class, priority = 1500)
public abstract class MixinDrawContext {

    @Shadow
    @Final
    private PoseStack pose;

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private MultiBufferSource.BufferSource bufferSource;

    @ModifyVariable(method = "fill(Lnet/minecraft/client/renderer/RenderType;IIIIII)V", at = @At("HEAD"), index = 6, argsOnly = true)
    private int mixColor(final int color) {
        if (this.bufferSource instanceof HudBatchingBufferSource) {
            return this.immediatelyFast$mixWithShaderColor(color);
        }
        return color;
    }

    @ModifyVariable(method = "fillGradient(Lnet/minecraft/client/renderer/RenderType;IIIIIII)V", at = @At("HEAD"), index = 5, argsOnly = true)
    private int mixStartColor(final int color) {
        if (this.bufferSource instanceof HudBatchingBufferSource) {
            return this.immediatelyFast$mixWithShaderColor(color);
        }
        return color;
    }

    @ModifyVariable(method = "fillGradient(Lnet/minecraft/client/renderer/RenderType;IIIIIII)V", at = @At("HEAD"), index = 6, argsOnly = true)
    private int mixEndColor(final int color) {
        if (this.bufferSource instanceof HudBatchingBufferSource) {
            return this.immediatelyFast$mixWithShaderColor(color);
        }
        return color;
    }

    @Inject(method = "innerBlit(Lnet/minecraft/resources/ResourceLocation;IIIIIFFFF)V", at = @At("HEAD"), cancellable = true)
    private void drawTexturedQuadIntoBuffer(final ResourceLocation texture, final int x1, final int x2, final int y1, final int y2,
                                             final int z, final float u1, final float u2, final float v1, final float v2,
                                             final CallbackInfo ci) {
        if (this.bufferSource instanceof HudBatchingBufferSource) {
            ci.cancel();
            final Matrix4f matrix = this.pose.last().pose();
            final float[] shaderColor = RenderSystem.getShaderColor();
            final int r = Mth.clamp((int) (shaderColor[0] * 255), 0, 255);
            final int g = Mth.clamp((int) (shaderColor[1] * 255), 0, 255);
            final int b = Mth.clamp((int) (shaderColor[2] * 255), 0, 255);
            final int a = Mth.clamp((int) (shaderColor[3] * 255), 0, 255);
            final int glTextureId = this.minecraft.getTextureManager().getTexture(texture).getId();
            final VertexConsumer buffer = this.bufferSource.getBuffer(
                    BatchingRenderLayers.COLORED_TEXTURE.apply(glTextureId, BlendFuncDepthFuncState.current()));
            buffer.addVertex(matrix, x1, y2, z).setUv(u1, v2).setColor(r, g, b, a);
            buffer.addVertex(matrix, x2, y2, z).setUv(u2, v2).setColor(r, g, b, a);
            buffer.addVertex(matrix, x2, y1, z).setUv(u2, v1).setColor(r, g, b, a);
            buffer.addVertex(matrix, x1, y1, z).setUv(u1, v1).setColor(r, g, b, a);
        }
    }

    @Unique
    private int immediatelyFast$mixWithShaderColor(final int color) {
        final float[] shaderColor = RenderSystem.getShaderColor();
        final int sc = FastColor.ARGB32.color(
                Mth.clamp((int) (shaderColor[3] * 255), 0, 255),
                Mth.clamp((int) (shaderColor[0] * 255), 0, 255),
                Mth.clamp((int) (shaderColor[1] * 255), 0, 255),
                Mth.clamp((int) (shaderColor[2] * 255), 0, 255));
        return FastColor.ARGB32.multiply(color, sc);
    }
}
