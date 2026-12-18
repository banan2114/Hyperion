package dev.hyperion.sodiumCompat;

import dev.hyperion.Hyperion;
import dev.hyperion.config.StatisticsLoggingLevel;
import dev.hyperion.config.TranslucencySortingLevel;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderConstants;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderParser;
import net.minecraft.resources.ResourceLocation;
import java.util.function.Consumer;

public class ShaderLoader {
    public static String parse(ResourceLocation path) {
        return parse(path, shaderConstants -> {});
    }

    public static String parse(ResourceLocation path, Consumer<ShaderConstants.Builder> constantBuilder) {
        var builder = ShaderConstants.builder();
        if (Hyperion.IS_DEBUG) {
            builder.add("DEBUG");
        }

        for (int i = 1; i <= Hyperion.config.statistics_level.ordinal(); i++) {
            builder.add("STATISTICS_"+StatisticsLoggingLevel.values()[i].name());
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
