package dev.hyperion.ui.batching;

import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceObjectImmutablePair;
import it.unimi.dsi.fastutil.objects.ReferenceObjectPair;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceSet;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import dev.hyperion.ui.core.BatchableBufferSource;

import java.util.SequencedMap;
import java.util.Set;

/**
 * Порт ImmediatelyFast: буфер-источник HUD-батчинга — группирует слои по
 * состоянию освещения (предметы) и перенаправляет overlay-слои.
 */
public class HudBatchingBufferSource extends BatchableBufferSource {

    private final Object2ObjectMap<ReferenceObjectPair<RenderType, LightingState>, RenderType> lightingRenderLayers = new Object2ObjectOpenHashMap<>();
    private final Reference2ObjectMap<RenderType, ReferenceSet<RenderType>> renderLayerMap = new Reference2ObjectOpenHashMap<>();
    private boolean renderingItem = false;
    private boolean renderingItemDecorations = false;
    private boolean currentlyDrawing = false;

    public HudBatchingBufferSource(final ByteBufferBuilder fallbackBuffer, final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers) {
        super(fallbackBuffer, layerBuffers);
    }

    public void setRenderingItem(final boolean renderingItem) {
        this.renderingItem = renderingItem;
    }

    public void setRenderingItemDecorations(final boolean renderingItemDecorations) {
        this.renderingItemDecorations = renderingItemDecorations;
    }

    public boolean isCurrentlyDrawing() {
        return this.currentlyDrawing;
    }

    @Override
    public VertexConsumer getBuffer(final RenderType layer) {
        if (layer.name.contains("glint")) {
            return super.getBuffer(layer);
        } else if (this.renderingItem) {
            final LightingState lightingState = LightingState.current();
            final RenderType newLayer = this.lightingRenderLayers.computeIfAbsent(
                    new ReferenceObjectImmutablePair<>(layer, lightingState),
                    key -> new BatchingBuffers.WrappedRenderLayer(layer, lightingState::saveAndApply, lightingState::revert));
            this.renderLayerMap.computeIfAbsent(layer, key -> new ReferenceOpenHashSet<>()).add(newLayer);
            return super.getBuffer(newLayer);
        } else if (this.renderingItemDecorations) {
            if (layer == RenderType.guiOverlay()) {
                return super.getBuffer(RenderType.gui());
            }
        }
        return super.getBuffer(layer);
    }

    @Override
    public void drawDirect(final RenderType layer) {
        this.currentlyDrawing = true;
        try {
            final Set<RenderType> renderLayers = this.renderLayerMap.remove(layer);
            if (renderLayers != null) {
                for (RenderType renderLayer : renderLayers) {
                    super.drawDirect(renderLayer);
                }
            } else {
                super.drawDirect(layer);
            }
        } finally {
            this.currentlyDrawing = false;
        }
    }

    @Override
    public void endBatch() {
        super.endBatch();
        this.lightingRenderLayers.clear();
        this.renderLayerMap.clear();
    }

    @Override
    public void close() {
        super.close();
        this.lightingRenderLayers.clear();
        this.renderLayerMap.clear();
    }
}
