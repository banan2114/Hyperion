package dev.hyperion.sodiumCompat;

import dev.hyperion.Hyperion;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;

/**
 * Совместимость с Iris: пока активен пакет шейдеров, GPU-рендер Hyperion
 * отключается и террейн рисует Sodium в пайплайне Iris — шейдеры работают
 * как обычно. Как только шейдеры выключены — Hyperion снова включается
 * (переключение на лету см. MixinIrisShaderToggle).
 *
 * <p>Вызов безопасен при отсутствии Iris (short-circuit по IRIS_LOADED)
 * и защищён от отсутствия/поломки API: при ошибке запроса консервативно
 * считаем, что шейдеры активны — не вмешиваемся в пайплайн Iris.</p>
 */
public class IrisCheck {

    public static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");

    private static boolean warnedQueryFailure;

    private IrisCheck() {
    }

    /**
     * Активен ли СЕЙЧАС пакет шейдеров Iris.
     * false, если Iris не установлен. При ошибке запроса — true (консервативно).
     */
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

    /**
     * Разрешён ли GPU-рендер Hyperion с точки зрения Iris:
     * true = шейдеров нет (Hyperion работает), false = шейдеры активны
     * (Hyperion отступает, работает Sodium+Iris).
     */
    public static boolean isGpuRendererAllowed() {
        return !isShaderPackInUse();
    }
}
