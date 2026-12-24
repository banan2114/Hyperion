package dev.hyperion.config;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.hyperion.Hyperion;
import dev.hyperion.worldgen.WorldgenApproximation;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;

public class HyperionConfig {
    //The options
    public boolean enable_temporal_coherence = true;
    public int max_geometry_memory = 2048;
    public boolean automatic_memory = true;

    public boolean async_bfs = true;

    public int region_keep_distance = 32;


    public boolean render_fog = true;
    public boolean use_sodium_vertex_format = false;
    public boolean cull_degenerate_triangles = true;
    public boolean use_nv_fragment_shader_barycentric = true;

    /**
     * World upscaling mode (single selector replacing the old separate
     * FSR1/FSR2 toggles; see migrateLegacyUpscaling).
     */
    public UpscalingMode upscaling_mode = UpscalingMode.OFF;

    /** Internal world render resolution as a percentage of the window size. */
    public int upscale_render_scale_percent = 75;

    /**
     * Dynamic resolution scaling (experimental): while FSR 1.0/2.2 is
     * active, the effective render scale moves between
     * drs_min_scale_percent and upscale_render_scale_percent chasing
     * drs_target_ms average frame time. Off by default.
     */
    public boolean drs_enabled = false;

    /** Lowest render-scale percentage DRS may drop to under load. */
    public int drs_min_scale_percent = 50;

    /**
     * Target average frame time in milliseconds for DRS. With VSync
     * on this should be at least the monitor refresh interval.
     */
    public int drs_target_ms = 16;

    /** In-game info overlay (FPS, frame time, render scale, biome,
     *  coordinates), toggled in the options GUI. Off by default. */
    public boolean info_overlay_enabled = false;

    /** Appends FPS and coordinates to the window title (OptiFine style). Off by default. */
    public boolean title_stats_enabled = false;

    /** RCAS sharpening strength in [0, 1]; 0 is the sharpest (AMD convention). */
    public float fsr2_sharpness = 0.25f;

    /**
     * Noise-grid approximation for world generation (coarse cells plus
     * shared biome/material sampling). Applies to newly generated chunks
     * immediately; already-generated chunks are untouched. The JVM
     * property hyperion.worldgen.disableNoiseGridApproximation overrides
     * this to off. Probe runs ignore this field.
     */
    public boolean worldgen_noise_approximation = true;

    /**
     * Experimental ultra approximation for world generation: taller noise
     * cells, wider biome sharing and skipped above-terrain material work
     * on top of the noise-grid approximation. Much faster, but terrain
     * and biome borders deviate more from vanilla. Off by default; takes
     * effect for newly generated chunks immediately and does not require
     * worldgen_noise_approximation to be on. Probe runs ignore this field.
     */
    public boolean worldgen_ultra_approximation = false;

    /**
     * Experimental turbo approximation for world generation: on top of
     * ultra, deep underground aquifer fluids are skipped (deep caves
     * keep their shape but stay dry; ore veins still generate) and the
     * above-terrain margin tightens. Fastest
     * generation tier, furthest from vanilla below ground. Off by
     * default; does not require the other approximation toggles.
     * Probe runs ignore this field.
     */
    public boolean worldgen_turbo_approximation = false;

    /**
     * Experimental turbo-max approximation for world generation: on top
     * of turbo, whole noise cells far above the terrain are skipped
     * instead of evaluated block by block. Underground generation is
     * unchanged from turbo. Off by default; does not require the other
     * approximation toggles. Probe runs ignore this field.
     */
    public boolean worldgen_turbo_max_approximation = false;

    public TranslucencySortingLevel translucency_sorting_level = TranslucencySortingLevel.SODIUM;

    public StatisticsLoggingLevel statistics_level = StatisticsLoggingLevel.NONE;

    // =====================================================================
    // Память и загрузка — порты FerriteCore и Ksyxis (оба MIT)
    // =====================================================================
    public boolean skip_spawn_chunks = true;

    public boolean compact_fast_map = false;

    // =====================================================================
    // Быстрый выход (порт FastQuit, MIT)
    // =====================================================================
    public boolean fast_exit = true;

    /** Тост «мир сохранён (время)» при завершении фонового сохранения. */
    public boolean fast_exit_toast = true;

    public int fast_exit_background_priority = 2;

    public boolean fast_exit_allow_multiple_worlds = true;

    public Boost boost = new Boost();

    public static class Boost {
        /** Главный выключатель всех boost-оптимизаций. */
        public boolean enabled = true;

        /** Максимум одновременных частиц. 0 = без лимита. */
        public int max_particles = 300;

        /** Не спавнить частицы дальше этого расстояния от камеры, блоки. 0 = выкл. */
        public double particle_distance = 48.0;

        /** Потолок отрисовки сущностей, блоки (игроки не обрезаются). 0 = ваниль. */
        public double entity_render_distance = 96.0;

