package dev.hyperion.ui.batching;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.core.BatchableBufferSource;
import dev.hyperion.ui.mixin.accessors.GuiGraphicsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;

import java.util.SequencedMap;
import java.util.Set;

/**
 * Порт ImmediatelyFast: управление батчинг-буферами HUD.
 */
public class BatchingBuffers {

    private static MultiBufferSource.BufferSource nonBatchingEntityVertexConsumers;
    private static HudBatchingBufferSource hudBatchingVertexConsumers;
    private static boolean isHudBatching;

    public static MultiBufferSource.BufferSource getNonBatchingEntityVertexConsumers() {
        if (nonBatchingEntityVertexConsumers == null) {
            final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers = createLayerBuffers(
                    Minecraft.getInstance().renderBuffers().bufferSource().fixedBuffers.keySet());
            nonBatchingEntityVertexConsumers = new MultiBufferSource.BufferSource(new ByteBufferBuilder(786432), layerBuffers);
        }
        return nonBatchingEntityVertexConsumers;
    }

    public static MultiBufferSource.BufferSource getHudBatchingVertexConsumers() {
        if (hudBatchingVertexConsumers == null) {
            final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers = createLayerBuffers(
                    Minecraft.getInstance().renderBuffers().bufferSource().fixedBuffers.keySet());
            hudBatchingVertexConsumers = new HudBatchingBufferSource(new ByteBufferBuilder(786432), layerBuffers);
        }
        return hudBatchingVertexConsumers;
    }

    public static void runBatched(final GuiGraphics drawContext, final Runnable runnable) {
        drawContext.flush();
        final MultiBufferSource.BufferSource prev = ((GuiGraphicsAccessor) drawContext).getBufferSource();
        ((GuiGraphicsAccessor) drawContext).setBufferSource(getHudBatchingVertexConsumers());
        isHudBatching = true;
        try {
            runnable.run();
            drawContext.flush();
        } finally {
            ((GuiGraphicsAccessor) drawContext).setBufferSource(prev);
            isHudBatching = false;
        }
    }

    public static MultiBufferSource.BufferSource beginHudBatching(final GuiGraphics drawContext) {
        drawContext.flush();
        final MultiBufferSource.BufferSource prev = ((GuiGraphicsAccessor) drawContext).getBufferSource();
        ((GuiGraphicsAccessor) drawContext).setBufferSource(getHudBatchingVertexConsumers());
        isHudBatching = true;
        return prev;
    }

    public static void endHudBatching(final GuiGraphics drawContext, final MultiBufferSource.BufferSource prev) {
        drawContext.flush();
        ((GuiGraphicsAccessor) drawContext).setBufferSource(prev);
        isHudBatching = false;
    }

    public static boolean isHudBatching() {
        return isHudBatching;
    }

    public static void tryForceDrawHudBuffers() {
        if (!hudBatchingVertexConsumers.isCurrentlyDrawing() && hudBatchingVertexConsumers.hasActiveLayers()) {
            final RenderSystemState renderSystemState = RenderSystemState.current();
            try {
                RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
                hudBatchingVertexConsumers.endBatch();
            } finally {
                renderSystemState.apply();
            }
        }
    }

    private static SequencedMap<RenderType, ByteBufferBuilder> createLayerBuffers(final Set<RenderType> layers) {
        final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers = new Object2ObjectLinkedOpenHashMap<>(layers.size());
        for (RenderType layer : layers) {
            layerBuffers.put(layer, new ByteBufferBuilder(layer.bufferSize()));
        }
        return layerBuffers;
    }

    public static class WrappedRenderLayer extends RenderType {

        public WrappedRenderLayer(final RenderType renderLayer, final Runnable additionalStartAction, final Runnable additionalEndAction) {
            super(renderLayer.name, renderLayer.format(), renderLayer.mode(), renderLayer.bufferSize(),
                    renderLayer.affectsCrumbling(), renderLayer.sortOnUpload(), () -> {
                renderLayer.setupRenderState();
                additionalStartAction.run();
            }, () -> {
                renderLayer.clearRenderState();
                additionalEndAction.run();
            });
        }
    }
}
