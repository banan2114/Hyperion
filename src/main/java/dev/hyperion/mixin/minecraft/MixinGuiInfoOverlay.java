package dev.hyperion.mixin.minecraft;

import dev.hyperion.overlay.InfoOverlay;
import dev.hyperion.screenshot.HiresScreenshot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs the info overlay drawing, FPS sampling and hi-res key polling at the end of HUD rendering. */
@Mixin(Gui.class)
public class MixinGuiInfoOverlay {
    @Inject(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
            at = @At("RETURN")
    )
    private void hyperion$infoOverlay(GuiGraphics graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        HiresScreenshot.poll(mc);
        InfoOverlay.render(graphics, mc);
    }
}
