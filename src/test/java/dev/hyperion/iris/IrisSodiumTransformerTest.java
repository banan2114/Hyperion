package dev.hyperion.iris;

import io.github.douira.glsl_transformer.ast.node.Profile;
import io.github.douira.glsl_transformer.ast.node.Version;
import io.github.douira.glsl_transformer.ast.print.PrintType;
import io.github.douira.glsl_transformer.ast.query.RootSupplier;
import io.github.douira.glsl_transformer.ast.transform.JobParameters;
import io.github.douira.glsl_transformer.ast.transform.SingleASTTransformer;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.irisshaders.iris.gl.blending.AlphaTest;
import net.irisshaders.iris.pipeline.transform.Patch;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import net.irisshaders.iris.pipeline.transform.parameter.SodiumParameters;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumCoreTransformer;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumTransformer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the real Iris Sodium rewrites without starting a Minecraft pipeline. */
class IrisSodiumTransformerTest {
    private static final String FRAGMENT = """
            #version 330 core
            in vec4 color;
            out vec4 fragColor;
            void main() {
                fragColor = color;
            }
            """;

    private static final String CORE_VERTEX = """
            #version 330 core
            in vec3 vaPosition;
            in vec4 vaColor;
            in vec2 vaUV0;
            in vec3 vaNormal;
            in vec4 at_tangent;
            in vec4 mc_Entity;
            in vec4 mc_midTexCoord;
            uniform mat4 modelViewMatrix;
            uniform mat4 projectionMatrix;
            uniform vec3 chunkOffset;
            out vec4 color;
            void main() {
                vec4 position = vec4(vaPosition + chunkOffset, 1.0);
                gl_Position = projectionMatrix * modelViewMatrix * position;
                color = vaColor;
                vec2 uv = vaUV0;
                vec3 normal = vaNormal;
                vec4 tangent = at_tangent;
                float entity = mc_Entity.x;
                vec2 mid = mc_midTexCoord.xy;
            }
            """;

    private static final String COMPATIBILITY_VERTEX = """
            #version 120
            attribute vec4 mc_Entity;
            attribute vec4 mc_midTexCoord;
            attribute vec4 at_tangent;
            varying vec4 color;
            void main() {
                gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
                color = gl_Color;
                vec4 entity = mc_Entity;
                vec2 mid = mc_midTexCoord.xy;
                vec4 tangent = at_tangent;
            }
            """;

    private static SingleASTTransformer<JobParameters> newTransformer(Version lexerVersion) {
        SingleASTTransformer<JobParameters> transformer = new SingleASTTransformer<>();
        transformer.setRootSupplier(RootSupplier.PREFIX_UNORDERED_ED_EXACT);
        transformer.setPrintType(PrintType.INDENTED);
        transformer.setThrowParseErrors(true);
        transformer.getLexer().version = lexerVersion;
        return transformer;
    }

    private static SodiumParameters parameters() {
        SodiumParameters parameters = new SodiumParameters(
                Patch.SODIUM, new Object2ObjectOpenHashMap<>(), AlphaTest.ALWAYS);
        parameters.type = PatchShaderType.VERTEX;
        return parameters;
    }

    private static String patchCore(String source) {
        SingleASTTransformer<JobParameters> transformer = newTransformer(Version.GLSL33);
        SodiumParameters parameters = parameters();
        transformer.setTransformation((tree, root) -> root.indexBuildSession(
                () -> SodiumCoreTransformer.transform(transformer, tree, root, parameters)));
        return transformer.transform(source);
    }

    private static String patchCompatibility(String source) {
        SingleASTTransformer<JobParameters> transformer = newTransformer(Version.GLSL12);
        SodiumParameters parameters = parameters();
        transformer.setTransformation((tree, root) -> root.indexBuildSession(() -> {
            // TransformPatcher upgrades compatibility sources before applying
            // the Sodium transformer, whose injected helpers use GLSL 330.
            tree.getVersionStatement().version = Version.GLSL33;
            tree.getVersionStatement().profile = Profile.CORE;
            SodiumTransformer.transform(transformer, tree, root, parameters);
        }));
        return transformer.transform(source);
    }

    @Test
    void convertsActualIrisCoreSodiumOutput() {
        String patched = patchCore(CORE_VERTEX);
        assertTrue(patched.contains("void _vert_init()"), patched);
        assertTrue(patched.contains("u_RegionOffset"), patched);
        assertTrue(patched.contains("in uint mc_Entity"), patched);
        assertTrue(patched.contains("in vec2 mc_midTexCoord"), patched);

        MeshShaderConverter.Result result = assertDoesNotThrow(
                () -> MeshShaderConverter.convert(patched, FRAGMENT));
        assertTrue(result.body().contains("_vert_init();"), result.body());
        assertTrue(result.body().contains("u_RegionOffset"), result.body());
        assertTrue(result.body().contains("_get_draw_translation(_draw_id)"), result.body());
    }

    @Test
    void convertsActualIrisCompatibilitySodiumOutput() {
        String patched = patchCompatibility(COMPATIBILITY_VERTEX);
        assertTrue(patched.contains("void _vert_init()"), patched);
        assertTrue(patched.contains("u_RegionOffset"), patched);
        assertTrue(patched.contains("getVertexPosition()"), patched);
        assertTrue(patched.contains("in uint mc_Entity"), patched);
        assertTrue(patched.contains("in vec2 mc_midTexCoord"), patched);

        MeshShaderConverter.Result result = assertDoesNotThrow(
                () -> MeshShaderConverter.convert(patched, FRAGMENT));
        assertTrue(result.body().contains("_vert_init();"), result.body());
        assertTrue(result.body().contains("u_RegionOffset"), result.body());
        assertTrue(result.body().contains("getVertexPosition()"), result.body());
        assertTrue(result.body().contains("color[nvd_slot] = iris_vs_color;"), result.body());
    }
}
