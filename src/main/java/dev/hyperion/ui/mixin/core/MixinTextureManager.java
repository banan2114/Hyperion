package dev.hyperion.ui.mixin.core;

import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Порт ImmediatelyFast: удаление уничтоженных текстур из карты TextureManager.
 */
@Mixin(TextureManager.class)
public abstract class MixinTextureManager {

    @Shadow
    @Final
    private Map<ResourceLocation, AbstractTexture> textures;

    @Inject(method = "release", at = @At("RETURN"))
    private void removeDestroyedTexture(final ResourceLocation id, final CallbackInfo ci) {
        this.textures.remove(id);
    }
}
