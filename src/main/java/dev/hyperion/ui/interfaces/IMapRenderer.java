package dev.hyperion.ui.interfaces;

import dev.hyperion.ui.feature.MapAtlasTexture;

/**
 * Доступ к атласам карт из миксинов MapRenderer.
 */
public interface IMapRenderer {

    MapAtlasTexture immediatelyFast$getMapAtlasTexture(int id);

    int immediatelyFast$getAtlasMapping(final int mapId);
}
