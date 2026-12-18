package dev.hyperion.mixin.minecraft;

import dev.hyperion.Hyperion;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(FogRenderer.class)
public class MixinFogRenderer {
    @ModifyConstant(method = "setupFog", constant = @Constant(floatValue = 192.0F))
    private static float changeFog(float fog) {
        if (Hyperion.IS_ENABLED) {
            return 9999999f;
        } else {
            return fog;
        }
    }
}
