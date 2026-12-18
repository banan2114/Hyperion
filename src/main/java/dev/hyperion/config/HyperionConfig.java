package dev.hyperion.config;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.hyperion.Hyperion;
import net.fabricmc.loader.api.FabricLoader;

import java.io.FileReader;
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

    public TranslucencySortingLevel translucency_sorting_level = TranslucencySortingLevel.SODIUM;

    public StatisticsLoggingLevel statistics_level = StatisticsLoggingLevel.NONE;

    // =====================================================================
    // Память и загрузка — порты FerriteCore и Ksyxis (оба MIT)
    // =====================================================================
    /**
     * Не грузить спавн-чанки при входе в мир (порт Ksyxis): быстрее загрузка,
     * меньше RAM и фоновых тиков. Фермы у спавна перестают тикать —
     * включай их через /forceload. Требует нового входа в мир.
     */
    public boolean skip_spawn_chunks = true;

    /**
     * Компактные карты состояний блоков (порт FerriteCore): ещё меньше памяти
     * ценой небольшой скорости. По умолчанию false — как в оригинале.
     * Дедупликация blockstate включена всегда (пока не стоит настоящий
     * FerriteCore).
     */
    public boolean compact_fast_map = false;

    // =====================================================================
    // Быстрый выход (порт FastQuit, MIT)
    // =====================================================================
    /**
     * Мгновенный выход из одиночного мира: клиент возвращается на титульный
     * экран сразу, а мир сохраняется в фоне. При закрытии игры сохранение
     * дожидается полностью. Автоматически выключается при установленном
     * настоящем FastQuit.
     */
    public boolean fast_exit = true;

    /** Тост «мир сохранён (время)» при завершении фонового сохранения. */
    public boolean fast_exit_toast = true;

    /**
     * Приоритет потока фонового сохранения (1..10, 0 — не менять).
     * Меньше = меньше влияние на FPS во время сохранения, но дольше ждать.
     */
    public int fast_exit_background_priority = 2;

    /**
     * Разрешить загрузку нового мира, пока предыдущий ещё сохраняется.
     * Некоторые моды конфликтуют с двумя одновременными серверами —
     * тогда принудительно false.
     */
    public boolean fast_exit_allow_multiple_worlds = true;

    // =====================================================================
    // Hyperion Boost — оптимизации «всё в одном», работают на ЛЮБОМ GPU
    // (даже если GPU-рендер Hyperion недоступен). Перенесены из MoreFPS.
    // =====================================================================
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
    /**
     * Мастер-флаг: батчинг immediate-рендера (GUI/HUD, текст, сущности,
     * карты). false = весь пакет dev.hyperion.ui отключён.
     */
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
            try (FileReader reader = new FileReader(path.toFile())) {
                var parsed = GSON.fromJson(reader, HyperionConfig.class);
                if (parsed == null) {
                    throw new IllegalArgumentException("Config root must be a JSON object");
                }
                parsed.validate();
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
        return defaults;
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
        requireRange("max_geometry_memory", max_geometry_memory, 256, 32_768);
        requireRange("region_keep_distance", region_keep_distance, 32, 257);
        requireRange("fast_exit_background_priority", fast_exit_background_priority, 0, 10);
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
