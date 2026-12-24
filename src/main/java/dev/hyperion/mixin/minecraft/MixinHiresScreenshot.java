package dev.hyperion.mixin.minecraft;

import dev.hyperion.screenshot.HiresScreenshot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Size flip around rendering for hi-res screenshots: HEAD prepares the
 * doubled framebuffer before the frame is rendered, RETURN grabs the
 * finished frame (including HUD and hand) and restores the original
 * sizes. FSR upscaling bypasses capture frames via its beginFrame guard.
 */
@Mixin(GameRenderer.class)
public class MixinHiresScreenshot {
    @Inject(
            method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
            at = @At("HEAD")
    )
    private void hyperion$hiresHead(DeltaTracker deltaTracker, boolean renderWorld, CallbackInfo ci) {
        HiresScreenshot.onRenderHead(Minecraft.getInstance());
    }

    @Inject(
            method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
            at = @At("RETURN")
    )
    private void hyperion$hiresReturn(DeltaTracker deltaTracker, boolean renderWorld, CallbackInfo ci) {
        HiresScreenshot.onRenderReturn(Minecraft.getInstance());
    }
}
