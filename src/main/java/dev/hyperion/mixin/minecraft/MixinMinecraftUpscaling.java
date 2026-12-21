package dev.hyperion.mixin.minecraft;

import dev.hyperion.upscaling.FsrUpscaler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinMinecraftUpscaling {
    @Inject(method = "close", at = @At("HEAD"))
    private void hyperion$closeUpscaler(CallbackInfo ci) {
        FsrUpscaler.INSTANCE.shutdown();
    }

    @Inject(method = "resizeDisplay", at = @At("HEAD"))
    private void hyperion$resizeUpscaler(CallbackInfo ci) {
        // Resize always happens with the canonical native target. If a resize
        // interrupts a frame, abandon that scaled frame before vanilla resizes
        // its post chains and main target.
        FsrUpscaler.INSTANCE.endFrame();
    }
}
