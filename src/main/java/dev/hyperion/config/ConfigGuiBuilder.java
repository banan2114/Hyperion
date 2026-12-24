package dev.hyperion.config;

import com.google.common.collect.ImmutableList;
import dev.hyperion.Hyperion;
import dev.hyperion.sodiumCompat.HyperionOptionFlags;
import dev.hyperion.sodiumCompat.IrisCheck;
import dev.hyperion.worldgen.WorldgenApproximation;
import net.caffeinemc.mods.sodium.client.gui.options.*;
import net.caffeinemc.mods.sodium.client.gui.options.control.ControlValueFormatter;
import net.caffeinemc.mods.sodium.client.gui.options.control.CyclingControl;
import net.caffeinemc.mods.sodium.client.gui.options.control.SliderControl;
import net.caffeinemc.mods.sodium.client.gui.options.control.TickBoxControl;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;

public class ConfigGuiBuilder {
    private static final HyperionConfigStore store = new HyperionConfigStore();
    public static void addHyperionGui(List<OptionPage> pages) {
        List<OptionGroup> groups = new ArrayList<>();

        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.literal("Disable hyperion"))
                        .setTooltip(Component.literal("Used to disable hyperion (DOES NOT SAVE, WILL RE-ENABLE AFTER A RE-LAUNCH)"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding((opts, value) -> Hyperion.FORCE_DISABLE = value, opts -> Hyperion.FORCE_DISABLE)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).build());

