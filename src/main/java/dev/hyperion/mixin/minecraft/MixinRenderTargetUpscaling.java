package dev.hyperion.mixin.minecraft;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.hyperion.upscaling.FsrUpscaler;
import dev.hyperion.upscaling.RenderTargetStateAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderTarget.class)
public abstract class MixinRenderTargetUpscaling implements RenderTargetStateAccess {
    @Shadow public int frameBufferId;
    @Shadow protected int colorTextureId;
    @Shadow protected int depthBufferId;
    @Shadow public int width;
    @Shadow public int height;
    @Shadow public int viewWidth;
    @Shadow public int viewHeight;
    @Shadow public int filterMode;

    @Override
    public RenderTargetState hyperion$getState() {
        return new RenderTargetState(frameBufferId, colorTextureId, depthBufferId,
                width, height, viewWidth, viewHeight, filterMode);
    }

    @Override
    public void hyperion$setState(RenderTargetState state) {
        frameBufferId = state.frameBufferId();
        colorTextureId = state.colorTextureId();
        depthBufferId = state.depthBufferId();
        width = state.width();
        height = state.height();
        viewWidth = state.viewWidth();
        viewHeight = state.viewHeight();
        filterMode = state.filterMode();
    }

    @Inject(method = "_bindWrite", at = @At("RETURN"))
    private void hyperion$keepReducedWorldViewport(boolean updateViewport, CallbackInfo ci) {
        // Vanilla often calls bindWrite(false) after clearing a same-sized
        // auxiliary target. That is not equivalent when the canonical world
        // target is temporarily reduced: the auxiliary clear changed the
        // viewport, and bindWrite(false) intentionally leaves it unchanged.
        FsrUpscaler.INSTANCE.hyperion$onTargetBound((RenderTarget) (Object) this);
    }
}
