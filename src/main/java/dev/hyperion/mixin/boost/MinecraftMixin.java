package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class MinecraftMixin {

    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void hyperion$unfocusedFpsCap(CallbackInfoReturnable<Integer> cir) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled || boost.unfocused_fps_limit <= 0) {
            return;
        }
        Minecraft self = (Minecraft) (Object) this;
        if (self.isWindowActive()) {
            return; // окно в фокусе — лимит не трогаем
        }
        int cap = boost.unfocused_fps_limit;
        if (cir.getReturnValueI() > cap) {
            cir.setReturnValue(cap);
        }
    }
}
