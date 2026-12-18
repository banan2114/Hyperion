package dev.hyperion.ui.feature;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Порт ImmediatelyFast: атлас-текстура для карт — до 1024 карт на одной
 * текстуре вместо отдельных текстур (map_atlas_generation).
 */
public class MapAtlasTexture implements AutoCloseable {

    public static final int ATLAS_SIZE = 4096;
    public static final int MAP_SIZE = 128;
    public static final int MAPS_PER_ATLAS = (ATLAS_SIZE / MAP_SIZE) * (ATLAS_SIZE / MAP_SIZE);

    private final int id;
    private final ResourceLocation identifier;
    private final DynamicTexture texture;
    private int mapCount;

    public MapAtlasTexture(final int id) {
        this.id = id;

        this.identifier = ResourceLocation.fromNamespaceAndPath("immediatelyfast", "map_atlas/" + id);
        this.texture = new DynamicTexture(ATLAS_SIZE, ATLAS_SIZE, true);
        Minecraft.getInstance().getTextureManager().register(this.identifier, this.texture);
    }

    public int getNextMapLocation() {
        if (this.mapCount >= MAPS_PER_ATLAS) {
            return -1;
        }

        final byte atlasX = (byte) (this.mapCount % (ATLAS_SIZE / MAP_SIZE));
        final byte atlasY = (byte) (this.mapCount / (ATLAS_SIZE / MAP_SIZE));
        this.mapCount++;

        return (this.id << 16) | (atlasX << 8) | atlasY;
    }

    public int getId() {
        return this.id;
    }

    public ResourceLocation getIdentifier() {
        return this.identifier;
    }

    public DynamicTexture getTexture() {
        return this.texture;
    }

    @Override
    public void close() {
        this.texture.close();
        Minecraft.getInstance().getTextureManager().release(this.identifier);
    }
}
