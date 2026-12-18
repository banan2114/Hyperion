package dev.hyperion.ui.batching;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;

import java.util.function.BiFunction;

import static net.minecraft.Util.memoize;

/**
 * Порт ImmediatelyFast: собственные RenderType для батчинга текстур GUI
 * (аналоги ванильных texture/colored_texture без state-shard-ов).
 */
public class BatchingRenderLayers {

    public static final BiFunction<Integer, BlendFuncDepthFuncState, RenderType> TEXTURE = memoize((id, blendFuncDepthFunc) ->
            new ImmediatelyFastRenderLayer("texture", VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX, false, () -> {
                blendFuncDepthFunc.saveAndApply();
                RenderSystem.setShaderTexture(0, id);
                RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
                RenderSystem.setShader(GameRenderer::getPositionTexShader);
            }, blendFuncDepthFunc::revert));

    public static final BiFunction<Integer, BlendFuncDepthFuncState, RenderType> COLORED_TEXTURE = memoize((id, blendFuncDepthFunc) ->
            new ImmediatelyFastRenderLayer("colored_texture", VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR, false, () -> {
                blendFuncDepthFunc.saveAndApply();
                RenderSystem.setShaderTexture(0, id);
                RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            }, blendFuncDepthFunc::revert));

    private static class ImmediatelyFastRenderLayer extends RenderType {

        private ImmediatelyFastRenderLayer(final String name, final VertexFormat.Mode drawMode, final VertexFormat vertexFormat,
                                           final boolean translucent, final Runnable startAction, final Runnable endAction) {
            super("hyperion_" + name, vertexFormat, drawMode, 2048, false, translucent, startAction, endAction);
        }
    }
}
