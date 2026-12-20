package dev.hyperion.worldgenprobe;

import net.fabricmc.api.DedicatedServerModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loads the test-only dedicated-server probe without adding client classes. */
public final class WorldgenProbeInitializer implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("HyperionWorldgenProbe");

    @Override
    public void onInitializeServer() {
        if (Boolean.getBoolean("hyperion.worldgen.probe")) {
            LOGGER.info("Hyperion worldgen probe arm={}, baseline={}",
                    System.getProperty("hyperion.worldgen.probe.arm", "unknown"),
                    Boolean.getBoolean("hyperion.worldgen.probe.baseline"));
        }
    }
}
