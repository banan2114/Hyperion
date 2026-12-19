package dev.hyperion;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Common initializer used on a dedicated server; no client classes are referenced. */
public final class HyperionServer implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Hyperion");

    @Override
    public void onInitializeServer() {
        var loader = FabricLoader.getInstance();
        LOGGER.info("Hyperion server initializer: environment={}, sodiumLoaded={}",
                loader.getEnvironmentType(), loader.isModLoaded("sodium"));
    }
}
