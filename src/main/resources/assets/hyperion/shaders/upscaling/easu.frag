#version 400 core
#extension GL_ARB_shading_language_packing : require

// AMD FidelityFX Super Resolution 1.0 EASU, 32-bit GLSL path.
// The two FFX headers are inserted here by Fsr1ShaderSource.
#define A_GPU 1
#define A_GLSL 1
#define A_SKIP_EXT 1
#define FSR_EASU_F 1

uniform sampler2D hyperionInput;
uniform vec2 hyperionInputSize;
uniform vec2 hyperionOutputSize;
layout(location = 0) out vec4 hyperionOutput;

// FFX_A_HEADER

AF4 FsrEasuRF(AF2 p) { return textureGather(hyperionInput, p, 0); }
AF4 FsrEasuGF(AF2 p) { return textureGather(hyperionInput, p, 1); }
AF4 FsrEasuBF(AF2 p) { return textureGather(hyperionInput, p, 2); }

// FFX_FSR1_HEADER

void main() {
    uvec4 con0;
    uvec4 con1;
    uvec4 con2;
    uvec4 con3;
    FsrEasuCon(con0, con1, con2, con3,
            hyperionInputSize.x, hyperionInputSize.y,
            hyperionInputSize.x, hyperionInputSize.y,
            hyperionOutputSize.x, hyperionOutputSize.y);

    AF3 color;
    FsrEasuF(color, uvec2(gl_FragCoord.xy), con0, con1, con2, con3);
    // EASU filters RGB only. Preserve the source alpha at the corresponding
    // normalized position instead of making cleared/transparent pixels opaque.
    float alpha = texture(hyperionInput, gl_FragCoord.xy / hyperionOutputSize).a;
    hyperionOutput = vec4(color, alpha);
}
