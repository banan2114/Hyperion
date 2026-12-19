package dev.hyperion.iris;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeshShaderConverterTest {
    private static final String FRAGMENT = """
            #version 330 core
            out vec4 color;
            void main() {
                color = vec4(1.0);
            }
            """;

    /**
     * A compact representation of the declarations and initialization order
     * emitted by Iris 1.8.8's Sodium transformer.  In particular, mc_Entity and
     * mc_midTexCoord are raw inputs used by generated global initializers.
     */
    private static final String IRIS_PATCHED_VERTEX = """
            #version 330 core
            in uvec2 a_Position;
            in uvec2 a_TexCoord;
            in vec4 a_Color;
            in uvec4 a_LightAndData;
            in vec4 iris_Normal;
            in uint mc_Entity;
            in vec2 mc_midTexCoord;
            uniform mat4 iris_ProjectionMatrix;
            uniform mat4 iris_ModelViewMatrix;
            uniform vec3 u_RegionOffset;
            vec3 _vert_position;
            vec2 _vert_tex_diffuse_coord;
            vec2 _vert_tex_light_coord;
            vec4 _vert_color;
            uint _draw_id;
            vec3 irs_Normal;
            float iris_Entity = float(int(mc_Entity >> 1u) - 1);
            vec2 iris_MidTex = mc_midTexCoord * (1.0 / 32768.0);
            void _vert_init() {
                _vert_position = vec3(a_Position);
                _vert_tex_diffuse_coord = vec2(a_TexCoord);
                _vert_tex_light_coord = vec2(a_LightAndData.xy);
                _vert_color = a_Color;
                irs_Normal = iris_Normal.xyz;
                _draw_id = a_LightAndData[3];
            }
            vec3 _get_draw_translation(uint pos) {
                return vec3(pos);
            }
            void main() {
                _vert_init();
                vec3 translated = _vert_position + u_RegionOffset + _get_draw_translation(_draw_id);
                gl_Position = iris_ProjectionMatrix * iris_ModelViewMatrix * vec4(translated, 1.0);
            }
            """;

    @Test
    void preservesIrisInitializationAndTranslation() {
        MeshShaderConverter.Result result = assertDoesNotThrow(
                () -> MeshShaderConverter.convert(IRIS_PATCHED_VERTEX, FRAGMENT));

        String body = result.body();
        int init = body.indexOf("_vert_init();");
        int entity = body.indexOf("iris_Entity =");
        int midTex = body.indexOf("iris_MidTex =");
        assertTrue(init >= 0, body);
        assertTrue(entity > init, body);
        assertTrue(midTex > init, body);
        assertTrue(body.contains("_vert_position + u_RegionOffset + _get_draw_translation(_draw_id)"), body);
        assertTrue(body.contains("_vert_position = vec3(a_Position);"), body);
        assertFalse(body.contains("_draw_id = 0u"), body);
        assertTrue(body.contains("a_Position = nvd_raw_position;"), body);
        assertTrue(body.contains("a_LightAndData = nvd_raw_light;"), body);
        assertTrue(body.contains("mc_Entity = nvd_attr_mc_Entity;"), body);
        assertTrue(body.contains("mc_midTexCoord = nvd_attr_mc_midTexCoord;"), body);
    }

    @Test
    void rejectsReferencedUnknownAttribute() {
        String vertex = IRIS_PATCHED_VERTEX
                .replace("in vec2 mc_midTexCoord;", "in vec2 mc_midTexCoord;\nin vec4 mystery;")
                .replace("vec3 translated =", "vec4 mysteryValue = mystery;\n                vec3 translated =");

        UnsupportedPackException error = assertThrows(UnsupportedPackException.class,
                () -> MeshShaderConverter.convert(vertex, FRAGMENT));
        assertTrue(error.getMessage().contains("mystery"), error.getMessage());
    }

    @Test
    void ignoresUnreferencedUnknownAttribute() {
        String vertex = IRIS_PATCHED_VERTEX.replace(
                "in vec2 mc_midTexCoord;", "in vec2 mc_midTexCoord;\nin vec4 unusedMystery;");

        assertDoesNotThrow(() -> MeshShaderConverter.convert(vertex, FRAGMENT));
    }

    @Test
    void rejectsMismatchedKnownAttributeType() {
        String vertex = IRIS_PATCHED_VERTEX.replace("in uint mc_Entity;", "in vec4 mc_Entity;");

        UnsupportedPackException error = assertThrows(UnsupportedPackException.class,
                () -> MeshShaderConverter.convert(vertex, FRAGMENT));
        assertTrue(error.getMessage().contains("mc_Entity"), error.getMessage());
        assertTrue(error.getMessage().contains("incompatible"), error.getMessage());
    }

    @Test
    void rejectsKnownAttributeTypeMismatchInsteadOfInventingComponents() {
        String vertex = IRIS_PATCHED_VERTEX.replace("in vec4 iris_Normal;", "in vec3 iris_Normal;");

        UnsupportedPackException error = assertThrows(UnsupportedPackException.class,
                () -> MeshShaderConverter.convert(vertex, FRAGMENT));
        assertTrue(error.getMessage().contains("iris_Normal"), error.getMessage());
        assertTrue(error.getMessage().contains("incompatible"), error.getMessage());
    }

    @Test
    void rejectsUnknownAttributeUsedByGlobalInitializer() {
        String vertex = IRIS_PATCHED_VERTEX
                .replace("in vec2 mc_midTexCoord;", "in vec2 mc_midTexCoord;\nin vec4 mystery;")
                .replace("float iris_Entity =", "float mysteryValue = mystery.x;\n            float iris_Entity =");

        UnsupportedPackException error = assertThrows(UnsupportedPackException.class,
                () -> MeshShaderConverter.convert(vertex, FRAGMENT));
        assertTrue(error.getMessage().contains("mystery"), error.getMessage());
    }

    @Test
    void keepsVersionSensitiveKeywordsOutOfReservedIdentifierRenaming() {
        String vertex = """
                #version 400 core
                sample in float unused;
                void _vert_init() {
                }
                void main() {
                    _vert_init();
                }
                """;

        MeshShaderConverter.Result result = assertDoesNotThrow(
                () -> MeshShaderConverter.convert(vertex, FRAGMENT));
        assertFalse(result.body().contains("iris_renamed_sample"), result.body());
    }

    @Test
    void rejectsMissingVertInitCallEvenWithoutHoistedInitializers() {
        String vertex = """
                #version 330 core
                void _vert_init() {
                }
                void main() {
                }
                """;

        UnsupportedPackException error = assertThrows(UnsupportedPackException.class,
                () -> MeshShaderConverter.convert(vertex, FRAGMENT));
        assertTrue(error.getMessage().contains("_vert_init"), error.getMessage());
    }
}
