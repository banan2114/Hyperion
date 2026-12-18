package dev.hyperion.ui.mixin.font;

import net.minecraft.client.gui.font.FontTexture;
import dev.hyperion.ui.FastUi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт ImmediatelyFast: атлас глифов 256→2048 — меньше переключений
 * текстур при рендере текста (font_atlas_resizing).
 */
@Mixin(FontTexture.class)
public abstract class MixinGlyphAtlasTexture {

    @Unique
    private boolean hyperion$shouldResizeFontAtlas;

    @Inject(method = "<init>", at = @At(value = "CTOR_HEAD", unsafe = true))
    private void checkFontAtlasResizing(final CallbackInfo ci) {
        this.hyperion$shouldResizeFontAtlas = FastUi.runtimeConfig.font_atlas_resizing;
    }

    @ModifyConstant(method = "*", constant = @Constant(intValue = 256))
    private int modifyGlyphAtlasTextureSize(final int original) {
        return this.hyperion$shouldResizeFontAtlas ? 2048 : 256;
    }

    @ModifyConstant(method = "*", constant = @Constant(floatValue = 256F))
    private float modifyGlyphAtlasTextureSize(final float original) {
        return this.hyperion$shouldResizeFontAtlas ? 2048F : 256F;
    }
}
