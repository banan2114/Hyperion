package dev.hyperion.ui.mixin.hud.compat;

import com.mojang.blaze3d.vertex.BufferUploader;
import dev.hyperion.ui.batching.BatchingBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: прямая отрисовка модами во время батчинга ломает
 * порядок — принудительно сбрасываем батч HUD.
 */
@Mixin(BufferUploader.class)
public abstract class MixinBufferRenderer {

    @Inject(method = {"draw", "_drawWithShader"}, at = @At("HEAD"))
    private static void checkForDrawCallWhileBatching(final CallbackInfo ci) {
        if (BatchingBuffers.isHudBatching()) {
            BatchingBuffers.tryForceDrawHudBuffers();
        }
    }
}
