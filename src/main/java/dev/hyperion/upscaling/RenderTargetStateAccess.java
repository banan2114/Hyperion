package dev.hyperion.upscaling;

/**
 * Internal attachment state used by the prototype to temporarily give the
 * canonical Minecraft main target a reduced-resolution allocation.
 */
public interface RenderTargetStateAccess {
    RenderTargetState hyperion$getState();

    void hyperion$setState(RenderTargetState state);

    record RenderTargetState(
            int frameBufferId,
            int colorTextureId,
            int depthBufferId,
            int width,
            int height,
            int viewWidth,
            int viewHeight,
            int filterMode
    ) {
    }
}
