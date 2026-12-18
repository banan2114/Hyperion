package dev.hyperion.config;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;

import static org.junit.jupiter.api.Assertions.*;

class HyperionConfigTest {
    private static HyperionConfig newConfig() throws Exception {
        Constructor<HyperionConfig> constructor = HyperionConfig.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    @Test
    void defaultsAreValidAndMissingBoostIsRepaired() throws Exception {
        HyperionConfig config = newConfig();
        config.validate();
        config.boost = null;
        config.validate();
        assertNotNull(config.boost);
    }

    @Test
    void invalidValuesAreRejectedBeforeSaving() throws Exception {
        HyperionConfig config = newConfig();
        config.region_keep_distance = 1;
        assertThrows(IllegalArgumentException.class, config::validate);
        config = newConfig();
        config.boost.max_particles = -1;
        assertThrows(IllegalArgumentException.class, config::validate);
        config = newConfig();
        config.boost.los_min_distance = 100;
        config.boost.los_max_distance = 20;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
}
