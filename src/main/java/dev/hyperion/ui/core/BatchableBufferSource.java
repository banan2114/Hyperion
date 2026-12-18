package dev.hyperion.ui.core;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectSortedMaps;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceSet;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.entity.layers.WolfCollarLayer;
import net.minecraft.resources.ResourceLocation;
import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.compat.IrisCompat;

import java.util.Arrays;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Порт ImmediatelyFast: буфер-источник с отложенным батчингом — геометрия
 * разных слоёв копится в отдельных буферах и рисуется отсортированно в конце
 * (главная «универсальная» оптимизация immediate-mode рендера).
 */
public class BatchableBufferSource extends MultiBufferSource.BufferSource implements AutoCloseable {

    /**
     * Fallback-буфер не может быть null — Iris пытается его освободить;
     * повторное использование безопасно (в него ничего не пишется).
     */
    private final static ByteBufferBuilder FALLBACK_BUFFER = new ByteBufferBuilder(0);

    protected final Map<RenderType, ReferenceSet<BufferBuilder>> pendingBuffers =
            IrisCompat.IRIS_LOADED ? new Object2ObjectLinkedOpenHashMap<>() : new Reference2ObjectLinkedOpenHashMap<>();
    protected final Set<RenderType> activeLayers =
            IrisCompat.IRIS_LOADED ? new ObjectLinkedOpenHashSet<>() : new ReferenceLinkedOpenHashSet<>();

    protected boolean drawFallbackLayersFirst = false;

    public BatchableBufferSource() {
        this(Object2ObjectSortedMaps.emptyMap());
    }

    public BatchableBufferSource(final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers) {
        this(FALLBACK_BUFFER, layerBuffers);
    }

    public BatchableBufferSource(final ByteBufferBuilder fallbackBuffer, final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers) {
        super(fallbackBuffer, layerBuffers);
    }

    @Override
    public VertexConsumer getBuffer(final RenderType layer) {
        if (!this.drawFallbackLayersFirst) {
            if (this.lastSharedType != null && this.lastSharedType != layer && !this.fixedBuffers.containsKey(this.lastSharedType)) {
                this.drawFallbackLayersFirst = true;
            }
        }

        if (IrisCompat.IRIS_LOADED) {
            IrisCompat.skipExtension.set(!IrisCompat.isRenderingLevel.getAsBoolean());
        }

        final BufferBuilder bufferBuilder;
        final boolean hasBufferForRenderLayer = layer.canConsolidateConsecutiveGeometry() && this.pendingBuffers.containsKey(layer);
        if (!layer.canConsolidateConsecutiveGeometry()) {
            bufferBuilder = new BufferBuilder(this.getNextBufferAllocator(), layer.mode(), layer.format());
            this.lastSharedType = layer;
        } else if (hasBufferForRenderLayer) {
            bufferBuilder = this.pendingBuffers.get(layer).iterator().next();
        } else if (this.fixedBuffers.containsKey(layer)) {
            bufferBuilder = new BufferBuilder(this.fixedBuffers.get(layer), layer.mode(), layer.format());
        } else {
            bufferBuilder = new BufferBuilder(this.getNextBufferAllocator(), layer.mode(), layer.format());
            this.lastSharedType = layer;
        }

        if (IrisCompat.IRIS_LOADED) {
            IrisCompat.skipExtension.set(false);
        }

        if (hasBufferForRenderLayer) {
            if (layer.name.contains("hyperion:renderlast") && this.activeLayers.contains(layer)) {
                this.activeLayers.remove(layer);
                this.activeLayers.add(layer);
            }
        } else {
            this.pendingBuffers.computeIfAbsent(layer, k -> new ReferenceLinkedOpenHashSet<>()).add(bufferBuilder);
            this.activeLayers.add(layer);
        }

        return bufferBuilder;
    }

    @Override
    public void endLastBatch() {
        this.lastSharedType = null;
        this.drawFallbackLayersFirst = false;

        int sortedLayersLength = 0;
        final RenderType[] sortedLayers = new RenderType[this.activeLayers.size()];
        for (RenderType layer : this.activeLayers) {
            if (!this.fixedBuffers.containsKey(layer)) {
                sortedLayers[sortedLayersLength++] = layer;
            }
        }
        if (sortedLayersLength == 0) {
            return;
        }

        Arrays.sort(sortedLayers, (l1, l2) -> Integer.compare(this.getLayerOrder(l1), this.getLayerOrder(l2)));
        for (int i = 0; i < sortedLayersLength; i++) {
            this.endBatch(sortedLayers[i]);
        }
    }

