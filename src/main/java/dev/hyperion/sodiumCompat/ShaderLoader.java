package dev.hyperion.sodiumCompat;

import dev.hyperion.Hyperion;
import dev.hyperion.config.StatisticsLoggingLevel;
import dev.hyperion.config.TranslucencySortingLevel;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderConstants;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderParser;
import net.minecraft.resources.ResourceLocation;
import java.util.function.Consumer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class ShaderLoader {
    private static final StatisticsLoggingLevel[] STATISTICS_LEVELS = StatisticsLoggingLevel.values();
    private static final ConcurrentMap<CacheKey, String> PARSED_SOURCES = new ConcurrentHashMap<>();

    private record CacheKey(
            ResourceLocation path,
            int statisticsLevel,
            int translucencySortingLevel,
            int textureMaxScale,
            boolean debug,
            boolean renderFog,
            boolean sodiumVertexFormat,
            boolean cullDegenerateTriangles,
            boolean barycentric,
            boolean performanceProfiler
    ) {}

    public static String parse(ResourceLocation path) {
        boolean performanceProfiler = RenderPerformanceProfiler.isEnabled();
        int statisticsLevel = performanceProfiler
                ? StatisticsLoggingLevel.CULL.ordinal()
                : Hyperion.config.statistics_level.ordinal();
        CacheKey key = new CacheKey(
                path,
                statisticsLevel,
                Hyperion.config.translucency_sorting_level.ordinal(),
                HyperionCompactChunkVertex.TEXTURE_MAX_VALUE,
                Hyperion.IS_DEBUG,
                Hyperion.config.render_fog,
                Hyperion.config.use_sodium_vertex_format,
                Hyperion.config.cull_degenerate_triangles,
                Hyperion.config.use_nv_fragment_shader_barycentric,
                performanceProfiler
        );
        String cached = PARSED_SOURCES.get(key);
        if (cached != null) {
            return cached;
        }
        String parsed = parseUncached(path, shaderConstants -> {});
        String existing = PARSED_SOURCES.putIfAbsent(key, parsed);
        return existing == null ? parsed : existing;
    }

    public static String parse(ResourceLocation path, Consumer<ShaderConstants.Builder> constantBuilder) {
        return parseUncached(path, constantBuilder);
    }

    public static void clearCache() {
        PARSED_SOURCES.clear();
    }

    private static String parseUncached(ResourceLocation path, Consumer<ShaderConstants.Builder> constantBuilder) {
        int statisticsLevel = RenderPerformanceProfiler.isEnabled()
                ? StatisticsLoggingLevel.CULL.ordinal()
                : Hyperion.config.statistics_level.ordinal();
        var builder = ShaderConstants.builder();
        if (Hyperion.IS_DEBUG) {
            builder.add("DEBUG");
        }
        if (RenderPerformanceProfiler.isEnabled()) {
            builder.add("PERFORMANCE_PROFILER");
        }

        for (int i = 1; i <= statisticsLevel; i++) {
            builder.add("STATISTICS_" + STATISTICS_LEVELS[i].name());
        }


        if (Hyperion.config.translucency_sorting_level.ordinal() >= TranslucencySortingLevel.SECTIONS.ordinal()) {
            builder.add("TRANSLUCENCY_SORTING_SECTIONS");
        }
        if (Hyperion.config.translucency_sorting_level == TranslucencySortingLevel.QUADS) {
            builder.add("TRANSLUCENCY_SORTING_QUADS");
        }
        if (Hyperion.config.translucency_sorting_level == TranslucencySortingLevel.SODIUM) {
            builder.add("TRANSLUCENCY_SORTING_SODIUM");
        }

        if (Hyperion.config.render_fog) {
            builder.add("RENDER_FOG");
        }

        if (Hyperion.config.use_sodium_vertex_format) {
            builder.add("USE_SODIUM_VERTEX_FORMAT");
        }
        if (Hyperion.config.cull_degenerate_triangles) {
            builder.add("CULL_DEGENERATE_TRIANGLES");
        }
        if (Hyperion.config.use_nv_fragment_shader_barycentric) {
            builder.add("USE_NV_FRAGMENT_SHADER_BARYCENTRIC");
        }

        builder.add("TEXTURE_MAX_SCALE", String.valueOf(HyperionCompactChunkVertex.TEXTURE_MAX_VALUE));
        constantBuilder.accept(builder);

        return ShaderParser.parseShader("#import <"+path.getNamespace()+":"+path.getPath()+">", builder.build());
    }
}