        /** Дальность отрисовки блок-сущностей (сундуки, знаки...), блоки. 0 = ваниль. */
        public double block_entity_render_distance = 48.0;

        /** Тики между обновлениями анимаций текстур. 1 = ваниль, 2 = вдвое реже. */
        public int animation_interval = 2;

        /** Полностью отключить тени сущностей. */
        public boolean disable_entity_shadows = true;

        // --- Раздельные дистанции по категориям (0 = ваниль) ---
        /** Выпавшие предметы — отдельный, более жёсткий потолок (дроп-фермы). */
        public double item_entity_distance = 48.0;
        /** Стрелы/снаряды/жемчуг и пр. */
        public double projectile_distance = 64.0;

        // --- Никнеймы и лучи маяков (0 = ваниль) ---
        /** Не рисовать никнеймы дальше этого расстояния. */
        public int nametag_distance = 48;
        /** Не рисовать луч маяка дальше этого расстояния. */
        public int beacon_beam_distance = 96;

        // --- Dynamic FPS ---
        /** Лимит FPS, когда окно не в фокусе/свёрнуто. 0 = выкл. */
        public int unfocused_fps_limit = 20;

        // --- Частицы за спиной ---
        /** Не рисовать частицы, находящиеся за плоскостью камеры. */
        public boolean cull_particles_behind_camera = true;

        // --- LOS-куллинг: не рисовать то, что закрыто стенами ---
        /** Асинхронный line-of-sight: сущности/сундуки за полной стеной не рисуются. */
        public boolean los_culling = true;
        /** Ближе этого расстояния сущности не проверяем (нет поп-апа в бою). */
        public int los_min_distance = 16;
        /** То же для блок-сущностей (сундуки близко — тоже куллим). */
        public int los_be_min_distance = 4;
        /** Дальше этого расстояния не проверяем. */
        public int los_max_distance = 128;
        /** Период перепроверки видимости, мс. */
        public int los_refresh_ms = 300;

        private void validate() {
            requireRange("boost.max_particles", max_particles, 0, 2000);
            requireRange("boost.particle_distance", particle_distance, 0, 256);
            requireRange("boost.entity_render_distance", entity_render_distance, 0, 256);
            requireRange("boost.block_entity_render_distance", block_entity_render_distance, 0, 128);
            requireRange("boost.animation_interval", animation_interval, 1, 1000);
            requireRange("boost.nametag_distance", nametag_distance, 0, 256);
            requireRange("boost.beacon_beam_distance", beacon_beam_distance, 0, 256);
            requireRange("boost.unfocused_fps_limit", unfocused_fps_limit, 0, 60);
            requireRange("boost.item_entity_distance", item_entity_distance, 0, 256);
            requireRange("boost.projectile_distance", projectile_distance, 0, 256);
            requireRange("boost.los_min_distance", los_min_distance, 0, 256);
            requireRange("boost.los_be_min_distance", los_be_min_distance, 0, 256);
            requireRange("boost.los_max_distance", los_max_distance, 0, 256);
            if (los_min_distance > los_max_distance) {
                throw new IllegalArgumentException("boost.los_min_distance exceeds los_max_distance");
            }
            if (los_be_min_distance > los_max_distance) {
                throw new IllegalArgumentException("boost.los_be_min_distance exceeds los_max_distance");
            }
            requireRange("boost.los_refresh_ms", los_refresh_ms, 0, 60_000);
        }
    }

    private static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .setPrettyPrinting()
            .excludeFieldsWithModifiers(Modifier.PRIVATE)
            .create();

    // =====================================================================
    // FastUI — порт ImmediatelyFast (LGPL-3.0, RK_01/RaphiMC)
    // =====================================================================
    public boolean fast_ui = true;

    /** Батчинг HUD: группировка слоёв, отложенная отрисовка. */
    public boolean fast_ui_hud_batching = true;

    /** Кэширование getBuffer/getFontSet в рендере текста. */
    public boolean fast_ui_fast_text_lookup = true;

    /** Атлас глифов 256→2048 (меньше переключений текстур). */
    public boolean fast_ui_font_atlas_resizing = true;

    /** Атлас карт: до 1024 карт на одной текстуре. */
    public boolean fast_ui_map_atlas_generation = true;

    /** glBufferSubData вместо glBufferData при повторных загрузках. */
    public boolean fast_ui_fast_buffer_upload = true;

    /** Отладка: выводить стек-трейс при GL-ошибках. */
    public boolean fast_ui_debug_gl_errors = false;

    private HyperionConfig() {}

