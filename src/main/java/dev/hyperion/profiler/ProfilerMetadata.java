package dev.hyperion.profiler;

import com.google.gson.GsonBuilder;
import com.google.gson.FieldNamingPolicy;
import dev.hyperion.Hyperion;
import dev.hyperion.sodiumCompat.IrisCheck;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Captures the environment which must remain constant across a paired run. */
public final class ProfilerMetadata {
    private ProfilerMetadata() {
    }

    public static Map<String, String> capture(Minecraft client) {
        if (client.level == null) {
            throw new IllegalStateException("A loaded world is required");
        }
        Map<String, String> result = new LinkedHashMap<>();
        result.put("minecraft_version", SharedConstants.getCurrentVersion().getName());
        result.put("java_version", System.getProperty("java.version", "unknown"));
        result.put("os_name", System.getProperty("os.name", "unknown"));
        result.put("os_version", System.getProperty("os.version", "unknown"));
        result.put("os_arch", System.getProperty("os.arch", "unknown"));
        result.put("gpu_renderer", glString(GL11.GL_RENDERER));
        result.put("gpu_vendor", glString(GL11.GL_VENDOR));
        result.put("gpu_version", glString(GL11.GL_VERSION));
        result.put("hyperion_compatible", Boolean.toString(Hyperion.IS_COMPATIBLE));
        result.put("hyperion_sparse_buffer", Boolean.toString(Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER));
        result.put("iris_loaded", Boolean.toString(IrisCheck.IRIS_LOADED));
        result.put("iris_shader_active", Boolean.toString(IrisCheck.isShaderPackInUse()));
        result.put("world_instance", Integer.toHexString(System.identityHashCode(client.level)));
        result.put("world_dimension", client.level.dimension().location().toString());
        result.put("world_name", "multiplayer");
        result.put("world_seed", "unknown");
        result.put("world_game_type", "unknown");
        MinecraftServer server = client.getSingleplayerServer();
        if (server != null) {
            result.put("world_name", server.getWorldData().getLevelName());
            result.put("world_seed", Long.toString(server.getWorldData().worldGenOptions().seed()));
            result.put("world_game_type", String.valueOf(server.getWorldData().getGameType()));
        }
        result.put("render_distance", Integer.toString(client.options.getEffectiveRenderDistance()));
        result.put("render_distance_setting", String.valueOf(client.options.renderDistance().get()));
        result.put("graphics", String.valueOf(client.options.graphicsMode().get()));
        result.put("clouds", String.valueOf(client.options.cloudStatus().get()));
        result.put("particles", String.valueOf(client.options.particles().get()));
        result.put("fov", String.valueOf(client.options.fov().get()));

        String settingsJson = new GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .excludeFieldsWithModifiers(Modifier.PRIVATE)
                .create()
                .toJson(Hyperion.config);
        result.put("hyperion_settings_json", settingsJson);
        result.put("hyperion_settings_sha256", sha256(settingsJson));
        addSodiumSettings(result);
        return result;
    }

    private static void addSodiumSettings(Map<String, String> result) {
        try {
            var options = SodiumClientMod.options();
            result.put("sodium_use_entity_culling", Boolean.toString(options.performance.useEntityCulling));
            result.put("sodium_always_defer_chunk_updates", Boolean.toString(options.performance.alwaysDeferChunkUpdates));
            result.put("sodium_animate_only_visible_textures", Boolean.toString(options.performance.animateOnlyVisibleTextures));
            result.put("sodium_cpu_render_ahead_limit", Integer.toString(options.advanced.cpuRenderAheadLimit));
            result.put("sodium_terrain_sorting", Boolean.toString(options.debug.terrainSortingEnabled));
        } catch (Throwable throwable) {
            result.put("sodium_settings", "unavailable: " + throwable.getClass().getSimpleName());
        }
    }

    private static String glString(int name) {
        String value = GL11.glGetString(name);
        return value == null ? "unknown" : value;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                result.append(String.format("%02x", b & 0xff));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
