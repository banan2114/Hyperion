package dev.hyperion.upscaling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Fsr1ShaderSourceTest {
    @Test
    void bundledEasuSourceIsComplete() {
        String fragment = Fsr1ShaderSource.fragment();
        assertTrue(fragment.startsWith("#version 400 core\n#extension GL_ARB_shading_language_packing : require"));
        assertTrue(fragment.contains("void FsrEasuF("));
        assertTrue(fragment.contains("void FsrEasuCon("));
        assertTrue(fragment.contains("textureGather(hyperionInput"));
        assertFalse(fragment.contains("// FFX_A_HEADER"));
        assertFalse(fragment.contains("// FFX_FSR1_HEADER"));
    }

    @Test
    void fullscreenVertexShaderIsPresent() {
        assertTrue(Fsr1ShaderSource.vertex().contains("gl_VertexID"));
    }
}
