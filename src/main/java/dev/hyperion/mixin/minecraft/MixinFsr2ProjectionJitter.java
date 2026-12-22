package dev.hyperion.mixin.minecraft;

import dev.hyperion.upscaling.FsrUpscaler;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies the per-frame FSR2 subpixel jitter to the world projection matrix.
 * The offset is only produced while an FSR2 frame is rendering into the
 * reduced world target; every other projection (GUI, menus, native frames)
 * passes through untouched.
 */
@Mixin(GameRenderer.class)
public class MixinFsr2ProjectionJitter {
    @Inject(
            method = "getProjectionMatrix(D)Lorg/joml/Matrix4f;",
            at = @At("RETURN"),
            cancellable = true,
            require = 1
    )
    private void hyperion$applyFsr2Jitter(double fov, CallbackInfoReturnable<Matrix4f> cir) {
        Matrix4fc jittered = FsrUpscaler.INSTANCE.hyperion$jitterProjection(cir.getReturnValue());
        if (jittered != cir.getReturnValue()) {
            cir.setReturnValue((Matrix4f) jittered);
        }
    }
}
