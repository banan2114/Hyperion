package dev.hyperion.sodiumCompat;

import dev.hyperion.Hyperion;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;

public class IrisCheck {

    public static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");

    private static boolean warnedQueryFailure;

    private IrisCheck() {
    }

    public static boolean isShaderPackInUse() {
        if (!IRIS_LOADED) {
            return false;
        }
        try {
            return IrisApi.getInstance().isShaderPackInUse();
        } catch (Throwable t) {
            if (!warnedQueryFailure) {
                warnedQueryFailure = true;
                Hyperion.LOGGER.warn("Не удалось запросить состояние Iris ({}), "
                        + "консервативно считаем шейдеры активными", t.toString());
            }
            return true;
        }
    }

    public static boolean isGpuRendererAllowed() {
        return !isShaderPackInUse();
    }
}
