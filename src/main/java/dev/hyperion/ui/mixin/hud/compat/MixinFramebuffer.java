package dev.hyperion.ui.mixin.hud.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.hyperion.ui.batching.BatchingBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: вывод фреймбуфера на экран во время батчинга
 * требует сброса текущего батча.
 */
@Mixin(RenderTarget.class)
public abstract class MixinFramebuffer {

    @Inject(method = "blitToScreen(II)V", at = @At("HEAD"))
    private void checkForDrawCallWhileBatching(final CallbackInfo ci) {
        if (BatchingBuffers.isHudBatching()) {
            BatchingBuffers.tryForceDrawHudBuffers();
        }
    }
}
