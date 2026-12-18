package dev.hyperion.ui.batching;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;

import java.util.Stack;

/**
 * Порт ImmediatelyFast: сохранение/восстановление состояния блендинга и
 * depth-теста вокруг батчинга.
 */
public record BlendFuncDepthFuncState(boolean BLEND, boolean DEPTH_TEST, int GL_BLEND_SRC_RGB, int GL_BLEND_SRC_ALPHA,
                                      int GL_BLEND_DST_RGB, int GL_BLEND_DST_ALPHA, int GL_DEPTH_FUNC) {

    private static final Stack<BlendFuncDepthFuncState> STACK = new Stack<>();

    public static BlendFuncDepthFuncState current() {
        return new BlendFuncDepthFuncState(
                GlStateManager.BLEND.mode.enabled,
                GlStateManager.DEPTH.mode.enabled,
                GlStateManager.BLEND.srcRgb,
                GlStateManager.BLEND.srcAlpha,
                GlStateManager.BLEND.dstRgb,
                GlStateManager.BLEND.dstAlpha,
                GlStateManager.DEPTH.func
        );
    }

    public void saveAndApply() {
        STACK.push(current());
        this.apply();
    }

    public void revert() {
        STACK.pop().apply();
    }

    public void apply() {
        if (BLEND) {
            RenderSystem.enableBlend();
        } else {
            RenderSystem.disableBlend();
        }
        RenderSystem.blendFuncSeparate(GL_BLEND_SRC_RGB, GL_BLEND_DST_RGB, GL_BLEND_SRC_ALPHA, GL_BLEND_DST_ALPHA);

        if (DEPTH_TEST) {
            RenderSystem.enableDepthTest();
        } else {
            RenderSystem.disableDepthTest();
        }
        RenderSystem.depthFunc(GL_DEPTH_FUNC);
    }
}
