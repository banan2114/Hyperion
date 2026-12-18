package dev.hyperion.mixin.minecraft;

import dev.hyperion.Hyperion;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
public class MixinLevelRenderer {
    @Redirect(method = "renderLevel", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(FF)F"), require = 0)
    private float redirectMax(float a, float b) {
        if (Hyperion.IS_ENABLED) {
            return a;
        }
        return Math.max(a, b);
    }

    @Redirect(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;getRenderDistance()F"))
    private float changeRD(GameRenderer instance) {
        float viewDistance = instance.getRenderDistance();
        if (Hyperion.IS_ENABLED) {
            var dist = Hyperion.config.region_keep_distance * 16;
            return dist == 32 * 16 ? viewDistance : (dist == 256 * 16 ? 9999999 : dist);
        }
        return viewDistance;
    }
}
