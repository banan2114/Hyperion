package dev.hyperion.ui.mixin.upload;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.hyperion.ui.FastUi;
import org.lwjgl.opengl.GL15C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.ByteBuffer;

/**
 * Порт ImmediatelyFast: glBufferSubData вместо glBufferData при повторных
 * загрузках того же размера — fast_buffer_upload.
 */
@Mixin(value = VertexBuffer.class, priority = 500)
public abstract class MixinVertexBuffer {

    @Unique
    private int hyperion$vertexBufferSize;

    @Unique
    private int hyperion$indexBufferSize;

    @Redirect(method = "uploadVertexBuffer", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V"))
    private void optimizeVertexDataUploading(final int target, final ByteBuffer data, final int usage) {
        if (!FastUi.runtimeConfig.fast_buffer_upload || usage == GL15C.GL_STATIC_DRAW || data.remaining() > this.hyperion$vertexBufferSize) {
            this.hyperion$vertexBufferSize = data.remaining();
            RenderSystem.glBufferData(target, data, usage);
        } else {
            GL15C.glBufferSubData(target, 0, data);
        }
    }

    @Redirect(
            method = {
                    "uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder$Result;)V",
                    "uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/MeshData$DrawState;Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/systems/RenderSystem$AutoStorageIndexBuffer;"
            },
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V")
    )
    private void optimizeIndexDataUploading(final int target, final ByteBuffer data, final int usage) {
        if (!FastUi.runtimeConfig.fast_buffer_upload || usage == GL15C.GL_STATIC_DRAW || data.remaining() > this.hyperion$indexBufferSize) {
            this.hyperion$indexBufferSize = data.remaining();
            RenderSystem.glBufferData(target, data, usage);
        } else {
            GL15C.glBufferSubData(target, 0, data);
        }
    }
}
