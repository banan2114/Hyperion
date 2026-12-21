package dev.hyperion.mixin.minecraft;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.hyperion.Hyperion;
import dev.hyperion.upscaling.FsrUpscaler;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class MixinGameRendererUpscaling {
    @WrapMethod(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V")
    private void hyperion$renderWithOptionalUpscaling(DeltaTracker deltaTracker, boolean renderWorld,
                                                       Operation<Void> original) {
        boolean wasActive = FsrUpscaler.INSTANCE.hyperion$isActive();
        boolean started = false;
        try {
            try {
                started = FsrUpscaler.INSTANCE.beginFrame(Minecraft.getInstance(), renderWorld);
            } catch (RuntimeException e) {
                // Optional renderer/resource checks must not turn an unsupported
                // path into a client crash. beginFrame may have saved state
                // before failing, so the cleanup below still runs.
                Hyperion.LOGGER.warn("FSR1 prototype could not start; using the native path", e);
            }
            if (!started && !wasActive && FsrUpscaler.INSTANCE.hyperion$hasFrameState()) {
                // A failed beginFrame may have partially exchanged the target.
                // Restore it before vanilla renders this frame on the native path.
                FsrUpscaler.INSTANCE.endFrame();
            }
            original.call(deltaTracker, renderWorld);
        } finally {
            // Also clean up an exception during startup or rendering, but do not
            // let a nested render call end its parent's active frame.
            if (started || (!wasActive && FsrUpscaler.INSTANCE.hyperion$hasFrameState())) {
                FsrUpscaler.INSTANCE.endFrame();
            }
        }
    }

    @Inject(
            method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V",
                    shift = At.Shift.AFTER)
    )
    private void hyperion$finishAfterWorldRender(CallbackInfo ci) {
        // Screenshots and entity-outline handling immediately follow renderLevel
        // in vanilla. Finish the upscale before either of those operations can
        // observe the temporarily exchanged target state.
        FsrUpscaler.INSTANCE.finishWorldPass();
    }

    @Inject(
            method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V"),
            require = 1
    )
    private void hyperion$finishReducedWorldPass(CallbackInfo ci) {
        // This is the depth clear immediately before the GUI projection is
        // established. Restoring here keeps HUD, screens, and toasts native.
        FsrUpscaler.INSTANCE.finishWorldPass();
    }
}
