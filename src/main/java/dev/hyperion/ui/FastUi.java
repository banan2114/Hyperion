package dev.hyperion.ui;

import dev.hyperion.Hyperion;
import dev.hyperion.ui.compat.IrisCompat;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.opengl.GL11C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class FastUi {

    public static final Logger LOGGER = LoggerFactory.getLogger("Hyperion/FastUI");
    public static FastUiRuntimeConfig runtimeConfig;

    private FastUi() {
    }

    /** Вызывается при инициализации окна (первый доступ к GL). */
    public static void windowInit() {
        final String gpuVendor = GL11C.glGetString(GL11C.GL_VENDOR);
        final String gpuModel = GL11C.glGetString(GL11C.GL_RENDERER);
        final String glVersion = GL11C.glGetString(GL11C.GL_VERSION);
        LOGGER.info("FastUI: {} ({}) / OpenGL {}", gpuModel, gpuVendor, glVersion);

        runtimeConfig = new FastUiRuntimeConfig(Hyperion.config);

        // Apple GPU: ванильная загрузка буферов медленнее — выключаем fast upload
        if (gpuVendor != null && gpuVendor.toLowerCase().startsWith("apple") && runtimeConfig.fast_buffer_upload) {
            LOGGER.warn("Apple GPU detected. Disabling fast buffer upload.");
            runtimeConfig.fast_buffer_upload = false;
        }

        if (FabricLoader.getInstance().isModLoaded("iris")) {
            IrisCompat.init();
        }
    }
}
