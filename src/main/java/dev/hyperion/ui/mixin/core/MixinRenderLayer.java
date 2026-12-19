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
                    "method_34834", // TEXT
                    "method_34833", // TEXT_INTENSITY
                    "method_36437", // TEXT_POLYGON_OFFSET
                    "method_36436", // TEXT_INTENSITY_POLYGON_OFFSET
                    "method_37348", // TEXT_SEE_THROUGH
                    "method_37347"  // TEXT_INTENSITY_SEE_THROUGH
            },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderType;create(Ljava/lang/String;Lcom/mojang/blaze3d/vertex/VertexFormat;Lcom/mojang/blaze3d/vertex/VertexFormat$Mode;IZZLnet/minecraft/client/renderer/RenderType$CompositeState;)Lnet/minecraft/client/renderer/RenderType$CompositeRenderType;"),
            index = 5
    )
    private static boolean changeTranslucency(final boolean value) {
        return false;
    }
}
