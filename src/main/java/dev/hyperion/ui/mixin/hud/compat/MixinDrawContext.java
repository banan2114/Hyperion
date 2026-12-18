package dev.hyperion.ui.mixin.hud.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemStack;
import dev.hyperion.ui.batching.HudBatchingBufferSource;
import dev.hyperion.ui.core.BatchableBufferSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: GuiGraphics — отложенная отрисовка украшений
 * предметов, корректный depth-test и flush при смене порядка.
 */
@Mixin(GuiGraphics.class)
public abstract class MixinDrawContext {

    @Shadow
    public abstract void flush();

    @Shadow
    @Final
    private MultiBufferSource.BufferSource bufferSource;

    @Shadow
    @Final
    private PoseStack pose;

    @Shadow
    private void flushIfManaged() {
        throw new AssertionError();
    }

    @WrapMethod(method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V")
    private void renderItemDecorations(final Font textRenderer, final ItemStack stack, final int x, final int y, final String countOverride,
                                       final Operation<Void> original) {
        if (this.bufferSource instanceof HudBatchingBufferSource hudBatchingBufferSource) {
            hudBatchingBufferSource.setRenderingItemDecorations(true);
        }
        try {
            original.call(textRenderer, stack, x, y, countOverride);
        } finally {
            if (this.bufferSource instanceof HudBatchingBufferSource hudBatchingBufferSource) {
                hudBatchingBufferSource.setRenderingItemDecorations(false);
            }
        }
    }

    @WrapMethod(method = "flush()V")
    private void restoreDepthTestState(final Operation<Void> original) {
        final boolean currentDepthTestState = GlStateManager.DEPTH.mode.enabled;
        original.call();
        if (this.bufferSource instanceof BatchableBufferSource && GlStateManager.DEPTH.mode.enabled != currentDepthTestState) {
            if (currentDepthTestState) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
        }
    }

    @Inject(
            method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemCooldowns;getCooldownPercent(Lnet/minecraft/world/item/Item;F)F")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(Lnet/minecraft/client/renderer/RenderType;IIIII)V")
    )
    private void forceDraw(final CallbackInfo ci) {
        if (this.bufferSource instanceof BatchableBufferSource) {
            this.flush();
        }
    }

    @Redirect(method = "applyScissor", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;flushIfManaged()V"))
    private void drawIfBatching(final GuiGraphics instance) {
        if (this.bufferSource instanceof BatchableBufferSource) {
            this.flush();
        } else {
            this.flushIfManaged();
        }
    }

    @Inject(
            method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER)
    )
    private void translateZForAllItemOverlays(final CallbackInfo ci) {
        if (this.bufferSource instanceof BatchableBufferSource) {
            this.pose.translate(0F, 0F, 200F);
        }
    }

    @WrapWithCondition(
            method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V")
    )
    private boolean translateZEarlier(final PoseStack instance, final float x, final float y, final float z) {
        return !(this.bufferSource instanceof BatchableBufferSource);
    }
}
