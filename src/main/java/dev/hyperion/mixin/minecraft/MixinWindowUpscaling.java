package dev.hyperion.mixin.minecraft;

import com.mojang.blaze3d.platform.Window;
import dev.hyperion.upscaling.FsrUpscaler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps world viewport queries in sync with the temporary reduced target. */
@Mixin(Window.class)
public class MixinWindowUpscaling {
    @Inject(method = "getWidth", at = @At("RETURN"), cancellable = true)
    private void hyperion$scaledWidth(CallbackInfoReturnable<Integer> cir) {
        int scaled = FsrUpscaler.INSTANCE.hyperion$scaledWidth(cir.getReturnValue());
        if (scaled != cir.getReturnValue()) {
            cir.setReturnValue(scaled);
        }
    }

    @Inject(method = "getHeight", at = @At("RETURN"), cancellable = true)
    private void hyperion$scaledHeight(CallbackInfoReturnable<Integer> cir) {
        int scaled = FsrUpscaler.INSTANCE.hyperion$scaledHeight(cir.getReturnValue());
        if (scaled != cir.getReturnValue()) {
            cir.setReturnValue(scaled);
        }
    }
}