        if (Hyperion.IS_COMPATIBLE && !Hyperion.IS_ENABLED && !Hyperion.FORCE_DISABLE
                && IrisCheck.IRIS_LOADED && !IrisCheck.isGpuRendererAllowed()) {
            groups.add(OptionGroup.createBuilder()
                    .add(OptionImpl.createBuilder(boolean.class, store)
                            .setName(Component.literal("GPU-рендер отключён: активны шейдеры Iris"))
                            .setTooltip(Component.literal("Пока включён пакет шейдеров, террейн рисует Sodium+Iris. Выключи шейдеры — Hyperion включится автоматически, без перезахода. Boost-оптимизации работают всегда."))
                            .setControl(TickBoxControl::new)
                            .setImpact(OptionImpact.VARIES)
                            .setBinding((opts, value) -> {}, opts -> false)
                            .setFlags()
                            .build()
                    ).build());
        }
        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.translatable("hyperion.options.region_keep_distance.name"))
                        .setTooltip(Component.translatable("hyperion.options.region_keep_distance.tooltip"))
                        .setControl(option ->
                                new SliderControl(option, 32, 257, 1,
                                        x->Component.literal(x==32||x<=Minecraft.getInstance().options.getEffectiveRenderDistance()?"Vanilla":(x==257?"Keep All":x+" chunks"))))
                        .setImpact(OptionImpact.VARIES)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setBinding((opts, value) -> opts.region_keep_distance = value, opts -> opts.region_keep_distance)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.enable_temporal_coherence.name"))
                        .setTooltip(Component.translatable("hyperion.options.enable_temporal_coherence.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.MEDIUM)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setBinding((opts, value) -> opts.enable_temporal_coherence = value, opts -> opts.enable_temporal_coherence)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.async_bfs.name"))
                        .setTooltip(Component.translatable("hyperion.options.async_bfs.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.HIGH)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setBinding((opts, value) -> opts.async_bfs = value, opts -> opts.async_bfs)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.automatic_memory_limit.name"))
                        .setTooltip(Component.translatable("hyperion.options.automatic_memory_limit.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setBinding((opts, value) -> opts.automatic_memory = value, opts -> opts.automatic_memory)
                        .setFlags()
                        .build())
                .add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.translatable("hyperion.options.max_gpu_memory.name"))
                        .setTooltip(Component.translatable("hyperion.options.max_gpu_memory.tooltip"))
                        .setControl(option -> new SliderControl(option, 2048, 32768, 512, ControlValueFormatter.translateVariable("hyperion.options.mb")))
                        .setImpact(OptionImpact.VARIES)
                        .setEnabled(() -> Hyperion.IS_ENABLED && !Hyperion.config.automatic_memory)
                        .setBinding((opts, value) -> opts.max_geometry_memory = value, opts -> opts.max_geometry_memory)
                        .setFlags(Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER?new OptionFlag[0]:new OptionFlag[]{OptionFlag.REQUIRES_RENDERER_RELOAD})
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.render_fog.name"))
                        .setTooltip(Component.translatable("hyperion.options.render_fog.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setBinding((opts, value) -> opts.render_fog = value, opts -> opts.render_fog)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.MEDIUM)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.use_sodium_vertex_format.name"))
                        .setTooltip(Component.translatable("hyperion.options.use_sodium_vertex_format.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setBinding((opts, value) -> opts.use_sodium_vertex_format = value, opts -> opts.use_sodium_vertex_format)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.LOW)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.cull_degenerate_triangles.name"))
                        .setTooltip(Component.translatable("hyperion.options.cull_degenerate_triangles.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setBinding((opts, value) -> opts.cull_degenerate_triangles = value, opts -> opts.cull_degenerate_triangles)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.MEDIUM)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.use_nv_fragment_shader_barycentric.name"))
                        .setTooltip(Component.translatable("hyperion.options.use_nv_fragment_shader_barycentric.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setBinding((opts, value) -> opts.use_nv_fragment_shader_barycentric = value, opts -> opts.use_nv_fragment_shader_barycentric)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.MEDIUM)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).add(OptionImpl.createBuilder(TranslucencySortingLevel.class, store)
                        .setName(Component.translatable("hyperion.options.translucency_sorting.name"))
                        .setTooltip(Component.translatable("hyperion.options.translucency_sorting.tooltip"))
                        .setControl(
                                opts -> new CyclingControl<>(
                                        opts,
                                        TranslucencySortingLevel.class,
                                        new Component[]{
                                                Component.translatable("hyperion.options.translucency_sorting.none"),
                                                Component.translatable("hyperion.options.translucency_sorting.sections"),
                                                Component.translatable("hyperion.options.translucency_sorting.quads"),
                                                Component.translatable("hyperion.options.translucency_sorting.sodium")
                                        }
                                )
                        )
                        .setBinding((opts, value) -> opts.translucency_sorting_level = value, opts -> opts.translucency_sorting_level)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.MEDIUM)
                        //Technically, only need to reload when going from NONE->SECTIONS
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .build()
                ).add(OptionImpl.createBuilder(StatisticsLoggingLevel.class, store)
                        .setName(Component.translatable("hyperion.options.statistics_level.name"))
                        .setTooltip(Component.translatable("hyperion.options.statistics_level.tooltip"))
                        .setControl(
                                opts -> new CyclingControl<>(
                                        opts,
                                        StatisticsLoggingLevel.class,
                                        new Component[]{
                                                Component.translatable("hyperion.options.statistics_level.none"),
                                                Component.translatable("hyperion.options.statistics_level.frustum"),
                                                Component.translatable("hyperion.options.statistics_level.regions"),
                                                Component.translatable("hyperion.options.statistics_level.sections"),
                                                Component.translatable("hyperion.options.statistics_level.quads"),
                                                Component.translatable("hyperion.options.statistics_level.cull")
                                        }
                                )
                        )
                        .setBinding((opts, value) -> opts.statistics_level = value, opts -> opts.statistics_level)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.LOW)
                        .setFlags(HyperionOptionFlags.REQUIRES_SHADER_RELOAD)
                        .build()
                )
                .build());
        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(UpscalingMode.class, store)
                        .setName(Component.translatable("hyperion.options.upscaling_mode.name"))
                        .setTooltip(Component.translatable("hyperion.options.upscaling_mode.tooltip"))
                        .setControl(
                                opts -> new CyclingControl<>(
                                        opts,
                                        UpscalingMode.class,
                                        new Component[]{
                                                Component.translatable("hyperion.options.upscaling_mode.off"),
                                                Component.translatable("hyperion.options.upscaling_mode.fsr1"),
                                                Component.translatable("hyperion.options.upscaling_mode.fsr2")
                                        }
                                )
                        )
                        .setBinding((opts, value) -> opts.upscaling_mode = value, opts -> opts.upscaling_mode)
                        .setEnabled(() -> Hyperion.IS_ENABLED)
                        .setImpact(OptionImpact.HIGH)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.translatable("hyperion.options.upscale_render_scale.name"))
                        .setTooltip(Component.translatable("hyperion.options.upscale_render_scale.tooltip"))
                        .setControl(option -> new SliderControl(option, 50, 100, 5,
                                value -> Component.literal(value + "%")))
                        .setImpact(OptionImpact.HIGH)
                        .setEnabled(() -> Hyperion.IS_ENABLED
                                && Hyperion.config.upscaling_mode != UpscalingMode.OFF)
                        .setBinding((opts, value) -> opts.upscale_render_scale_percent = value,
                                opts -> opts.upscale_render_scale_percent)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.translatable("hyperion.options.fsr2_sharpness.name"))
                        .setTooltip(Component.translatable("hyperion.options.fsr2_sharpness.tooltip"))
                        .setControl(option -> new SliderControl(option, 0, 100, 5,
                                value -> Component.literal(value + "%")))
                        .setImpact(OptionImpact.HIGH)
                        .setEnabled(() -> Hyperion.IS_ENABLED
                                && Hyperion.config.upscaling_mode == UpscalingMode.FSR2)
                        .setBinding((opts, value) -> opts.fsr2_sharpness = value / 100.0f,
                                opts -> Math.round(opts.fsr2_sharpness * 100.0f))
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.drs_enabled.name"))
                        .setTooltip(Component.translatable("hyperion.options.drs_enabled.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.HIGH)
                        .setEnabled(() -> Hyperion.IS_ENABLED
                                && Hyperion.config.upscaling_mode != UpscalingMode.OFF)
                        .setBinding((opts, value) -> opts.drs_enabled = value,
                                opts -> opts.drs_enabled)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.translatable("hyperion.options.drs_min_scale.name"))
                        .setTooltip(Component.translatable("hyperion.options.drs_min_scale.tooltip"))
                        .setControl(option -> new SliderControl(option, 50, 100, 5,
                                value -> Component.literal(value + "%")))
                        .setImpact(OptionImpact.HIGH)
                        .setEnabled(() -> Hyperion.IS_ENABLED
                                && Hyperion.config.upscaling_mode != UpscalingMode.OFF
                                && Hyperion.config.drs_enabled)
                        .setBinding((opts, value) -> opts.drs_min_scale_percent = value,
                                opts -> opts.drs_min_scale_percent)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.translatable("hyperion.options.drs_target_frame.name"))
                        .setTooltip(Component.translatable("hyperion.options.drs_target_frame.tooltip"))
                        .setControl(option -> new SliderControl(option, 8, 25, 1,
                                value -> Component.literal(value + " ms")))
                        .setImpact(OptionImpact.HIGH)
                        .setEnabled(() -> Hyperion.IS_ENABLED
                                && Hyperion.config.upscaling_mode != UpscalingMode.OFF
                                && Hyperion.config.drs_enabled)
                        .setBinding((opts, value) -> opts.drs_target_ms = value,
                                opts -> opts.drs_target_ms)
                        .setFlags()
                        .build()
                ).build());
        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.info_overlay_enabled.name"))
                        .setTooltip(Component.translatable("hyperion.options.info_overlay_enabled.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setBinding((opts, value) -> opts.info_overlay_enabled = value,
                                opts -> opts.info_overlay_enabled)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.title_stats_enabled.name"))
                        .setTooltip(Component.translatable("hyperion.options.title_stats_enabled.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setBinding((opts, value) -> opts.title_stats_enabled = value,
                                opts -> opts.title_stats_enabled)
                        .setFlags()
                        .build()
                ).build());
        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.literal("Frame Boost (все оптимизации)"))
                        .setTooltip(Component.literal("Бюджет частиц, отсечение дальних сущностей и блок-сущностей, троттлинг анимаций, отключение теней. Работает на любом GPU."))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding((opts, value) -> opts.boost.enabled = value, opts -> opts.boost.enabled)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.literal("Max particles"))
                        .setTooltip(Component.literal("Максимум одновременных частиц (0 = без лимита). Помогает на фермах, в дождь и при взрывах."))
                        .setControl(option -> new SliderControl(option, 0, 2000, 50,
                                x -> Component.literal(x == 0 ? "Unlimited" : String.valueOf(x))))
                        .setImpact(OptionImpact.HIGH)
                        .setBinding((opts, value) -> opts.boost.max_particles = value, opts -> opts.boost.max_particles)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.literal("Entity distance (blocks)"))
                        .setTooltip(Component.literal("Сущности дальше этого расстояния не рисуются (0 = ваниль). Игроки не затрагиваются."))
                        .setControl(option -> new SliderControl(option, 0, 256, 8,
                                x -> Component.literal(x == 0 ? "Vanilla" : x + " blocks")))
                        .setImpact(OptionImpact.HIGH)
                        .setBinding((opts, value) -> opts.boost.entity_render_distance = value,
                                opts -> (int) opts.boost.entity_render_distance)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.literal("Block entity distance (blocks)"))
                        .setTooltip(Component.literal("Сундуки/знаки/маяки дальше этого расстояния не рисуются (0 = ваниль). Больший эффект на складах."))
                        .setControl(option -> new SliderControl(option, 0, 128, 4,
                                x -> Component.literal(x == 0 ? "Vanilla" : x + " blocks")))
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding((opts, value) -> opts.boost.block_entity_render_distance = value,
                                opts -> (int) opts.boost.block_entity_render_distance)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.literal("Disable entity shadows"))
                        .setTooltip(Component.literal("Полностью отключить тени сущностей — заметный прирост на фермах и в деревнях."))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding((opts, value) -> opts.boost.disable_entity_shadows = value, opts -> opts.boost.disable_entity_shadows)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.literal("LOS culling (за стенами)"))
                        .setTooltip(Component.literal("Не рисует сущности и сундуки, закрытые полной стеной. Асинхронно, без лагов. Игроков не куллит."))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding((opts, value) -> opts.boost.los_culling = value, opts -> opts.boost.los_culling)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.literal("Item drop distance (blocks)"))
                        .setTooltip(Component.literal("Дальность отрисовки выпавших предметов (0 = ваниль). Дроп-фермы и большие сражения."))
                        .setControl(option -> new SliderControl(option, 0, 256, 8,
                                x -> Component.literal(x == 0 ? "Vanilla" : x + " blocks")))
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding((opts, value) -> opts.boost.item_entity_distance = value,
                                opts -> (int) opts.boost.item_entity_distance)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.literal("Projectile distance (blocks)"))
                        .setTooltip(Component.literal("Дальность отрисовки стрел, жемчуга и прочих снарядов (0 = ваниль)."))
                        .setControl(option -> new SliderControl(option, 0, 256, 8,
                                x -> Component.literal(x == 0 ? "Vanilla" : x + " blocks")))
                        .setImpact(OptionImpact.LOW)
                        .setBinding((opts, value) -> opts.boost.projectile_distance = value,
                                opts -> (int) opts.boost.projectile_distance)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(int.class, store)
                        .setName(Component.literal("FPS в фоне (Alt-Tab)"))
                        .setTooltip(Component.literal("Лимит FPS, когда окно не в фокусе или свёрнуто (0 = выкл). Экономит CPU/GPU."))
                        .setControl(option -> new SliderControl(option, 0, 60, 5,
                                x -> Component.literal(x == 0 ? "Off" : x + " FPS")))
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding((opts, value) -> opts.boost.unfocused_fps_limit = value,
                                opts -> opts.boost.unfocused_fps_limit)
                        .setFlags()
                        .build()
                ).build());

        groups.add(OptionGroup.createBuilder()
                .add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.worldgen_noise_approximation.name"))
                        .setTooltip(Component.translatable("hyperion.options.worldgen_noise_approximation.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setBinding((opts, value) -> {
                            opts.worldgen_noise_approximation = value;
                            WorldgenApproximation.setEnabledFromConfig(value);
                        }, opts -> opts.worldgen_noise_approximation)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.worldgen_ultra_approximation.name"))
                        .setTooltip(Component.translatable("hyperion.options.worldgen_ultra_approximation.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setBinding((opts, value) -> {
                            opts.worldgen_ultra_approximation = value;
                            WorldgenApproximation.setUltraFromConfig(value);
                        }, opts -> opts.worldgen_ultra_approximation)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.worldgen_turbo_approximation.name"))
                        .setTooltip(Component.translatable("hyperion.options.worldgen_turbo_approximation.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setBinding((opts, value) -> {
                            opts.worldgen_turbo_approximation = value;
                            WorldgenApproximation.setTurboFromConfig(value);
                        }, opts -> opts.worldgen_turbo_approximation)
                        .setFlags()
                        .build()
                ).add(OptionImpl.createBuilder(boolean.class, store)
                        .setName(Component.translatable("hyperion.options.worldgen_turbo_max_approximation.name"))
                        .setTooltip(Component.translatable("hyperion.options.worldgen_turbo_max_approximation.tooltip"))
                        .setControl(TickBoxControl::new)
                        .setImpact(OptionImpact.VARIES)
                        .setBinding((opts, value) -> {
                            opts.worldgen_turbo_max_approximation = value;
                            WorldgenApproximation.setTurboMaxFromConfig(value);
                        }, opts -> opts.worldgen_turbo_max_approximation)
                        .setFlags()
                        .build()
                ).build());

        // Страница добавляется всегда: boost-опции полезны даже без NVIDIA GPU
        // (опции рендера при этом просто сереют через setEnabled).
        pages.add(new OptionPage(Component.translatable("hyperion.options.pages.hyperion"), ImmutableList.copyOf(groups)));
    }
}
