package dev.hyperion.ui.mixin.core;

import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Порт ImmediatelyFast: текстовые RenderType-слои теряют флаг translucency —
 * это позволяет батчить их (consolidate consecutive geometry).
 */
@Mixin(value = RenderType.class, priority = 500)
public abstract class MixinRenderLayer {

    @ModifyArg(
            method = {
                    "lambda$static$17", // TEXT
                    "lambda$static$18", // TEXT_INTENSITY
                    "lambda$static$19", // TEXT_POLYGON_OFFSET
                    "lambda$static$20", // TEXT_INTENSITY_POLYGON_OFFSET
                    "lambda$static$21", // TEXT_SEE_THROUGH
                    "lambda$static$22"  // TEXT_INTENSITY_SEE_THROUGH
            },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderType;create(Ljava/lang/String;Lcom/mojang/blaze3d/vertex/VertexFormat;Lcom/mojang/blaze3d/vertex/VertexFormat$Mode;IZZLnet/minecraft/client/renderer/RenderType$CompositeState;)Lnet/minecraft/client/renderer/RenderType$CompositeRenderType;"),
            index = 5
    )
    private static boolean changeTranslucency(final boolean value) {
        return false;
    }
}
