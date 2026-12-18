package dev.hyperion.ui.mixin.core;

import com.mojang.blaze3d.platform.Window;
import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.core.BufferAllocatorPool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: инициализация FastUi при создании окна + откат
 * пула буферов в конце кадра.
 */
@Mixin(Window.class)
public abstract class MixinWindow {

    @Inject(method = "<init>", at = @At("RETURN"))
    private void initHyperionFastUi(final CallbackInfo ci) {
        FastUi.windowInit();
    }

    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void endFrame(final CallbackInfo ci) {
        BufferAllocatorPool.onEndFrame();
    }
}
