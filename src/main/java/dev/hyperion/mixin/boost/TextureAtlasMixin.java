package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boost: троттлинг анимаций текстур.
 *
 * <p>TextureAtlas.tick() обновляет и заливает на GPU все анимированные
 * спрайты (вода, лава, огонь, порталы) каждый игровой тик. Пропуская часть
 * тиков, режем стоимость загрузки текстур примерно в animation_interval раз.
 * Визуально: анимации вдвое реже при значении 2 — почти незаметно.</p>
 */
@Mixin(TextureAtlas.class)
public class TextureAtlasMixin {

    @Unique
    private int hyperion$animTick = 0;

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void hyperion$throttleAnimations(CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled || boost.animation_interval <= 1) {
            return;
        }
        if ((hyperion$animTick++ % boost.animation_interval) != 0) {
            ci.cancel();
        }
    }
}
