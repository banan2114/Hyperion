package dev.hyperion.ui.mixin.map;

import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.gui.MapRenderer;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import dev.hyperion.ui.feature.MapAtlasTexture;
import dev.hyperion.ui.interfaces.IMapRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Порт ImmediatelyFast: распределение карт по атлас-текстурам.
 */
@Mixin(MapRenderer.class)
public abstract class MixinMapRenderer implements IMapRenderer {

    @Unique
    private final Int2ObjectMap<MapAtlasTexture> hyperion$mapAtlasTextures = new Int2ObjectOpenHashMap<>();

    @Unique
    private final Int2IntMap hyperion$mapIdToAtlasMapping = new Int2IntOpenHashMap();

    @Inject(method = "resetData", at = @At("RETURN"))
    private void clearMapAtlasTextures(final CallbackInfo ci) {
        for (MapAtlasTexture texture : this.hyperion$mapAtlasTextures.values()) {
            texture.close();
        }

        this.hyperion$mapAtlasTextures.clear();
        this.hyperion$mapIdToAtlasMapping.clear();
    }

    @Inject(method = "getOrCreateMapInstance", at = @At("HEAD"))
    private void createMapAtlasTexture(final MapId mapId, final MapItemSavedData state, final CallbackInfoReturnable<MapRenderer.MapInstance> cir) {
        this.hyperion$mapIdToAtlasMapping.computeIfAbsent(mapId.id(), k -> {
            for (MapAtlasTexture atlasTexture : this.hyperion$mapAtlasTextures.values()) {
                final int location = atlasTexture.getNextMapLocation();
                if (location != -1) {
                    return location;
                }
            }

            final MapAtlasTexture atlasTexture = new MapAtlasTexture(this.hyperion$mapAtlasTextures.size());
            this.hyperion$mapAtlasTextures.put(atlasTexture.getId(), atlasTexture);
            return atlasTexture.getNextMapLocation();
        });
    }

    @Override
    public MapAtlasTexture immediatelyFast$getMapAtlasTexture(final int id) {
        return this.hyperion$mapAtlasTextures.get(id);
    }

    @Override
    public int immediatelyFast$getAtlasMapping(final int mapId) {
        return this.hyperion$mapIdToAtlasMapping.getOrDefault(mapId, -1);
    }
}
