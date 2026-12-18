package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Boost: Dynamic FPS — когда окно не в фокусе (Alt-Tab) или свёрнуто,
 * ограничиваем FPS значением {@code unfocused_fps_limit} (по умолчанию 20).
 *
 * <p>Точка: Minecraft.getFramerateLimit() вызывается из runTick каждый кадр
 * (проверено по байткоду 1.21.1). Состояние фокуса читаем через
 * isWindowActive() — его выставляет Window.onFocus через WindowEventHandler.</p>
 */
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
