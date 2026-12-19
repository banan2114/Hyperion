package dev.hyperion;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/** Common initializer used on a dedicated server; no client classes are referenced. */
public final class HyperionServer implements ModInitializer {
    @Override
    public void onInitialize() {
        var loader = FabricLoader.getInstance();
        Hyperion.LOGGER.info("Hyperion server initializer: environment={}, sodiumLoaded={}",
                loader.getEnvironmentType(), loader.isModLoaded("sodium"));
    }
}
