package dev.hyperion.ui.mixin.hud.compat.journeymap;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphics;
import dev.hyperion.ui.FastUi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: JourneyMap миникарта — сброс батча перед отрисовкой.
 */
@SuppressWarnings("UnresolvedMixinReference")
@Mixin(targets = "journeymap.client.ui.minimap.MiniMap", remap = false)
@Pseudo
public abstract class MixinJourneyMap_MiniMap {

    @Inject(method = "drawMap", at = @At("HEAD"))
    private void forceDrawBatch(final CallbackInfo ci, @Local(argsOnly = true) final GuiGraphics drawContext) {
        if (FastUi.runtimeConfig.hud_batching) {
            drawContext.flush();
        }
    }
}
