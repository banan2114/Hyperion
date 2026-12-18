package dev.hyperion.ui.mixin.core;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import dev.hyperion.ui.core.BatchableBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.util.SequencedMap;

/**
 * Порт ImmediatelyFast: universal batching — статическая фабрика immediate()
 * создаёт BatchableBufferSource вместо обычного BufferSource.
 */
@Mixin(MultiBufferSource.class)
public interface MixinVertexConsumerProvider {

    /**
     * @author RK_01 (ImmediatelyFast)
     * @reason Universal Batching
     */
    @Overwrite
    static MultiBufferSource.BufferSource immediateWithBuffers(final SequencedMap<RenderType, ByteBufferBuilder> layerBuffers,
                                                               final ByteBufferBuilder fallbackBuffer) {
        // Fallback-буфер не освобождаем — им может пользоваться код вне метода
        return new BatchableBufferSource(fallbackBuffer, layerBuffers);
    }
}
