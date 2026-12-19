package dev.hyperion;

import dev.hyperion.sodiumCompat.IrisCheck;
import net.minecraft.Util;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

/** Client-only GPU capability detection and renderer diagnostics. */
public final class HyperionClient {
    private HyperionClient() {
    }

    /**
     * Hyperion: детальный отчёт о возможностях GPU.
     * Вместо одного общего предупреждения логируем каждый требуемый
     * GL-расширение отдельно + имя драйвера/видеокарты, чтобы пользователь
     * точно видел, чего не хватает (обычно — старый драйвер или не-NVIDIA GPU).
     */
    public static void checkSystemIsCapable() {
        var cap = GL.getCapabilities();

        // Имя GPU и драйвера — сразу в лог
        String renderer = GL11.glGetString(GL11.GL_RENDERER);
        String vendor = GL11.glGetString(GL11.GL_VENDOR);
        String version = GL11.glGetString(GL11.GL_VERSION);
        Hyperion.LOGGER.info("Hyperion: GPU renderer = {}, vendor = {}", renderer, vendor);
        Hyperion.LOGGER.info("Hyperion: OpenGL version = {}", version);

        boolean meshShader = cap.GL_NV_mesh_shader;
        boolean uboUnified = cap.GL_NV_uniform_buffer_unified_memory;
        boolean vbUnified = cap.GL_NV_vertex_buffer_unified_memory;
        boolean repFragment = cap.GL_NV_representative_fragment_test;
        boolean sparseBuffer = cap.GL_ARB_sparse_buffer;
        boolean bindlessIndirect = cap.GL_NV_bindless_multi_draw_indirect;

        boolean supported = meshShader && uboUnified && vbUnified
                && repFragment && sparseBuffer && bindlessIndirect;

        Hyperion.LOGGER.info("Hyperion capability report:");
        Hyperion.LOGGER.info("  [{}] GL_NV_mesh_shader                  — mesh shaders (генерация геометрии на GPU)", mark(meshShader));
        Hyperion.LOGGER.info("  [{}] GL_NV_uniform_buffer_unified_memory — GPU-адресация uniform-буферов", mark(uboUnified));
        Hyperion.LOGGER.info("  [{}] GL_NV_vertex_buffer_unified_memory  — GPU-адресация вершинных буферов", mark(vbUnified));
        Hyperion.LOGGER.info("  [{}] GL_NV_representative_fragment_test — GPU occlusion culling регионов", mark(repFragment));
        Hyperion.LOGGER.info("  [{}] GL_ARB_sparse_buffer               — sparse-буферы террейна", mark(sparseBuffer));
        Hyperion.LOGGER.info("  [{}] GL_NV_bindless_multi_draw_indirect — GPU-генерация draw-команд", mark(bindlessIndirect));

        Hyperion.IS_COMPATIBLE = supported;
        if (Hyperion.IS_COMPATIBLE) {
            Hyperion.LOGGER.info("All capabilities met — Enabling Hyperion");
        } else {
            Hyperion.LOGGER.warn("Hyperion disabled: missing extensions listed above. "
                    + "Нужна NVIDIA GPU архитектуры Turing (GTX 16xx / RTX 20xx) или новее со свежим драйвером.");
        }

        if (Hyperion.IS_COMPATIBLE && Util.getPlatform() == Util.OS.LINUX) {
            Hyperion.LOGGER.warn("Linux currently uses fallback terrain buffer due to driver inconsistencies, expect increase vram usage");
            Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER = false;
        }

        var boost = Hyperion.config.boost;
        Hyperion.LOGGER.info("Hyperion Boost (работает на любом GPU): enabled={}, particles<={}, particleDist={}b, "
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
            Hyperion.LOGGER.info("Iris: установлен, пакет шейдеров активен = {} → GPU-рендер {}",
                    shaders, shaders ? "отключён (террейн: Sodium+Iris)" : "включён");
        } else {
            Hyperion.LOGGER.info("Iris: не установлен");
        }

        Hyperion.LOGGER.info("Память/загрузка: дедупликация blockstate (FerriteCore-порт) = ON, "
                        + "compact_fast_map = {}, спавн-чанки (Ksyxis-порт) = {}",
                Hyperion.config.compact_fast_map, Hyperion.config.skip_spawn_chunks ? "не грузятся" : "грузятся (ваниль)");

        Hyperion.LOGGER.info("Быстрый выход (FastQuit-порт): {}, тосты = {}, приоритет фон. сохранения = {}; "
                        + "генерация чанков (Noisium-порт) = ON",
                Hyperion.config.fast_exit, Hyperion.config.fast_exit_toast, Hyperion.config.fast_exit_background_priority);

        Hyperion.IS_ENABLED = Hyperion.IS_COMPATIBLE;
    }

    private static String mark(boolean ok) {
        return ok ? " OK " : "MISS";
    }
}
