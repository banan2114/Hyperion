package dev.hyperion.upscaling;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the FSR2 shader assembly against constructs that strict desktop
 * GL compilers (notably NVIDIA's, from the 1.6.10 hardware log) reject:
 * the samplerless/load-formatted extension directives, Vulkan-style
 * separate texture types, the bitfieldInsert overload clash, and image
 * declarations without an explicit format.
 */
class Fsr2ShaderSourceTest {
    private static final List<Supplier<String>> PASSES = List.of(
            Fsr2ShaderSource::spd,
            Fsr2ShaderSource::reconstruct,
            Fsr2ShaderSource::depthClip,
            Fsr2ShaderSource::lock,
            Fsr2ShaderSource::accumulate,
            Fsr2ShaderSource::rcas);

    private static final Pattern UAV_DEFINE =
            Pattern.compile("#define\\s+FSR2_BIND_UAV_\\w+\\s+(\\d+)");

    private static final List<String> IMAGE_FORMATS = List.of(
            "rgba16f", "rgba8", "r32f", "r16f", "rg16f", "rg32f", "r32ui", "r8", "rg8", "rgba32f");

    @Test
    void assembledPassesAvoidRejectedConstructs() {
        for (Supplier<String> pass : PASSES) {
            String source = pass.get();
            assertTrue(source.contains("#version 430"), "missing #version 430");
            assertFalse(source.contains("#include"), "unresolved include remains");
            assertFalse(source.contains("GL_EXT_samplerless_texture_functions"),
                    "NVIDIA rejects enabling GL_EXT_samplerless_texture_functions");
            assertFalse(source.contains("GL_EXT_shader_image_load_formatted"),
                    "load-formatted extension must not be required");
            assertFalse(source.contains("GL_GOOGLE_include_directive"));
            assertFalse(source.contains("uniform texture2D"), "separate texture type remains");
            assertFalse(source.contains("uniform utexture2D"), "separate texture type remains");
            assertFalse(source.contains("uniform sampler s_"), "bare sampler type remains");
            assertFalse(source.contains("s_LinearClamp"), "sampler constructor remains");
            assertFalse(source.contains("s_PointClamp"), "sampler constructor remains");
            assertFalse(source.contains("FfxUInt32 bitfieldInsert(FfxUInt32 src"),
                    "bitfieldInsert overload clash remains");
            assertFalse(source.contains("FfxUInt32 bitfieldExtract(FfxUInt32 src"),
                    "bitfieldExtract overload clash remains");
            for (String line : source.split("\n")) {
                if (line.contains("uniform image2D") || line.contains("uniform uimage2D")) {
                    assertTrue(IMAGE_FORMATS.stream().anyMatch(line::contains),
                            "image declaration without format: " + line.strip());
                }
            }
            Matcher uav = UAV_DEFINE.matcher(source);
            while (uav.find()) {
                int binding = Integer.parseInt(uav.group(1));
                assertTrue(binding <= 7,
                        "image binding " + binding + " exceeds GL_MAX_IMAGE_UNITS of 8 "
                                + "in Minecraft's OpenGL 3.2 context (NVIDIA C3012)");
            }
        }
    }

    @Test
    void jitteredMotionVectorCancellationIsCompiledIn() {
        // Our MVs come from jittered matrices; without the active subtraction
        // the (prevJitter - curJitter) offset stays in every vector and the
        // image visibly shakes. The accessor definition alone is not enough:
        // the call site must survive assembly. Accumulate is exempt: with
        // low-resolution motion vectors it never binds the input MV texture
        // and reads the already-corrected dilated vectors instead.
        String call = "fUvMotionVector -= MotionVectorJitterCancellation();";
        assertTrue(Fsr2ShaderSource.reconstruct().contains(call),
                "reconstruct pass lost the jitter-cancellation call");
        assertTrue(Fsr2ShaderSource.depthClip().contains(call),
                "depth-clip pass lost the jitter-cancellation call");
    }

    @Test
    void hotPathOptimizationsAreCompiledIn() {
        // History reprojection uses the approximate Lanczos polynomial
        // (type 2) instead of the reference sin-based form, and the
        // define is emitted for the GLSL compiler (the Java preprocessor
        // alone does not emit tracked defines).
        String accumulate = Fsr2ShaderSource.accumulate();
        assertTrue(accumulate.contains("#define FFX_FSR2_OPTION_REPROJECT_USE_LANCZOS_TYPE 2"),
                "reproject Lanczos type define missing from accumulate output");
        assertTrue(accumulate.contains("#define FFX_FSR2_THREAD_GROUP_WIDTH 16"),
                "accumulate workgroup width define missing");
        assertTrue(accumulate.contains("#define FFX_FSR2_THREAD_GROUP_HEIGHT 8"),
                "accumulate workgroup height define missing");
        // No-locks fast path: lock reprojection, finalization and the
        // per-pixel new-locks zeroing are compiled out (the lock pass
        // never runs, so no locks exist to process).
        assertFalse(accumulate.contains("lockState = ReprojectHistoryLockStatus"),
                "lock reprojection should be compiled out");
        assertFalse(accumulate.contains("FinalizeLockStatus(params, fLockStatus"),
                "lock finalization should be compiled out");
        assertFalse(accumulate.contains("StoreNewLocks(iPxHrPos, 0)"),
                "per-pixel new-locks store should be compiled out");
        assertFalse(accumulate.contains("GetShadingChangeLuma(params.iPxHrPos"),
                "shading-change luma should be compiled out");

        // Depth-clip: the 3x3 reactive-mask similarity loop is dead with
        // zero mask textures bound, and workgroups are 16x16.
        String depthClip = Fsr2ShaderSource.depthClip();
        assertTrue(depthClip.contains("#define FFX_FSR2_THREAD_GROUP_WIDTH 16"),
                "depthclip workgroup width define missing");
        assertFalse(depthClip.contains("fColorSamples[9]"),
                "reactive-mask similarity loop should be compiled out");

        // Reconstruct: lock-input luma feeds only the skipped lock pass.
        String reconstruct = Fsr2ShaderSource.reconstruct();
        assertTrue(reconstruct.contains("#define FFX_FSR2_THREAD_GROUP_WIDTH 16"),
                "reconstruct workgroup width define missing");
        assertFalse(reconstruct.contains("ComputeLockInputLuma(iPxLrPos)"),
                "lock-input luma compute should be compiled out");

        String motion = Fsr2ShaderSource.motionReprojectionCompute();
        assertTrue(motion.contains("local_size_x = 16"),
                "motion pass should dispatch 16x16 workgroups");
    }

    @Test
    void motionReprojectionShaderUsesCombinedSampler() {
        String source = Fsr2ShaderSource.motionReprojectionCompute();
        assertTrue(source.contains("uniform sampler2D depthSource"));
        assertFalse(source.contains("uniform texture2D"));
        assertFalse(source.contains("isfinite"));
    }
}