    @Override
    public void endBatch() {
        if (this.activeLayers.isEmpty()) {
            this.close();
            return;
        }

        this.endLastBatch();
        for (RenderType layer : this.fixedBuffers.keySet()) {
            this.endBatch(layer);
        }
    }

    @Override
    public void endBatch(final RenderType layer) {
        if (this.drawFallbackLayersFirst) {
            this.endLastBatch();
        }

        this.drawDirect(layer);
    }

    @Override
    public void close() {
        this.lastSharedType = null;
        this.drawFallbackLayersFirst = false;

        for (Set<BufferBuilder> buffers : this.pendingBuffers.values()) {
            for (BufferBuilder bufferBuilder : buffers) {
                final MeshData builtBuffer = bufferBuilder.build();
                if (builtBuffer != null) {
                    builtBuffer.close();
                }
                BufferAllocatorPool.returnBufferAllocatorSafe(bufferBuilder.buffer);
            }
        }

        this.activeLayers.clear();
        this.pendingBuffers.clear();
    }

    public void drawDirect(final RenderType layer) {
        if (IrisCompat.IRIS_LOADED && !IrisCompat.isRenderingLevel.getAsBoolean()) {
            IrisCompat.renderWithExtendedVertexFormat.accept(false);
        }

        this.activeLayers.remove(layer);
        final Set<BufferBuilder> buffers = this.pendingBuffers.remove(layer);
        if (buffers != null) {
            for (BufferBuilder bufferBuilder : buffers) {
                final ByteBufferBuilder prevBufferAllocator = this.sharedBuffer;
                this.sharedBuffer = bufferBuilder.buffer;
                this.endBatch(layer, bufferBuilder);
                this.sharedBuffer = prevBufferAllocator;
                BufferAllocatorPool.returnBufferAllocatorSafe(bufferBuilder.buffer);
            }
        }
        if (this.lastSharedType == layer) {
            this.lastSharedType = null;
        }

        if (IrisCompat.IRIS_LOADED && !IrisCompat.isRenderingLevel.getAsBoolean()) {
            IrisCompat.renderWithExtendedVertexFormat.accept(true);
        }
    }

    public boolean hasActiveLayers() {
        return !this.activeLayers.isEmpty();
    }

    protected int getLayerOrder(final RenderType layer) {
        if (layer == null) {
            return Integer.MAX_VALUE;
        }

        int order = 0;
        if (layer instanceof RenderType.CompositeRenderType compositeRenderType) {
            final ResourceLocation textureId = compositeRenderType.state().textureState.cutoutTexture().orElse(null);
            if (textureId != null) {
                if (textureId.getPath().startsWith("textures/entity/horse/")) {
                    final String horseTexturePath = textureId.getPath().substring("textures/entity/horse/".length());
                    if (horseTexturePath.startsWith("horse_markings")) {
                        return 2;
                    } else if (horseTexturePath.startsWith("armor/")) {
                        return 3;
                    } else {
                        return 1;
                    }
                } else if (textureId.toString().startsWith("minecraft:textures/entity/wolf/")) {
                    if (textureId.equals(WolfCollarLayer.WOLF_COLLAR_LOCATION)) {
                        return 2;
                    } else {
                        return 1;
                    }
                } else if (textureId.getPath().startsWith("textures/entity/villager/")) {
                    final String villagerTexturePath = textureId.getPath().substring("textures/entity/villager/".length());
                    if (villagerTexturePath.startsWith("type/")) {
                        return 2;
                    } else if (villagerTexturePath.startsWith("profession/")) {
                        return 3;
                    } else if (villagerTexturePath.startsWith("profession_level/")) {
                        return 4;
                    } else {
                        return 1;
                    }
                } else if (textureId.equals(Sheets.ARMOR_TRIMS_SHEET)) {
                    order = 1;
                } else if (layer.name.startsWith("text")) {
                    // Ванильный текст поверх кастомных шрифтовых слоёв
                    if (textureId.getNamespace().equals("minecraft")) {
                        order = 2;
                    } else {
                        order = 1;
                    }
                }
            }
        }

        if (!layer.sortOnUpload()) {
            return order;
        } else {
            return 100_000_000 + order;
        }
    }

    private ByteBufferBuilder getNextBufferAllocator() {
        if (this.sharedBuffer != FALLBACK_BUFFER && this.lastSharedType == null && this.sharedBuffer.pointer != 0L) {
            return this.sharedBuffer;
        } else {
            return BufferAllocatorPool.borrowBufferAllocator();
        }
    }
}
