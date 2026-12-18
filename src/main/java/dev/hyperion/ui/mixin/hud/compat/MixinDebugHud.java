package dev.hyperion.ui.mixin.hud.compat;

import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import dev.hyperion.ui.core.BatchableBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: порядок отрисовки GUI-слоёв F3-оверлея.
 */
@Mixin(value = DebugScreenOverlay.class, priority = 1500)
public abstract class MixinDebugHud {

    @Inject(method = "render", at = @At("RETURN"))
    private void fixDrawOrder(final GuiGraphics context, final CallbackInfo ci) {
        if (context.bufferSource() instanceof BatchableBufferSource batchableBufferSource) {
            batchableBufferSource.drawDirect(RenderType.gui());
            batchableBufferSource.drawDirect(RenderType.guiOverlay());
        }
    }
}
