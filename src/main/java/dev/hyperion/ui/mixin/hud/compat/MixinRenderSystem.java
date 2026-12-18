package dev.hyperion.ui.mixin.hud.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.hyperion.ui.batching.BatchingBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: модификация model-view/projection матриц во время
 * батчинга требует сброса текущего батча (RenderSystem не обфусцируется).
 */
@Mixin(value = RenderSystem.class, remap = false)
public abstract class MixinRenderSystem {

    @Inject(method = {"applyModelViewMatrix", "backupProjectionMatrix", "restoreProjectionMatrix"}, at = @At("HEAD"))
    private static void checkForModificationWhileBatching(final CallbackInfo ci) {
        if (BatchingBuffers.isHudBatching()) {
            BatchingBuffers.tryForceDrawHudBuffers();
        }
    }
}
