package dev.hyperion;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.DedicatedServerModInitializer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerCompatibilityResourcesTest {

    @Test
    void metadataSupportsServerWithoutRequiringClientSodium() throws IOException {
        JsonObject metadata = readJson("/fabric.mod.json");

        assertEquals("*", metadata.get("environment").getAsString());
        assertFalse(metadata.getAsJsonObject("depends").has("sodium"));
        assertEquals("=0.6.13", metadata.getAsJsonObject("suggests").get("sodium").getAsString());
        assertEquals("dev.hyperion.HyperionServer", metadata.getAsJsonObject("entrypoints")
                .getAsJsonArray("server").get(0).getAsString());
    }

    @Test
    void serverEntrypointUsesDedicatedServerContract() {
        assertTrue(DedicatedServerModInitializer.class.isAssignableFrom(HyperionServer.class));
    }

    @Test
    void lithiumClientOnlyMixinsAreIsolatedFromCommonMixins() throws IOException {
        JsonObject lithium = readJson("/lithium.mixins.json");
        Set<String> common = new java.util.HashSet<>();
        lithium.getAsJsonArray("mixins").forEach(entry -> common.add(entry.getAsString()));
        Set<String> client = new java.util.HashSet<>();
        lithium.getAsJsonArray("client").forEach(entry -> client.add(entry.getAsString()));

        assertTrue(client.containsAll(Set.of(
                "chunk.entity_class_groups.ClientLevelMixin",
                "debug.palette.ClientPacketListenerMixin")));
        assertTrue(java.util.Collections.disjoint(common, client));
    }

    @Test
    void hyperionClientMixinsAreIsolatedFromCommonMixins() throws IOException {
        JsonObject general = readJson("/hyperion.mixins.json");
        Set<String> common = new java.util.HashSet<>();
        general.getAsJsonArray("mixins").forEach(entry -> common.add(entry.getAsString()));
        assertEquals(Set.of(
                "loading.MinecraftServerLoadingMixin",
                "loading.ServerLevelLoadingMixin"), common);
        assertTrue(general.getAsJsonArray("client").size() > 0);

        for (String path : Set.of("/hyperion.ui.mixins.json", "/hyperion.exit.mixins.json")) {
            JsonObject config = readJson(path);
            assertEquals(0, config.getAsJsonArray("mixins").size(), path);
            assertTrue(config.getAsJsonArray("client").size() > 0, path);
        }
    }

    @Test
    void commonHyperionStateHasNoClientReferences() throws IOException {
        String bytecode = new String(readBytes("/dev/hyperion/Hyperion.class"), StandardCharsets.ISO_8859_1);
        for (String forbidden : Set.of(
                "org/lwjgl",
                "net/minecraft/client",
                "net/caffeinemc/mods/sodium/client",
                "net/irisshaders")) {
            assertFalse(bytecode.contains(forbidden), "common Hyperion class references " + forbidden);
        }
    }

    @Test
    void serverEntrypointHasNoClientReferences() throws IOException {
        String bytecode = new String(readBytes("/dev/hyperion/HyperionServer.class"), StandardCharsets.ISO_8859_1);
        for (String forbidden : Set.of(
                "org/lwjgl",
                "net/minecraft/client",
                "net/caffeinemc/mods/sodium/client",
                "net/irisshaders")) {
            assertFalse(bytecode.contains(forbidden), "server entrypoint references " + forbidden);
        }
    }

    private static JsonObject readJson(String path) throws IOException {
        try (InputStream stream = ServerCompatibilityResourcesTest.class.getResourceAsStream(path);
             InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static byte[] readBytes(String path) throws IOException {
        try (InputStream stream = ServerCompatibilityResourcesTest.class.getResourceAsStream(path)) {
            assertTrue(stream != null, "missing resource: " + path);
            return stream.readAllBytes();
        }
    }
}
