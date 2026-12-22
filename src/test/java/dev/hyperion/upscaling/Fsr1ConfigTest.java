package dev.hyperion.upscaling;

import dev.hyperion.config.HyperionConfig;
import dev.hyperion.config.UpscalingMode;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        assertEquals(UpscalingMode.OFF, config.upscaling_mode);
        assertEquals(75, config.upscale_render_scale_percent);
    }

    @Test
    void invalidUpscalingScaleIsRejected() throws Exception {
        HyperionConfig config = newConfig();
        config.upscale_render_scale_percent = 49;
        assertThrows(IllegalArgumentException.class, config::validate);
        config = newConfig();
        config.upscale_render_scale_percent = 101;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
}
