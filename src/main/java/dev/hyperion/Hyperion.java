package dev.hyperion;

import dev.hyperion.config.HyperionConfig;
import dev.hyperion.sodiumCompat.IrisCheck;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.Util;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Hyperion {
    public static final String MOD_VERSION;
    public static final Logger LOGGER = LoggerFactory.getLogger("Hyperion");
    public static boolean IS_COMPATIBLE = false;
    public static boolean IS_ENABLED = false;
    public static boolean IS_DEBUG = System.getProperty("hyperion.isDebug", "false").equals("TRUE");
    public static boolean SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER = true;
    public static boolean FORCE_DISABLE = false;

    public static HyperionConfig config = HyperionConfig.loadOrCreate();

    static {
        ModContainer mod = (ModContainer) FabricLoader.getInstance().getModContainer("hyperion").orElseThrow(NullPointerException::new);
        var version = mod.getMetadata().getVersion().getFriendlyString();
        var commit = mod.getMetadata().getCustomValue("commit").getAsString();
        MOD_VERSION = version+"-"+commit;
    }

    /**
     * Hyperion: детальный отчёт о возможностях GPU.
     * Вместо одного общего предупреждения логируем каждое требуемое
     * GL-расширение отдельно + имя драйвера/видеокарты, чтобы пользователь
     * точно видел, чего не хватает (обычно — старый драйвер или не-NVIDIA GPU).
     */
    public static void checkSystemIsCapable() {
        var cap = GL.getCapabilities();

        // Имя GPU и драйвера — сразу в лог
        String renderer = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
        String vendor = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VENDOR);
        String version = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VERSION);
        LOGGER.info("Hyperion: GPU renderer = {}, vendor = {}", renderer, vendor);
        LOGGER.info("Hyperion: OpenGL version = {}", version);

        boolean meshShader = cap.GL_NV_mesh_shader;
        boolean uboUnified = cap.GL_NV_uniform_buffer_unified_memory;
        boolean vbUnified = cap.GL_NV_vertex_buffer_unified_memory;
        boolean repFragment = cap.GL_NV_representative_fragment_test;
        boolean sparseBuffer = cap.GL_ARB_sparse_buffer;
        boolean bindlessIndirect = cap.GL_NV_bindless_multi_draw_indirect;

        boolean supported = meshShader && uboUnified && vbUnified
                && repFragment && sparseBuffer && bindlessIndirect;

        LOGGER.info("Hyperion capability report:");
        LOGGER.info("  [{}] GL_NV_mesh_shader                  — mesh shaders (генерация геометрии на GPU)", mark(meshShader));
        LOGGER.info("  [{}] GL_NV_uniform_buffer_unified_memory — GPU-адресация uniform-буферов", mark(uboUnified));
        LOGGER.info("  [{}] GL_NV_vertex_buffer_unified_memory  — GPU-адресация вершинных буферов", mark(vbUnified));
        LOGGER.info("  [{}] GL_NV_representative_fragment_test — GPU occlusion culling регионов", mark(repFragment));
        LOGGER.info("  [{}] GL_ARB_sparse_buffer               — sparse-буферы террейна", mark(sparseBuffer));
        LOGGER.info("  [{}] GL_NV_bindless_multi_draw_indirect — GPU-генерация draw-команд", mark(bindlessIndirect));

        IS_COMPATIBLE = supported;
        if (IS_COMPATIBLE) {
            LOGGER.info("All capabilities met — Enabling Hyperion");
        } else {
            LOGGER.warn("Hyperion disabled: missing extensions listed above. "
                    + "Нужна NVIDIA GPU архитектуры Turing (GTX 16xx / RTX 20xx) или новее со свежим драйвером.");
        }

        if (IS_COMPATIBLE && Util.getPlatform() == Util.OS.LINUX) {
            LOGGER.warn("Linux currently uses fallback terrain buffer due to driver inconsistencies, expect increase vram usage");
            SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER = false;
        }

        var boost = config.boost;
        LOGGER.info("Hyperion Boost (работает на любом GPU): enabled={}, particles<={}, particleDist={}b, "
                        + "entities<={}b items<={}b projectiles<={}b blockEntities<={}b, animInterval={}, shadows={}, "
                        + "los={} ({}..{}b), nametags<={}b beam<={}b bgFps={}",
                boost.enabled, boost.max_particles, boost.particle_distance,
                boost.entity_render_distance, boost.item_entity_distance, boost.projectile_distance,
                boost.block_entity_render_distance,
                boost.animation_interval, boost.disable_entity_shadows ? "off" : "on",
                boost.los_culling ? "on" : "off", boost.los_min_distance, boost.los_max_distance,
                boost.nametag_distance, boost.beacon_beam_distance, boost.unfocused_fps_limit);

        if (IrisCheck.IRIS_LOADED) {
            boolean shaders = IrisCheck.isShaderPackInUse();
            LOGGER.info("Iris: установлен, пакет шейдеров активен = {} → GPU-рендер {}",
                    shaders, shaders ? "отключён (террейн: Sodium+Iris)" : "включён");
        } else {
            LOGGER.info("Iris: не установлен");
        }

        LOGGER.info("Память/загрузка: дедупликация blockstate (FerriteCore-порт) = ON, "
                        + "compact_fast_map = {}, спавн-чанки (Ksyxis-порт) = {}",
                config.compact_fast_map, config.skip_spawn_chunks ? "не грузятся" : "грузятся (ваниль)");

        LOGGER.info("Быстрый выход (FastQuit-порт): {}, тосты = {}, приоритет фон. сохранения = {}; "
                        + "генерация чанков (Noisium-порт) = ON",
                config.fast_exit, config.fast_exit_toast, config.fast_exit_background_priority);

        IS_ENABLED = IS_COMPATIBLE;
    }

    private static String mark(boolean ok) {
        return ok ? " OK " : "MISS";
    }
}
