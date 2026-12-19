package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