    public static HyperionConfig loadOrCreate() {
        var path = getConfigPath();
        if (Files.exists(path)) {
            try {
                var root = com.google.gson.JsonParser.parseString(Files.readString(path))
                        .getAsJsonObject();
                migrateLegacyUpscaling(root);
                var parsed = GSON.fromJson(root, HyperionConfig.class);
                if (parsed == null) {
                    throw new IllegalArgumentException("Config root must be a JSON object");
                }
                parsed.validate();
                WorldgenApproximation.setEnabledFromConfig(parsed.worldgen_noise_approximation);
                WorldgenApproximation.setUltraFromConfig(parsed.worldgen_ultra_approximation);
                WorldgenApproximation.setTurboFromConfig(parsed.worldgen_turbo_approximation);
                WorldgenApproximation.setTurboMaxFromConfig(parsed.worldgen_turbo_max_approximation);
                return parsed;
            } catch (IOException | RuntimeException e) {
                // Do not silently overwrite a malformed user file. Preserve it
                // beside the config and create a clean default afterwards.
                Hyperion.LOGGER.error("Could not parse or validate config; preserving the original", e);
                preserveInvalidConfig(path);
            }
        }
        HyperionConfig defaults = new HyperionConfig();
        defaults.save();
        WorldgenApproximation.setEnabledFromConfig(defaults.worldgen_noise_approximation);
        WorldgenApproximation.setUltraFromConfig(defaults.worldgen_ultra_approximation);
        WorldgenApproximation.setTurboFromConfig(defaults.worldgen_turbo_approximation);
        WorldgenApproximation.setTurboMaxFromConfig(defaults.worldgen_turbo_max_approximation);
        return defaults;
    }

    /**
     * One-time migration from the pre-1.7.2 config shape (separate
     * fsr1_enabled/fsr2_enabled toggles and per-mode scales) to the unified
     * upscaling_mode + shared scale. Runs only when the new key is absent;
     * legacy keys are ignored by Gson afterwards and dropped on next save.
     */
    private static void migrateLegacyUpscaling(com.google.gson.JsonObject root) {
        if (root.has("upscaling_mode")) {
            return;
        }
        boolean fsr2 = root.has("fsr2_enabled") && root.get("fsr2_enabled").getAsBoolean();
        boolean fsr1 = root.has("fsr1_enabled") && root.get("fsr1_enabled").getAsBoolean();
        if (fsr2) {
            root.addProperty("upscaling_mode", UpscalingMode.FSR2.name());
            if (root.has("fsr2_render_scale_percent")) {
                root.addProperty("upscale_render_scale_percent",
                        root.get("fsr2_render_scale_percent").getAsInt());
            }
        } else if (fsr1) {
            root.addProperty("upscaling_mode", UpscalingMode.FSR1.name());
            if (root.has("fsr1_render_scale_percent")) {
                root.addProperty("upscale_render_scale_percent",
                        root.get("fsr1_render_scale_percent").getAsInt());
            }
        } else {
            root.addProperty("upscaling_mode", UpscalingMode.OFF.name());
            if (root.has("fsr1_render_scale_percent")) {
                root.addProperty("upscale_render_scale_percent",
                        root.get("fsr1_render_scale_percent").getAsInt());
            }
        }
    }

    private static void preserveInvalidConfig(Path path) {
        try {
            Path backup = path.resolveSibling(path.getFileName() + ".invalid");
            int suffix = 0;
            while (Files.exists(backup)) {
                backup = path.resolveSibling(path.getFileName() + ".invalid-" + (++suffix));
            }
            Files.move(path, backup);
        } catch (IOException e) {
            Hyperion.LOGGER.warn("Could not preserve invalid config {}", path, e);
        }
    }

    /** Validates values which could otherwise cause huge allocations or bad loops. */
    public void validate() {
        if (boost == null) {
            boost = new Boost();
        }
        if (translucency_sorting_level == null) {
            translucency_sorting_level = TranslucencySortingLevel.SODIUM;
        }
        if (statistics_level == null) {
            statistics_level = StatisticsLoggingLevel.NONE;
        }
        if (upscaling_mode == null) {
            upscaling_mode = UpscalingMode.OFF;
        }
        requireRange("max_geometry_memory", max_geometry_memory, 256, 32_768);
        requireRange("region_keep_distance", region_keep_distance, 32, 257);
        requireRange("fast_exit_background_priority", fast_exit_background_priority, 0, 10);
        requireRange("upscale_render_scale_percent", upscale_render_scale_percent, 50, 100);
        requireRange("drs_min_scale_percent", drs_min_scale_percent, 10, 100);
        requireRange("drs_target_frame_ms", drs_target_ms, 1, 33);
        requireRange("fsr2_sharpness", fsr2_sharpness, 0.0, 1.0);
        boost.validate();
    }

    private static void requireRange(String name, long value, long min, long max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "]");
        }
    }

    private static void requireRange(String name, double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "]");
        }
    }

    public void save() {
        try {
            validate();
            ConfigFileStore.writeAtomically(getConfigPath(), GSON.toJson(this));
        } catch (IOException | RuntimeException e) {
            Hyperion.LOGGER.error("Failed to write config file", e);
        }
    }

    private static Path getConfigPath() {
        return FabricLoader.getInstance()
                .getConfigDir()
                .resolve("hyperion-config.json");
    }
}
