package dev.hyperion.upscaling;

import dev.hyperion.config.HyperionConfig;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class Fsr1ConfigTest {
    private static HyperionConfig newConfig() throws Exception {
        Constructor<HyperionConfig> constructor = HyperionConfig.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    @Test
    void upscalingDefaultsToNativeRendering() throws Exception {
        HyperionConfig config = newConfig();
        config.validate();
        assertFalse(config.fsr1_enabled);
        assertEquals(75, config.fsr1_render_scale_percent);
    }

    @Test
    void invalidUpscalingScaleIsRejected() throws Exception {
        HyperionConfig config = newConfig();
        config.fsr1_render_scale_percent = 49;
        assertThrows(IllegalArgumentException.class, config::validate);
        config = newConfig();
        config.fsr1_render_scale_percent = 101;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
}
