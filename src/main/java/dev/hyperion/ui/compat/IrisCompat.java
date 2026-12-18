package dev.hyperion.ui.compat;

import dev.hyperion.ui.FastUi;

import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

/**
 * Порт ImmediatelyFast: доступ к внутренностям Iris (ImmediateState) через
 * рефлексию — без внешних библиотек.
 */
public class IrisCompat {

    public static boolean IRIS_LOADED = false;

    public static BooleanSupplier isRenderingLevel;
    public static Consumer<Boolean> renderWithExtendedVertexFormat;
    public static ThreadLocal<Boolean> skipExtension;

    public static void init() {
        try {
            final Class<?> immediateStateClass = Class.forName("net.irisshaders.iris.vertices.ImmediateState");

            final Field isRenderingLevelField = immediateStateClass.getDeclaredField("isRenderingLevel");
            isRenderingLevelField.setAccessible(true);
            isRenderingLevel = (BooleanSupplier) isRenderingLevelField.get(null);

            final Field renderWithExtendedField = immediateStateClass.getDeclaredField("renderWithExtendedVertexFormat");
            renderWithExtendedField.setAccessible(true);
            final Field f = renderWithExtendedField;
            renderWithExtendedVertexFormat = value -> {
                try {
                    f.set(null, value);
                } catch (IllegalAccessException e) {
                    throw new RuntimeException(e);
                }
            };

            final Field skipExtensionField = immediateStateClass.getDeclaredField("skipExtension");
            skipExtensionField.setAccessible(true);
            @SuppressWarnings("unchecked")
            final ThreadLocal<Boolean> local = (ThreadLocal<Boolean>) skipExtensionField.get(null);
            skipExtension = local;

            IRIS_LOADED = true;
            FastUi.LOGGER.info("Iris compatibility enabled.");
        } catch (Throwable t) {
            IRIS_LOADED = false;
            FastUi.LOGGER.error("Failed to initialize Iris compatibility. Обновите Iris/Hyperion, если батчинг с шейдерами ведёт себя странно", t);
        }
    }
}
