package dev.hyperion.ui.mixin.core.compat;

import net.minecraft.client.renderer.RenderBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Порт ImmediatelyFast: shadow-шейдер Iris получает HUD-буферы (безопасно
 * отключается, если Iris обновился — Pseudo-mixin).
 */
@Mixin(targets = "net.irisshaders.iris.mixin.MixinShadowRenderer", remap = false, priority = 1000)
public class MixinIris_ShadowRenderer {

    @Redirect(
            method = "iris$beginRender",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBuffers;outlineBufferSource()Lnet/minecraft/client/renderer/OutlineBufferSource;")
    )
    private Object useCustomBufferBuilderStorage(final Object instance) {
        return dev.hyperion.ui.batching.BatchingBuffers.getHudBatchingVertexConsumers();
    }
}
