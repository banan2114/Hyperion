package dev.hyperion.ui.mixin.core.compat;

import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.compat.CoreShaderBlacklist;
import dev.hyperion.ui.compat.ImmediatelyFastResourcePackMetadata;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Порт ImmediatelyFast: ресурс-паки с чужими core-шейдерами конфликтуют с
 * батчингом HUD и ресайзом атласа шрифтов — временно отключаем флаги.
 */
@Mixin(GameRenderer.class)
public abstract class MixinGameRendererResourcePackConflict {

    @Shadow
    @Final
    private Map<String, ShaderInstance> shaders;

    @Inject(method = "reloadShaders", at = @At("RETURN"))
    private void checkForCoreShaderModifications(final ResourceProvider factory, final CallbackInfo ci) {
        PackResources resourcePackWhichBreaksFontAtlasResizing = null;
        PackResources resourcePackWhichBreaksHudBatching = null;
        try {
            final Set<PackResources> breakingResourcePacks = new HashSet<>();
            for (Map.Entry<String, ShaderInstance> shaderProgramEntry : this.shaders.entrySet()) {
                if (!CoreShaderBlacklist.isBlacklisted(shaderProgramEntry.getKey())) {
                    continue;
                }

                final ResourceLocation vertexShaderIdentifier = ResourceLocation.parse(
                        "shaders/core/" + shaderProgramEntry.getValue().getVertexProgram().getName() + ".vsh");
                final PackResources vertexShaderResourcePack = factory.getResource(vertexShaderIdentifier)
                        .map(Resource::source).orElse(null);
                if (vertexShaderResourcePack != null && !vertexShaderResourcePack.equals(Minecraft.getInstance().getVanillaPackResources())) {
                    breakingResourcePacks.add(vertexShaderResourcePack);
                }
                final ResourceLocation fragmentShaderIdentifier = ResourceLocation.parse(
                        "shaders/core/" + shaderProgramEntry.getValue().getFragmentProgram().getName() + ".fsh");
                final PackResources fragmentShaderResourcePack = factory.getResource(fragmentShaderIdentifier)
                        .map(Resource::source).orElse(null);
                if (fragmentShaderResourcePack != null && !fragmentShaderResourcePack.equals(Minecraft.getInstance().getVanillaPackResources())) {
                    breakingResourcePacks.add(fragmentShaderResourcePack);
                }
            }
            for (PackResources resourcePack : breakingResourcePacks) {
                ImmediatelyFastResourcePackMetadata metadata = resourcePack.getMetadataSection(ImmediatelyFastResourcePackMetadata.SERIALIZER);
                if (metadata == null) {
                    metadata = ImmediatelyFastResourcePackMetadata.DEFAULT;
                }
                if (!metadata.compatibleFeatures().contains("font_atlas_resizing")) {
                    resourcePackWhichBreaksFontAtlasResizing = resourcePack;
                }
                if (!metadata.compatibleFeatures().contains("hud_batching")) {
                    resourcePackWhichBreaksHudBatching = resourcePack;
                }
            }
        } catch (Exception e) {
            FastUi.LOGGER.error("Failed to check for core shader modifications", e);
        }

        if (resourcePackWhichBreaksFontAtlasResizing != null) {
            FastUi.LOGGER.warn("Resource pack {} is not compatible with font atlas resizing. Temporarily disabling font atlas resizing.",
                    resourcePackWhichBreaksFontAtlasResizing.packId());
            if (FastUi.runtimeConfig.font_atlas_resizing) {
                FastUi.runtimeConfig.font_atlas_resizing = false;
                this.hyperion$reloadFontStorages();
            }
        } else if (FastUi.runtimeConfig != null && !FastUi.runtimeConfig.font_atlas_resizing) {
            FastUi.LOGGER.info("Re-enabling font atlas resizing because no incompatible resource packs are loaded.");
            FastUi.runtimeConfig.font_atlas_resizing = true;
            this.hyperion$reloadFontStorages();
        }
        if (resourcePackWhichBreaksHudBatching != null) {
            FastUi.LOGGER.warn("Resource pack {} is not compatible with HUD batching. Temporarily disabling HUD batching.",
                    resourcePackWhichBreaksHudBatching.packId());
            FastUi.runtimeConfig.hud_batching = false;
        } else if (FastUi.runtimeConfig != null && !FastUi.runtimeConfig.hud_batching) {
            FastUi.LOGGER.info("Re-enabling HUD batching because no incompatible resource packs are loaded.");
            FastUi.runtimeConfig.hud_batching = true;
        }
    }

    @Unique
    private void hyperion$reloadFontStorages() {
        // Пересборка атласа шрифтов: fontManager.setActiveFilters(options)
        Minecraft.getInstance().fontManager.updateOptions(Minecraft.getInstance().options);
    }
}
