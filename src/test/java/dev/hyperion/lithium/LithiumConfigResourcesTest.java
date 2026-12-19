package dev.hyperion.lithium;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LithiumConfigResourcesTest {

    private static final Set<String> EXPERIMENTAL_DEFAULTS = Set.of(
            "mixin.experimental",
            "mixin.experimental.entity",
            "mixin.experimental.entity.block_caching",
            "mixin.experimental.entity.block_caching.block_support",
            "mixin.experimental.entity.block_caching.block_touching",
            "mixin.experimental.entity.block_caching.fire_lava_touching",
            "mixin.experimental.entity.block_caching.fluid_pushing",
            "mixin.experimental.entity.block_caching.suffocation",
            "mixin.experimental.entity.item_entity_merging"
    );

    @Test
    void defaultsAndDependenciesAreSelfContained() throws IOException {
        Properties defaults = loadProperties("/assets/lithium/lithium-mixin-config-default.properties");
        Properties dependencies = loadProperties("/assets/lithium/lithium-mixin-config-dependencies.properties");

        assertEquals(150, defaults.size());
        assertEquals("true", defaults.getProperty("mixin.chunk.no_locking"));
        assertEquals("false", defaults.getProperty("mixin.ai.pathing"));
        assertEquals("false", defaults.getProperty("mixin.experimental"));
        assertEquals("true", defaults.getProperty("mixin.experimental.entity"));
        assertTrue(defaults.stringPropertyNames().containsAll(EXPERIMENTAL_DEFAULTS));
        assertTrue(defaults.stringPropertyNames().stream().allMatch(name -> name.startsWith("mixin.")));
        assertTrue(defaults.stringPropertyNames().stream().allMatch(name ->
                "true".equals(defaults.getProperty(name)) || "false".equals(defaults.getProperty(name))));

        for (String rule : dependencies.stringPropertyNames()) {
            assertTrue(defaults.containsKey(rule), "dependency rule is missing: " + rule);
            for (String edge : dependencies.getProperty(rule).split(",")) {
                String[] parts = edge.split(":", 2);
                assertEquals(2, parts.length, "invalid dependency edge: " + edge);
                assertTrue(defaults.containsKey(parts[0]), "missing dependency: " + parts[0]);
                assertTrue("true".equals(parts[1]) || "false".equals(parts[1]),
                        "invalid dependency value: " + edge);
            }
        }
    }

    @Test
    void mixinConfigsIncludeExperimentalModules() throws IOException {
        String common = readResource("/lithium.mixins.json");
        String fabric = readResource("/lithium-fabric.mixins.json");

        for (String entry : Set.of(
                "experimental.entity.block_caching.EntityMixin",
                "experimental.entity.block_caching.block_support.EntityMixin",
                "experimental.entity.block_caching.block_touching.EntityMixin",
                "experimental.entity.block_caching.fire_lava_touching.EntityMixin",
                "experimental.entity.block_caching.suffocation.EntityMixin",
                "experimental.entity.item_entity_merging.ItemEntityMixin")) {
            assertTrue(common.contains(entry), "missing common experimental mixin: " + entry);
        }
        assertTrue(fabric.contains("experimental.entity.block_caching.fluid_pushing.EntityMixin"));
        assertTrue(common.contains("chunk.no_locking.PalettedContainerMixin"));
        assertTrue(fabric.contains("entity.collisions.fluid.EntityMixin"));
    }

    private static Properties loadProperties(String path) throws IOException {
        Properties properties = new Properties();
        try (InputStream stream = LithiumConfigResourcesTest.class.getResourceAsStream(path)) {
            assertTrue(stream != null, "missing resource: " + path);
            properties.load(stream);
        }
        return properties;
    }

    private static String readResource(String path) throws IOException {
        try (InputStream stream = LithiumConfigResourcesTest.class.getResourceAsStream(path)) {
            assertTrue(stream != null, "missing resource: " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
