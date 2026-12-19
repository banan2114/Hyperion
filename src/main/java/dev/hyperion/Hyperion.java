package dev.hyperion;

import dev.hyperion.config.HyperionConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common Hyperion state and configuration.
 *
 * <p>This class deliberately has no OpenGL, Sodium, Iris, or Minecraft client
 * references. It is also used by common/server mixin plugins; GPU capability
 * detection lives in the client-only HyperionClient class, which is only
 * referenced by the client renderer.</p>
 */
public class Hyperion {
    public static final String MOD_VERSION;
    public static final Logger LOGGER = LoggerFactory.getLogger("Hyperion");
    public static boolean IS_COMPATIBLE = false;
    public static boolean IS_ENABLED = false;
    public static boolean IS_DEBUG = System.getProperty("hyperion.isDebug", "false").equals("TRUE");
    public static boolean SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER = true;
    public static boolean FORCE_DISABLE = false;

    public static HyperionConfig config = HyperionConfig.loadOrCreate();

    static {
        ModContainer mod = (ModContainer) FabricLoader.getInstance().getModContainer("hyperion").orElseThrow(NullPointerException::new);
        var version = mod.getMetadata().getVersion().getFriendlyString();
        var commit = mod.getMetadata().getCustomValue("commit").getAsString();
        MOD_VERSION = version + "-" + commit;
    }
}
