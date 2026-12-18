package dev.hyperion.ui.mixin.map;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.MapRenderer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.feature.MapAtlasTexture;
import dev.hyperion.ui.interfaces.IMapRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static dev.hyperion.ui.feature.MapAtlasTexture.ATLAS_SIZE;
import static dev.hyperion.ui.feature.MapAtlasTexture.MAP_SIZE;

/**
 * Порт ImmediatelyFast: рендер карт через атлас-текстуру (вместо отдельных
 * 128×128 текстур на карту).
 */
@Mixin(value = MapRenderer.MapInstance.class, priority = 1100)
public abstract class MixinMapRenderer_MapTexture {

    @Shadow
    private MapItemSavedData data;

    @Mutable
    @Shadow
    @Final
    private DynamicTexture texture;

    @Shadow
    @Final
    MapRenderer field_2047;

    @Unique
    private int hyperion$atlasX;
    @Unique
    private int hyperion$atlasY;
    @Unique
    private MapAtlasTexture hyperion$atlasTexture;

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "(IIZ)Lnet/minecraft/client/renderer/texture/DynamicTexture;"))
    private DynamicTexture initAtlasParametersAndDontAllocateTexture(final int width, final int height, final boolean useMipmaps,
                                                                     @Local(argsOnly = true, ordinal = 0) final int id) {
        final int packedLocation = ((IMapRenderer) this.field_2047).immediatelyFast$getAtlasMapping(id);
        if (packedLocation == -1) {
            FastUi.LOGGER.warn("Map {} is not in an atlas", id);
            // Атлас не создан — используем ванильную систему
            return new DynamicTexture(width, height, useMipmaps);
        }

        this.hyperion$atlasX = ((packedLocation >> 8) & 0xFF) * MAP_SIZE;
        this.hyperion$atlasY = (packedLocation & 0xFF) * MAP_SIZE;
        this.hyperion$atlasTexture = ((IMapRenderer) this.field_2047).immediatelyFast$getMapAtlasTexture(packedLocation >> 16);
        if (this.hyperion$atlasTexture == null) {
            throw new IllegalStateException("getMapAtlasTexture returned null for packedLocation " + packedLocation + " (map " + id + ")");
        }

        // Текстура-заглушка: поле texture будет очищено ниже
        final DynamicTexture dummy = new DynamicTexture(width, height, useMipmaps);
        return dummy;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureManager;register(Ljava/lang/String;Lnet/minecraft/client/renderer/texture/DynamicTexture;)Lnet/minecraft/resources/ResourceLocation;"))
    private ResourceLocation getAtlasTextureIdentifier(final TextureManager textureManager, final String id, final DynamicTexture texture) {
        if (this.hyperion$atlasTexture != null) {
            this.texture = null; // Не оставляем ссылку на незарегистрированную заглушку
            texture.close();
            return this.hyperion$atlasTexture.getIdentifier();
        } else {
            return textureManager.register(id, texture);
        }
    }

    @Inject(method = "updateTexture", at = @At("HEAD"), cancellable = true)
    private void updateAtlasTexture(final CallbackInfo ci) {
        if (this.hyperion$atlasTexture != null) {
            ci.cancel();
            final DynamicTexture atlasTexture = this.hyperion$atlasTexture.getTexture();
            final NativeImage atlasImage = atlasTexture.getPixels();
            if (atlasImage == null) {
                throw new IllegalStateException("Atlas texture has already been closed");
            }

            for (int x = 0; x < MAP_SIZE; x++) {
                for (int y = 0; y < MAP_SIZE; y++) {
                    final int i = x + y * MAP_SIZE;
                    atlasImage.setPixelRGBA(this.hyperion$atlasX + x, this.hyperion$atlasY + y,
                            MapColor.getColorFromPackedId(this.data.colors[i]));
                }
            }
            atlasTexture.bind();
            atlasImage.upload(0, this.hyperion$atlasX, this.hyperion$atlasY, this.hyperion$atlasX, this.hyperion$atlasY,
                    MAP_SIZE, MAP_SIZE, false, false);
        }
    }

    @Redirect(
            method = "draw",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;setUv(FF)Lcom/mojang/blaze3d/vertex/VertexConsumer;"),
            slice = @Slice(
                    from = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;addVertex(Lorg/joml/Matrix4f;FFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;", ordinal = 0),
                    to = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;setLight(I)Lcom/mojang/blaze3d/vertex/VertexConsumer;", ordinal = 3)
            )
    )
    private VertexConsumer drawAtlasTexture(final VertexConsumer instance, float u, float v) {
        if (this.hyperion$atlasTexture != null) {
            if (u == 0 && v == 1) {
                u = (float) this.hyperion$atlasX / ATLAS_SIZE;
                v = (float) (this.hyperion$atlasY + MAP_SIZE) / ATLAS_SIZE;
            } else if (u == 1 && v == 1) {
                u = (float) (this.hyperion$atlasX + MAP_SIZE) / ATLAS_SIZE;
                v = (float) (this.hyperion$atlasY + MAP_SIZE) / ATLAS_SIZE;
            } else if (u == 1 && v == 0) {
                u = (float) (this.hyperion$atlasX + MAP_SIZE) / ATLAS_SIZE;
                v = (float) this.hyperion$atlasY / ATLAS_SIZE;
            } else if (u == 0 && v == 0) {
                u = (float) this.hyperion$atlasX / ATLAS_SIZE;
                v = (float) this.hyperion$atlasY / ATLAS_SIZE;
            }
        }
        return instance.setUv(u, v);
    }
}
