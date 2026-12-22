package dev.hyperion.upscaling;

import com.mojang.blaze3d.platform.GlStateManager;
import dev.hyperion.gl.shader.Shader;
import dev.hyperion.Hyperion;
import dev.hyperion.gl.shader.ShaderType;
import org.lwjgl.opengl.ARBOcclusionQuery;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GL44C;
import org.lwjgl.system.MemoryUtil;
import org.joml.Matrix4fc;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * AMD FidelityFX FSR 2.2 temporal upscaler for desktop OpenGL, driven as a
 * straight port of the upstream dispatch sequence (SPD luminance pyramid,
 * reconstruct/dilate, depth clip, lock, accumulate, RCAS). Motion vectors are
 * produced by a camera-reprojection pass (see {@link Fsr2ShaderSource}); the
 * final RCAS output is copied 1:1 into the caller's bound target.
 *
 * <p>Resources mirror the upstream internal set: render-resolution textures
 * are allocated at the display size (the upstream "max render size") and the
 * per-frame render size only changes dispatch dimensions and constants.
 * Ping-pong pairs follow the upstream frame-parity selection.
 */
public final class Fsr2Pass implements AutoCloseable {
    // GL sized internal formats (GL30 core enums, spelled out to avoid
    // depending on which LWJGL version class carries each constant).
    private static final int FMT_R8 = 0x8229;
    private static final int FMT_RG8 = 0x822B;
    private static final int FMT_R16F = 0x822D;
    private static final int FMT_R32F = 0x822E;
    private static final int FMT_RG16F = 0x822F;
    private static final int FMT_RG32F = 0x8230;
    private static final int FMT_RGBA16F = 0x881A;
    private static final int FMT_RGBA8 = 0x8058;
    private static final int FMT_R32UI = 0x8236;
    private static final int FMT_R16_SNORM = 0x8F98;
    private static final int MAX_IMAGE_UNITS = 0x8F38;
    private static final int IMAGE_BINDING_NAME = 0x8F3A;
    private static final int IMAGE_BINDING_LEVEL = 0x8F3B;
    private static final int IMAGE_BINDING_ACCESS = 0x8F3E;
    private static final int IMAGE_BINDING_FORMAT = 0x906E;
    private static final int SAMPLER_BINDING = 0x8919;
    private static final int MAX_TEXTURE_IMAGE_UNITS = 0x8872;
    private static final int MAX_UNIFORM_BUFFER_BINDINGS = 0x8A2F;
    private static final int UNPACK_ALIGNMENT = 0x0CF5;
    private static final int UNPACK_ROW_LENGTH = 0x0CF2;
    private static final int UNPACK_SKIP_PIXELS = 0x0CF4;
    private static final int UNPACK_SKIP_ROWS = 0x0CF3;
    private static final int UNPACK_SKIP_IMAGES = 0x806D;
    private static final int UNPACK_IMAGE_HEIGHT = 0x806E;
    private static final int UNPACK_LSB_FIRST = 0x0CF1;
    private static final int UNPACK_SWAP_BYTES = 0x0CF0;
    private static final int ACCESS_READ_WRITE = 0x88BA;
    private static final int ACCESS_WRITE_ONLY = 0x88B9;
    private static final int SAVED_UNITS = 24;
    // Highest texture/sampler, image and UBO units this pass chain ever
    // binds (accumulate SRV 12, image 6, UBO 6). The snapshot only saves
    // and restores these ranges: querying every unit the context exposes
    // costs ~100 synchronous glGet calls per frame, which measurably
    // tanks the frame rate (1.6.23 hardware: 605 native -> 423 fps FSR2).
    private static final int SAVED_TEXTURE_UNITS = 13;
    private static final int SAVED_IMAGE_UNITS = 8;
    private static final int SAVED_UBO_UNITS = 7;
    private static final int CLAMP_TO_EDGE = 0x812F;
    private static final int UBO_TARGET = 0x8A11; // GL_UNIFORM_BUFFER (GL 3.1)
    private static final int UBO_BINDING = 0x8A28; // GL_UNIFORM_BUFFER_BINDING (GL 3.1)
    private static final long NO_TEXTURE = 0L;

    private Shader spdProgram;
    private Shader reconstructProgram;
    private Shader depthClipProgram;
    private Shader lockProgram;
    private Shader accumulateProgram;
    private Shader rcasProgram;
    private Shader motionProgram;
    private Shader copyProgram;
    private int copyVertexArray;
    private int copyInputLocation = -1;
    private boolean programsReady;

    private int pointSampler;
    private int linearSampler;
    private int cbFsr2;
    private int cbSpd;
    private int cbRcas;
    private int cbMotion;

    private int preparedInputColor;
    private int reconstructedPrevDepth;
    private int dilatedMotionVectors1;
    private int dilatedMotionVectors2;
    private int dilatedDepth;
    private int lockStatus1;
    private int lockStatus2;
    private int lockInputLuma;
    private int newLocks;
    private int internalUpscaled1;
    private int internalUpscaled2;
    private int sceneLuminance;
    private int sceneLuminanceLevels;
    private int lumaHistory1;
    private int lumaHistory2;
    private int spdAtomic;
    private int dilatedReactiveMasks;
    private int lanczosLut;
    private int maximumBiasLut;
    private int defaultReactivity;
    private int defaultExposure;
    private int autoExposure;
    private int motionVectors;
    private int upscaledOutput;
    private boolean texturesReady;
    private boolean firstFrameChecked;
    private int allocatedWidth;
    private int allocatedHeight;

    // Upstream context state (ffx_fsr2.cpp / ffxFsr2GetConstants).
    private boolean firstExecution = true;
    private boolean pendingReset = true;
    private int resourceFrame;
    private int cbFrameIndex;
    private float previousFramePreExposure;
    private float jitterPhaseCountState;
    // Previous dispatch's jitter (pixels), for the motion-vector jitter
    // cancellation term (prev - cur) / renderSize — upstream ffx_fsr2.cpp.
    private float previousJitterX;
    private float previousJitterY;

    // Per-pass timing: async GL_TIME_ELAPSED query ring (4 frames deep) plus
    // whole-call CPU time, logged every 240 frames while FSR2 runs. Sections:
    // 0 motion, 1 spd, 2 reconstruct, 3 depthclip, 4 lock, 5 accumulate,
    // 6 rcas, 7 copy. Inactive without GL_ARB_timer_query.
    private static final int TIMER_SECTIONS = 8;
    private static final int TIMER_SLOTS = 4;
    private static final String[] TIMER_SECTION_NAMES = {
            "motion", "spd", "reconstruct", "depthclip", "lock", "accumulate", "rcas", "copy"};
    private int[] timerQueries;
    private boolean timerQueriesReady;
    private int timerSlot;
    private IntBuffer timerScratch;
    private final long[] gpuNanos = new long[TIMER_SECTIONS];
    private final int[] gpuCounts = new int[TIMER_SECTIONS];
    private long cpuNanosTotal;
    private long snapNanosTotal;
    private long constNanosTotal;
    private int timingFrames;

    private final ByteBuffer fsr2Constants = directByteBuffer(128);
    private final ByteBuffer spdConstants = directByteBuffer(32);
    private final ByteBuffer rcasConstants = directByteBuffer(16);
    private final ByteBuffer motionConstants = directByteBuffer(144);

    /** Creates (or recreates, after a display-size change) all GL resources. */
    public void initialize(int displayWidth, int displayHeight) {
        if (displayWidth <= 0 || displayHeight <= 0) {
            throw new IllegalArgumentException("FSR2 display size must be positive");
        }
        if (texturesReady && allocatedWidth == displayWidth && allocatedHeight == displayHeight) {
            return;
        }
        GlSnapshot snapshot = GlSnapshot.capture();
        try {
            if (!programsReady) {
                compilePrograms();
                programsReady = true;
            }
            deleteTextures();
            allocatedWidth = displayWidth;
            allocatedHeight = displayHeight;
            createTextures(displayWidth, displayHeight);
            drainGlErrors("FSR2 texture creation");
            texturesReady = true;
            firstExecution = true;
            pendingReset = true;
            resourceFrame = 0;
            cbFrameIndex = 0;
            firstFrameChecked = false;
            previousFramePreExposure = 0.0f;
            jitterPhaseCountState = 0.0f;
            previousJitterX = 0.0f;
            previousJitterY = 0.0f;
        } finally {
            snapshot.restore();
        }
    }

    private void compilePrograms() {
        try {
            compileProgramsInner();
        } catch (RuntimeException e) {
            // Do not leak partially created programs/samplers/buffers
            // when a later compile or link step fails.
            deleteCompiledPrograms();
            throw e;
        }
    }

    private void compileProgramsInner() {
        spdProgram = compileCompute(Fsr2ShaderSource.spd());
        reconstructProgram = compileCompute(Fsr2ShaderSource.reconstruct());
        depthClipProgram = compileCompute(Fsr2ShaderSource.depthClip());
        lockProgram = compileCompute(Fsr2ShaderSource.lock());
        accumulateProgram = compileCompute(Fsr2ShaderSource.accumulate());
        rcasProgram = compileCompute(Fsr2ShaderSource.rcas());
        motionProgram = compileCompute(Fsr2ShaderSource.motionReprojectionCompute());
        copyProgram = Shader.make()
                .addSource(ShaderType.VERTEX, Fsr2ShaderSource.fullscreenVertex())
                .addSource(ShaderType.FRAGMENT, Fsr2ShaderSource.copyFragment())
                .compile();
        if (copyProgram.getId() == 0) {
            throw new IllegalStateException("FSR2 copy program creation returned object 0");
        }
        copyVertexArray = GL30C.glGenVertexArrays();
        if (copyVertexArray == 0) {
            throw new IllegalStateException("FSR2 copy vertex array creation returned object 0");
        }
        copyInputLocation = GL20C.glGetUniformLocation(copyProgram.getId(), "hyperionInput");
        if (copyInputLocation < 0) {
            throw new IllegalStateException("FSR2 copy shader uniform was not found");
        }
        pointSampler = createSampler(GL11.GL_NEAREST);
        linearSampler = createSampler(GL11.GL_LINEAR);
        cbFsr2 = createUniformBuffer(128);
        cbSpd = createUniformBuffer(32);
        cbRcas = createUniformBuffer(16);
        cbMotion = createUniformBuffer(144);
    }

    private static Shader compileCompute(String source) {
        Shader shader = Shader.make().addSource(ShaderType.COMPUTE, source).compile();
        if (shader.getId() == 0) {
            throw new IllegalStateException("FSR2 compute program creation returned object 0");
        }
        return shader;
    }

    private void deleteCompiledPrograms() {
        if (spdProgram != null) spdProgram.delete();
        if (reconstructProgram != null) reconstructProgram.delete();
        if (depthClipProgram != null) depthClipProgram.delete();
        if (lockProgram != null) lockProgram.delete();
        if (accumulateProgram != null) accumulateProgram.delete();
        if (rcasProgram != null) rcasProgram.delete();
        if (motionProgram != null) motionProgram.delete();
        if (copyProgram != null) copyProgram.delete();
        spdProgram = reconstructProgram = depthClipProgram = lockProgram = null;
        accumulateProgram = rcasProgram = motionProgram = copyProgram = null;
        copyInputLocation = -1;
        if (copyVertexArray != 0) {
            GL30C.glDeleteVertexArrays(copyVertexArray);
            copyVertexArray = 0;
        }
        if (pointSampler != 0) {
            GL33C.glDeleteSamplers(pointSampler);
            pointSampler = 0;
        }
        if (linearSampler != 0) {
            GL33C.glDeleteSamplers(linearSampler);
            linearSampler = 0;
        }
        if (cbFsr2 != 0) GL15C.glDeleteBuffers(cbFsr2);
        if (timerQueriesReady && timerQueries != null) {
            ARBOcclusionQuery.glDeleteQueriesARB(IntBuffer.wrap(timerQueries));
        }
        timerQueries = null;
        timerQueriesReady = false;
        timerSlot = 0;
        if (timerScratch != null) {
            MemoryUtil.memFree(timerScratch);
            timerScratch = null;
        }
        if (cbSpd != 0) GL15C.glDeleteBuffers(cbSpd);
        if (cbRcas != 0) GL15C.glDeleteBuffers(cbRcas);
        if (cbMotion != 0) GL15C.glDeleteBuffers(cbMotion);
        cbFsr2 = cbSpd = cbRcas = cbMotion = 0;
        programsReady = false;
    }

    /** Drains and logs pending GL errors (once per initialize / first frame). */
    private static void drainGlErrors(String context) {
        int error;
        int count = 0;
        while ((error = GL11C.glGetError()) != GL11C.GL_NO_ERROR) {
            if (count < 8) {
                Hyperion.LOGGER.warn("[Hyperion FSR2] GL error 0x{} during {}",
                        Integer.toHexString(error), context);
            }
            count++;
        }
        if (count > 8) {
            Hyperion.LOGGER.warn("[Hyperion FSR2] ... and {} more GL errors during {}",
                    count - 8, context);
        }
    }

    /**
     * First-frame tracing: logs each pass boundary and drains pending GL
     * errors, so a native fault mid-frame is pinpointed to the exact pass
     * in latest.log instead of leaving a bare JVM fatal error.
     */
    private void tracePass(String stage) {
        if (firstExecution) {
            Hyperion.LOGGER.info("[Hyperion FSR2] first frame: {}", stage);
            drainGlErrors("first FSR2 frame at " + stage);
        }
    }

    private void ensureTimerQueries() {
        if (timerQueries != null || timerQueriesReady) {
            return;
        }
        timerQueries = new int[TIMER_SLOTS * TIMER_SECTIONS];
        try {
            if (!GL.getCapabilities().GL_ARB_timer_query) {
                return;
            }
            timerScratch = MemoryUtil.memAllocInt(Math.max(1, timerQueries.length));
            // ARB entry points: Minecraft's GL 3.2 context does not export
            // the core 3.3 names (GL33C calls silently yielded no objects,
            // which the 1.7.3 hardware log showed as "Query object not
            // found" spam and zero timings).
            ARBOcclusionQuery.glGenQueriesARB(timerScratch);
            timerScratch.rewind();
            timerScratch.get(timerQueries);
            if (timerQueries[0] == 0) {
                return;
            }
            timerQueriesReady = true;
            // Prime every object once: polling a never-begun query makes
            // NVIDIA report "Query object not found" on the first frames.
            for (int q : timerQueries) {
                ARBOcclusionQuery.glBeginQueryARB(GL33C.GL_TIME_ELAPSED, q);
                ARBOcclusionQuery.glEndQueryARB(GL33C.GL_TIME_ELAPSED);
            }
        } catch (RuntimeException | LinkageError e) {
            timerQueriesReady = false;
        }
    }

    private void pollTimers() {
        if (!timerQueriesReady) {
            return;
        }
        // Timing is diagnostic-only: any failure disables it silently
        // instead of failing the frame (the 1.7.2 scratch-position bug
        // latched FSR2 off entirely - never again).
        try {
            int base = timerSlot * TIMER_SECTIONS;
            for (int s = 0; s < TIMER_SECTIONS; s++) {
                int query = timerQueries[base + s];
                timerScratch.position(0);
                ARBOcclusionQuery.glGetQueryObjectuivARB(query, GL33C.GL_QUERY_RESULT_AVAILABLE, timerScratch);
                if (timerScratch.get(0) != 0) {
                    timerScratch.position(0);
                    ARBOcclusionQuery.glGetQueryObjectuivARB(query, GL33C.GL_QUERY_RESULT, timerScratch);
                    gpuNanos[s] += Integer.toUnsignedLong(timerScratch.get(0));
                    gpuCounts[s]++;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            timerQueriesReady = false;
        }
    }

    private void beginTimer(int section) {
        if (!timerQueriesReady) {
            return;
        }
        try {
            ARBOcclusionQuery.glBeginQueryARB(GL33C.GL_TIME_ELAPSED,
                    timerQueries[timerSlot * TIMER_SECTIONS + section]);
        } catch (RuntimeException | LinkageError e) {
            timerQueriesReady = false;
        }
    }

    private void endTimer(int section) {
        if (!timerQueriesReady) {
            return;
        }
        try {
            ARBOcclusionQuery.glEndQueryARB(GL33C.GL_TIME_ELAPSED);
        } catch (RuntimeException | LinkageError e) {
            timerQueriesReady = false;
        }
    }

    private void logTimings() {
        StringBuilder sb = new StringBuilder("FSR2 timing avg over ")
                .append(timingFrames).append(" frames:");
        long gpuSumUs = 0;
        for (int s = 0; s < TIMER_SECTIONS; s++) {
            long avgUs = gpuCounts[s] > 0 ? gpuNanos[s] / gpuCounts[s] / 1000 : -1;
            if (avgUs >= 0) {
                gpuSumUs += avgUs;
            }
            sb.append(' ').append(TIMER_SECTION_NAMES[s]).append('=').append(avgUs).append("us");
        }
        int frames = Math.max(1, timingFrames);
        sb.append(" | gpuSum=").append(gpuSumUs).append("us cpu=")
                .append(cpuNanosTotal / frames / 1000).append("us snap=")
                .append(snapNanosTotal / frames / 1000).append("us const=")
                .append(constNanosTotal / frames / 1000).append("us");
        Hyperion.LOGGER.info(sb.toString());
        cpuNanosTotal = 0;
        snapNanosTotal = 0;
        constNanosTotal = 0;
        timingFrames = 0;
        java.util.Arrays.fill(gpuNanos, 0L);
        java.util.Arrays.fill(gpuCounts, 0);
    }

    private static int createSampler(int filter) {
        int sampler = GL33C.glGenSamplers();
        if (sampler == 0) {
            throw new IllegalStateException("FSR2 sampler creation returned object 0");
        }
        GL33C.glSamplerParameteri(sampler, GL11.GL_TEXTURE_WRAP_S, CLAMP_TO_EDGE);
        GL33C.glSamplerParameteri(sampler, GL11.GL_TEXTURE_WRAP_T, CLAMP_TO_EDGE);
        GL33C.glSamplerParameteri(sampler, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL33C.glSamplerParameteri(sampler, GL11.GL_TEXTURE_MAG_FILTER, filter);
        return sampler;
    }

    private static int createUniformBuffer(int size) {
        int buffer = GL15C.glGenBuffers();
        if (buffer == 0) {
            throw new IllegalStateException("FSR2 uniform buffer creation returned object 0");
        }
        GL15C.glBindBuffer(UBO_TARGET, buffer);
        GL15C.glBufferData(UBO_TARGET, size, GL15C.GL_DYNAMIC_DRAW);
        return buffer;
    }

    private void createTextures(int width, int height) {
        int halfW = Math.max(1, width / 2);
        int halfH = Math.max(1, height / 2);
        sceneLuminanceLevels = 1 + (31 - Integer.numberOfLeadingZeros(Math.min(halfW, halfH)));

        preparedInputColor = createTexture(FMT_RGBA16F, width, height, 1);
        reconstructedPrevDepth = createTexture(FMT_R32UI, width, height, 1);
        // Upstream steady state: the lock pass rewrites this to 0x3f800000
        // (float 1.0 bits) every frame; pre-fill so frame zero matches.
        clearTexture(reconstructedPrevDepth, GL30C.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT,
                IntBuffer.wrap(new int[] {0x3f800000}));
        dilatedMotionVectors1 = createTexture(FMT_RG16F, width, height, 1);
        dilatedMotionVectors2 = createTexture(FMT_RG16F, width, height, 1);
        dilatedDepth = createTexture(FMT_R32F, width, height, 1);
        lockStatus1 = createTexture(FMT_RG16F, width, height, 1);
        lockStatus2 = createTexture(FMT_RG16F, width, height, 1);
        lockInputLuma = createTexture(FMT_R16F, width, height, 1);
        newLocks = createTexture(FMT_R8, width, height, 1);
        internalUpscaled1 = createTexture(FMT_RGBA16F, width, height, 1);
        internalUpscaled2 = createTexture(FMT_RGBA16F, width, height, 1);
        sceneLuminance = createTexture(FMT_R16F, halfW, halfH, sceneLuminanceLevels);
        // Luma history is a packed UNORM snapshot in the upstream resource
        // set; the declared image formats match.
        lumaHistory1 = createTexture(FMT_RGBA8, width, height, 1);
        lumaHistory2 = createTexture(FMT_RGBA8, width, height, 1);
        spdAtomic = createTexture(FMT_R32UI, 1, 1, 1);
        dilatedReactiveMasks = createTexture(FMT_RG8, width, height, 1);
        motionVectors = createTexture(FMT_RG32F, width, height, 1);
        upscaledOutput = createTexture(FMT_RGBA16F, width, height, 1);

        lanczosLut = createTexture(FMT_R16_SNORM, 128, 1, 1);
        uploadShorts(lanczosLut, 128, 1, lanczosWeights());
        maximumBiasLut = createTexture(FMT_R16_SNORM, 16, 16, 1);
        uploadShorts(maximumBiasLut, 16, 16, maximumBiasWeights());

        defaultReactivity = createTexture(FMT_R8, 1, 1, 1);
        uploadBytes(defaultReactivity, 1, 1, new byte[] {0});
        defaultExposure = createTexture(FMT_RG32F, 1, 1, 1);
        uploadFloats(defaultExposure, 1, 1, new float[] {0.0f, 0.0f});
        autoExposure = createTexture(FMT_RG32F, 1, 1, 1);
    }

    private static int createTexture(int internalFormat, int width, int height, int levels) {
        int texture = GL11.glGenTextures();
        if (texture == 0) {
            throw new IllegalStateException("FSR2 texture creation returned object 0");
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL42C.glTexStorage2D(GL11.GL_TEXTURE_2D, levels, internalFormat, width, height);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, CLAMP_TO_EDGE);
        return texture;
    }

    // LWJGL resolves heap buffers to address 0 for raw-pointer GL calls
    // (glClearTexImage data, glTexSubImage2D pixel data), which crashes
    // strict drivers with an access violation in native code. Always
    // hand these helpers' GL calls direct buffers; copies are freed
    // right after the call.
    // Pixel-store state is global and leftovers from Minecraft/Sodium
    // texture uploads (UNPACK_ROW_LENGTH, skips, alignment) make
    // glTexSubImage2D read with a foreign stride - straight past the
    // end of our small LUT buffers, which crashed the NVIDIA driver
    // with an access violation. Pin the state for every upload;
    // GlSnapshot saves/restores the original values around the frame.
    private static void resetPixelStore() {
        GL11.glPixelStorei(UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(UNPACK_SKIP_IMAGES, 0);
        GL11.glPixelStorei(UNPACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(UNPACK_LSB_FIRST, 0);
        GL11.glPixelStorei(UNPACK_SWAP_BYTES, 0);
    }

    private static void uploadShorts(int texture, int width, int height, short[] data) {
        ShortBuffer direct = MemoryUtil.memAllocShort(data.length);
        direct.put(data).flip();
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            resetPixelStore();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height,
                    GL11.GL_RED, GL11.GL_SHORT, direct);
        } finally {
            MemoryUtil.memFree(direct);
        }
    }

    private static void uploadBytes(int texture, int width, int height, byte[] data) {
        ByteBuffer direct = MemoryUtil.memAlloc(data.length);
        direct.put(data).flip();
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            resetPixelStore();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height,
                    GL11.GL_RED, GL11.GL_UNSIGNED_BYTE, direct);
        } finally {
            MemoryUtil.memFree(direct);
        }
    }

    private static void uploadFloats(int texture, int width, int height, float[] data) {
        FloatBuffer direct = MemoryUtil.memAllocFloat(data.length);
        direct.put(data).flip();
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            resetPixelStore();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height,
                    GL30C.GL_RG, GL11.GL_FLOAT, direct);
        } finally {
            MemoryUtil.memFree(direct);
        }
    }

    private static void clearTexture(int texture, int format, int type, java.nio.Buffer data) {
        // glClearTexImage has typed overloads per buffer kind in LWJGL.
        if (data instanceof FloatBuffer floats) {
            FloatBuffer direct = MemoryUtil.memAllocFloat(floats.remaining());
            direct.put(floats.duplicate()).flip();
            try {
                GL44C.glClearTexImage(texture, 0, format, type, direct);
            } finally {
                MemoryUtil.memFree(direct);
            }
        } else if (data instanceof IntBuffer ints) {
            IntBuffer direct = MemoryUtil.memAllocInt(ints.remaining());
            direct.put(ints.duplicate()).flip();
            try {
                GL44C.glClearTexImage(texture, 0, format, type, direct);
            } finally {
                MemoryUtil.memFree(direct);
            }
        } else {
            throw new IllegalArgumentException("Unsupported clear buffer");
        }
    }

    private static void clearFloatTexture(int texture, int format, float... values) {
        clearTexture(texture, format, GL11.GL_FLOAT, FloatBuffer.wrap(values));
    }

    private void deleteTextures() {
        int[] textures = {
                preparedInputColor, reconstructedPrevDepth, dilatedMotionVectors1,
                dilatedMotionVectors2, dilatedDepth, lockStatus1, lockStatus2,
                lockInputLuma, newLocks, internalUpscaled1, internalUpscaled2,
                sceneLuminance, lumaHistory1, lumaHistory2, spdAtomic,
                dilatedReactiveMasks, lanczosLut, maximumBiasLut, defaultReactivity,
                defaultExposure, autoExposure, motionVectors, upscaledOutput
        };
        for (int texture : textures) {
            if (texture != 0) {
                GL11.glDeleteTextures(texture);
            }
        }
        preparedInputColor = reconstructedPrevDepth = dilatedMotionVectors1 = dilatedMotionVectors2 = 0;
        dilatedDepth = lockStatus1 = lockStatus2 = lockInputLuma = newLocks = 0;
        internalUpscaled1 = internalUpscaled2 = sceneLuminance = lumaHistory1 = lumaHistory2 = 0;
        spdAtomic = dilatedReactiveMasks = lanczosLut = maximumBiasLut = 0;
        defaultReactivity = defaultExposure = autoExposure = motionVectors = upscaledOutput = 0;
        texturesReady = false;
        allocatedWidth = 0;
        allocatedHeight = 0;
    }

    /**
     * Runs one full FSR2 frame: motion reprojection, the upstream pass chain,
     * and a 1:1 copy of the result into the currently bound framebuffer.
     */
    public void render(int inputColorTexture, int inputDepthTexture,
                       int renderWidth, int renderHeight,
                       int displayWidth, int displayHeight,
                       float jitterX, float jitterY,
                       float deltaTimeMillis, float sharpness,
                       float fovVerticalRadians, float cameraNear, float cameraFar,
                       Matrix4fc previousViewProjection,
                       Matrix4fc inverseCurrentViewProjection,
                       boolean reset) {
        if (!texturesReady) {
            throw new IllegalStateException("FSR2 resources are not initialized");
        }
        long cpuStart = System.nanoTime();
        long snapStart = System.nanoTime();
        // Per-frame capture skips the pixel-store state: the frame path
        // never uploads texture data (only buffer sub-data and clears),
        // so those eight getters/setters would be pure overhead.
        GlSnapshot snapshot = GlSnapshot.capture(false);
        snapNanosTotal += System.nanoTime() - snapStart;
        try {
            renderFrame(inputColorTexture, inputDepthTexture, renderWidth, renderHeight,
                    displayWidth, displayHeight, jitterX, jitterY, deltaTimeMillis, sharpness,
                    fovVerticalRadians, cameraNear, cameraFar,
                    previousViewProjection, inverseCurrentViewProjection, reset);
            if (!firstFrameChecked) {
                firstFrameChecked = true;
                drainGlErrors("first FSR2 frame");
            }
        } finally {
            long restoreStart = System.nanoTime();
            snapshot.restore();
            snapNanosTotal += System.nanoTime() - restoreStart;
        }
        cpuNanosTotal += System.nanoTime() - cpuStart;
        if (++timingFrames >= 240) {
            logTimings();
        }
    }

    private void renderFrame(int inputColorTexture, int inputDepthTexture,
                             int renderWidth, int renderHeight,
                             int displayWidth, int displayHeight,
                             float jitterX, float jitterY,
                             float deltaTimeMillis, float sharpness,
                             float fovVerticalRadians, float cameraNear, float cameraFar,
                             Matrix4fc previousViewProjection,
                             Matrix4fc inverseCurrentViewProjection,
                             boolean reset) {
        ensureTimerQueries();
        pollTimers();
        boolean resetAccumulation = reset || pendingReset || firstExecution;
        boolean odd = (resourceFrame & 1) != 0;
        int lockSrv = odd ? lockStatus2 : lockStatus1;
        int lockUav = odd ? lockStatus1 : lockStatus2;
        int upscaledSrv = odd ? internalUpscaled2 : internalUpscaled1;
        int upscaledUav = odd ? internalUpscaled1 : internalUpscaled2;
        int dilatedMv = odd ? dilatedMotionVectors2 : dilatedMotionVectors1;
        int previousDilatedMv = odd ? dilatedMotionVectors1 : dilatedMotionVectors2;
        int lumaSrv = odd ? lumaHistory2 : lumaHistory1;
        int lumaUav = odd ? lumaHistory1 : lumaHistory2;

        // Workgroup sizes must match the shader-side
        // FFX_FSR2_THREAD_GROUP_WIDTH/HEIGHT defines assembled in
        // Fsr2ShaderSource (16x16 source passes and motion, 16x8
        // accumulate; none of them use shared memory or barriers).
        int srcGroupsX = ceilDiv(renderWidth, 16);
        int srcGroupsY = ceilDiv(renderHeight, 16);
        int dstGroupsX = ceilDiv(displayWidth, 16);
        int dstGroupsY = ceilDiv(displayHeight, 8);

        // Upstream clear jobs (first execution / accumulation reset).
        if (firstExecution) {
            clearFloatTexture(lockStatus1, GL30C.GL_RG, 0.0f, 0.0f, 0.0f, 0.0f);
            clearFloatTexture(lockStatus2, GL30C.GL_RG, 0.0f, 0.0f, 0.0f, 0.0f);
            clearFloatTexture(preparedInputColor, GL11.GL_RGBA, 0.0f, 0.0f, 0.0f, 0.0f);
        }
        if (resetAccumulation) {
            clearFloatTexture(lockSrv, GL30C.GL_RG, 0.0f, 0.0f, 0.0f, 0.0f);
            clearFloatTexture(upscaledSrv, GL11.GL_RGBA, 0.0f, 0.0f, 0.0f, 0.0f);
            clearFloatTexture(sceneLuminance, GL11.GL_RED, 0.0f);
            clearFloatTexture(autoExposure, GL30C.GL_RG, -1.0f, 1.0e8f, 0.0f, 0.0f);
        }
        long constStart = System.nanoTime();
        updateFsr2Constants(renderWidth, renderHeight, displayWidth, displayHeight,
                jitterX, jitterY, deltaTimeMillis, fovVerticalRadians, cameraNear, cameraFar,
                resetAccumulation);
        updateRcasConstants(sharpness);
        updateMotionConstants(previousViewProjection, inverseCurrentViewProjection,
                renderWidth, renderHeight);
        constNanosTotal += System.nanoTime() - constStart;

        {
            bindSamplers();

            // Motion vectors (this port's camera reprojection).
            bindSrv(0, inputDepthTexture);
            bindImage(1, motionVectors, 0, ACCESS_WRITE_ONLY, FMT_RG32F);
            bindUniform(2, cbMotion);
            tracePass("motion");
            beginTimer(0);
            dispatch(motionProgram, srcGroupsX, srcGroupsY);
            endTimer(0);

            // SPD luminance pyramid skipped: with auto-exposure off, its
            // outputs (scene-luminance mips, exposure stats) have no
            // consumers in this chain (Exposure() reads the 1x1 default).
            beginTimer(1);
            endTimer(1);

            // Reconstruct previous depth + dilate velocity/depth.
            bindSrv(0, motionVectors);
            bindSrv(1, inputDepthTexture);
            bindSrv(2, inputColorTexture);
            bindSrv(3, defaultExposure);
            bindSrv(4, lumaSrv);
            bindLinearSamplerUnits(4); // SampleLumaHistory uses textureLod
            // Image units stay below 8 (GL_MAX_IMAGE_UNITS in Minecraft's
            // OpenGL 3.2 context); mirrors the reconstruct pass defines.
            bindImage(0, reconstructedPrevDepth, 0, ACCESS_READ_WRITE, FMT_R32UI);
            bindImage(1, dilatedMv, 0, ACCESS_WRITE_ONLY, FMT_RG16F);
            bindImage(2, dilatedDepth, 0, ACCESS_WRITE_ONLY, FMT_R32F);
            bindImage(3, preparedInputColor, 0, ACCESS_WRITE_ONLY, FMT_RGBA16F);
            bindImage(4, lumaUav, 0, ACCESS_READ_WRITE, FMT_RGBA8);
            bindImage(6, lockInputLuma, 0, ACCESS_WRITE_ONLY, FMT_R16F);
            bindUniform(5, cbFsr2);
            tracePass("reconstruct");
            beginTimer(2);
            dispatch(reconstructProgram, srcGroupsX, srcGroupsY);
            endTimer(2);

            // Depth clip: dilated reactive masks + prepared input color.
            bindSrv(0, reconstructedPrevDepth);
            bindSrv(1, dilatedMv);
            bindSrv(2, dilatedDepth);
            bindSrv(3, defaultReactivity);
            bindSrv(4, defaultReactivity);
            // The DepthClip kernel never samples the prepared-color SRV;
            // bind a dummy texture there instead of preparedInputColor,
            // which is written through an image in the same dispatch
            // (sampler+image on one texture is a feedback loop: UB).
            bindSrv(5, defaultReactivity);
            bindSrv(6, previousDilatedMv);
            bindSrv(7, motionVectors);
            bindSrv(8, inputColorTexture);
            bindSrv(9, inputDepthTexture);
            bindSrv(10, defaultExposure);
            bindImage(0, dilatedReactiveMasks, 0, ACCESS_WRITE_ONLY, FMT_RG8);
            bindImage(1, preparedInputColor, 0, ACCESS_WRITE_ONLY, FMT_RGBA16F);
            bindUniform(2, cbFsr2);
            tracePass("depthclip");
            beginTimer(3);
            dispatch(depthClipProgram, srcGroupsX, srcGroupsY);
            endTimer(3);

            // Lock pass skipped: thin-feature locks are an anti-shimmer
            // refinement, and accumulate zeroes newLocks after reading it,
            // so with no lock dispatch the texture stays zero (no new
            // locks are ever issued). The reconstructed-depth reset the
            // lock pass performed is redundant here: reconstruct rewrites
            // every texel depth-clip reads, within the same frame.
            beginTimer(4);
            endTimer(4);

            // Accumulate (sharpen variant writes the internal color).
            bindSrv(0, defaultExposure);
            bindSrv(1, dilatedReactiveMasks);
            bindSrv(2, dilatedMv);
            bindSrv(3, upscaledSrv);
            bindSrv(4, lockSrv);
            bindSrv(6, preparedInputColor);
            bindSrv(8, lanczosLut);
            bindSrv(9, maximumBiasLut);
            bindSrv(10, sceneLuminance);
            bindSrv(11, autoExposure);
            bindSrv(12, lumaSrv);
            // Units sampled through textureLod in Accumulate (masks, lock
            // status, prepared color, LUTs, luminance mips, luma history);
            // the float32 exposure units 0/11 stay NEAREST (see bindSamplers).
            bindLinearSamplerUnits(1, 4, 6, 8, 9, 10, 12);
            // Image units stay below 8 (GL_MAX_IMAGE_UNITS in Minecraft's
            // OpenGL 3.2 context); mirrors the accumulate pass defines.
            bindImage(0, upscaledUav, 0, ACCESS_WRITE_ONLY, FMT_RGBA16F);
            bindImage(1, lockUav, 0, ACCESS_READ_WRITE, FMT_RG16F);
            bindImage(2, upscaledOutput, 0, ACCESS_WRITE_ONLY, FMT_RGBA16F);
            bindImage(3, newLocks, 0, ACCESS_READ_WRITE, FMT_R8);
            bindImage(4, lumaUav, 0, ACCESS_READ_WRITE, FMT_RGBA8);
            bindUniform(5, cbFsr2);
            tracePass("accumulate");
            beginTimer(5);
            dispatch(accumulateProgram, dstGroupsX, dstGroupsY);
            endTimer(5);

            // RCAS into the output texture, then copy to the bound target.
            bindSrv(0, defaultExposure);
            bindSrv(1, upscaledUav);
            bindImage(2, upscaledOutput, 0, ACCESS_WRITE_ONLY, FMT_RGBA16F);
            bindUniform(3, cbFsr2);
            bindUniform(4, cbRcas);
            tracePass("rcas");
            // RCAS remaps each 64-thread workgroup onto a 16x16 tile
            // (ffxRemapForQuad + +-8 offsets), so dispatch is in 16px
            // tiles on both axes - NOT ceilDiv(w, 64) x h, which only
            // covered the left quarter of the output.
            beginTimer(6);
            dispatch(rcasProgram, ceilDiv(displayWidth, 16), ceilDiv(displayHeight, 16));
            endTimer(6);

            tracePass("copy");
            beginTimer(7);
            copyOutput(displayWidth, displayHeight);
            endTimer(7);
            tracePass("complete");
        }

        timerSlot = (timerSlot + 1) % TIMER_SLOTS;
        resourceFrame = (resourceFrame + 1) % 16;
        firstExecution = false;
        pendingReset = false;
    }

    private void copyOutput(int displayWidth, int displayHeight) {
        GlStateManager._glUseProgram(copyProgram.getId());
        GlStateManager._glBindVertexArray(copyVertexArray);
        GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, upscaledOutput);
        GlStateManager._disableBlend();
        GlStateManager._disableDepthTest();
        GlStateManager._disableCull();
        GlStateManager._disableScissorTest();
        GlStateManager._depthMask(false);
        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._viewport(0, 0, displayWidth, displayHeight);
        GL20C.glUniform1i(copyInputLocation, 0);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
    }

    private void bindSamplers() {
        // SRVs are combined sampler2D in the assembled shaders (see
        // Fsr2ShaderSource). texelFetch ignores sampler state, but a
        // LINEAR sampler object on a non-filterable float32 texture
        // makes that texture incomplete, and texelFetch on an
        // incomplete texture returns zero - which would zero out the
        // motion vectors and exposure reads. Default every unit to
        // NEAREST and switch only textureLod units to linear per pass.
        for (int unit = 0; unit < SAVED_TEXTURE_UNITS; unit++) {
            GL33C.glBindSampler(unit, pointSampler);
        }
    }

    private void bindLinearSamplerUnits(int... units) {
        for (int unit : units) {
            GL33C.glBindSampler(unit, linearSampler);
        }
    }

    private static void bindSrv(int binding, int texture) {
        GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + binding);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
    }

    private static void bindImage(int binding, int texture, int level, int access, int format) {
        GL42C.glBindImageTexture(binding, texture, level, false, 0, access, format);
    }

    private static void bindUniform(int binding, int buffer) {
        GL31C.glBindBufferBase(UBO_TARGET, binding, buffer);
    }

    // Between consecutive compute passes only texture fetches, image
    // accesses, atomics and storage buffers can observe the previous
    // dispatch's writes. GL_ALL_BARRIER_BITS additionally drains
    // command/query/element state the chain never touches and costs
    // real frame time on this driver.
    private static final int PASS_BARRIER =
            GL43C.GL_TEXTURE_FETCH_BARRIER_BIT
            | GL43C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT
            | GL43C.GL_ATOMIC_COUNTER_BARRIER_BIT
            | GL43C.GL_SHADER_STORAGE_BARRIER_BIT;

    private static void dispatch(Shader program, int groupsX, int groupsY) {
        GlStateManager._glUseProgram(program.getId());
        GL43C.glDispatchCompute(groupsX, groupsY, 1);
        GL43C.glMemoryBarrier(PASS_BARRIER);
    }

    private static int ceilDiv(int value, int divisor) {
        return (value + divisor - 1) / divisor;
    }

    // --- Constant packing (port of ffxFsr2GetConstants and friends) ---

    private void updateFsr2Constants(int renderWidth, int renderHeight,
                                     int displayWidth, int displayHeight,
                                     float jitterX, float jitterY, float deltaTimeMillis,
                                     float fovVerticalRadians, float cameraNear, float cameraFar,
                                     boolean resetAccumulation) {
        ByteBuffer buffer = fsr2Constants;
        buffer.clear();
        buffer.order(ByteOrder.nativeOrder());
        putIvec2(buffer, renderWidth, renderHeight);
        putIvec2(buffer, allocatedWidth, allocatedHeight);
        putIvec2(buffer, displayWidth, displayHeight);
        putIvec2(buffer, renderWidth, renderHeight);
        putIvec2(buffer, (int) (allocatedWidth / 32.0f), (int) (allocatedHeight / 32.0f));
        buffer.putInt(4); // FFX_FSR2_SHADING_CHANGE_MIP_LEVEL
        if (resetAccumulation) {
            cbFrameIndex = 0;
        } else {
            cbFrameIndex++;
        }
        buffer.putInt(cbFrameIndex);
        // deviceToViewDepth factors, inlined (was a float[4] allocation
        // per frame; the render size only enters through the aspect).
        float fMin = Math.min(cameraNear, cameraFar);
        float fMax = Math.max(cameraNear, cameraFar);
        float fQ = fMax / (fMin - fMax);
        float aspect = renderWidth / (float) renderHeight;
        float cotHalfFovY = (float) (Math.cos(fovVerticalRadians / 2.0)
                / Math.sin(fovVerticalRadians / 2.0));
        float a = cotHalfFovY / aspect;
        buffer.putFloat(-fQ).putFloat(fQ * fMin).putFloat(1.0f / a).putFloat(1.0f / cotHalfFovY);
        buffer.putFloat(jitterX).putFloat(jitterY);
        buffer.putFloat(1.0f / renderWidth).putFloat(1.0f / renderHeight);
        buffer.putFloat(renderWidth / (float) displayWidth);
        buffer.putFloat(renderHeight / (float) displayHeight);
        // Motion-vector jitter cancellation (upstream ffx_fsr2.cpp):
        // (prevJitter - curJitter) / mvTargetSize; mvTargetSize is the render
        // size because motion vectors are low-resolution. The callbacks
        // subtract this from the loaded (jittered-space) MV.
        buffer.putFloat((previousJitterX - jitterX) / renderWidth);
        buffer.putFloat((previousJitterY - jitterY) / renderHeight);
        previousJitterX = jitterX;
        previousJitterY = jitterY;
        buffer.putFloat(1.0f); // preExposure (LDR pipeline, no auto exposure)
        buffer.putFloat(previousFramePreExposure);
        previousFramePreExposure = 1.0f;
        // tan(atan(tan(fov/2) * aspect)) == tan(fov/2) * aspect for the
        // fov range an FPS camera produces; saves two transcendentals.
        float tanHalfFov = (float) Math.tan(fovVerticalRadians / 2.0) * aspect;
        buffer.putFloat(tanHalfFov);
        int targetPhaseCount = jitterPhaseCount(renderWidth, displayWidth);
        if (resetAccumulation || jitterPhaseCountState == 0.0f) {
            jitterPhaseCountState = targetPhaseCount;
        } else if (targetPhaseCount > jitterPhaseCountState) {
            jitterPhaseCountState++;
        } else if (targetPhaseCount < jitterPhaseCountState) {
            jitterPhaseCountState--;
        }
        buffer.putFloat(jitterPhaseCountState);
        float deltaSeconds = Math.max(0.0f, Math.min(1.0f, deltaTimeMillis / 1000.0f));
        buffer.putFloat(deltaSeconds);
        buffer.putFloat(1.0f); // dynamicResChangeFactor
        buffer.putFloat(1.0f); // viewSpaceToMetersFactor
        uploadUniform(cbFsr2, buffer);
    }

    private record SpdSetup(int dispatchX, int dispatchY, int numWorkGroups, int mips,
                            int workGroupOffsetX, int workGroupOffsetY) {
    }

    private SpdSetup spdSetup(int renderWidth, int renderHeight) {
        int endX = (renderWidth - 1) / 64;
        int endY = (renderHeight - 1) / 64;
        int dispatchX = endX + 1;
        int dispatchY = endY + 1;
        int resolution = Math.max(renderWidth, renderHeight);
        int mips = Math.min(31 - Integer.numberOfLeadingZeros(resolution), 12);
        mips = Math.min(mips, Math.max(0, sceneLuminanceLevels - 1));
        return new SpdSetup(dispatchX, dispatchY, dispatchX * dispatchY, mips, 0, 0);
    }

    private void updateSpdConstants(SpdSetup spd, int renderWidth, int renderHeight) {
        ByteBuffer buffer = spdConstants;
        buffer.clear();
        buffer.order(ByteOrder.nativeOrder());
        buffer.putInt(spd.mips());
        buffer.putInt(spd.numWorkGroups());
        buffer.putInt(spd.workGroupOffsetX()).putInt(spd.workGroupOffsetY());
        buffer.putInt(renderWidth).putInt(renderHeight);
        uploadUniform(cbSpd, buffer);
    }

    private void updateRcasConstants(float sharpness) {
        float remapped = -2.0f * sharpness + 2.0f;
        float scaled = (float) Math.pow(2.0, -remapped);
        ByteBuffer buffer = rcasConstants;
        buffer.clear();
        buffer.order(ByteOrder.nativeOrder());
        buffer.putInt(Float.floatToRawIntBits(scaled));
        buffer.putInt(packHalf2x16(scaled, scaled));
        buffer.putInt(0).putInt(0);
        uploadUniform(cbRcas, buffer);
    }

    private void updateMotionConstants(Matrix4fc previousViewProjection,
                                       Matrix4fc inverseCurrentViewProjection,
                                       int renderWidth, int renderHeight) {
        ByteBuffer buffer = motionConstants;
        buffer.clear();
        buffer.order(ByteOrder.nativeOrder());
        putMat4(buffer, previousViewProjection);
        putMat4(buffer, inverseCurrentViewProjection);
        buffer.putInt(renderWidth).putInt(renderHeight);
        uploadUniform(cbMotion, buffer);
    }

    private static void putIvec2(ByteBuffer buffer, int x, int y) {
        buffer.putInt(x).putInt(y);
    }

    private static void putMat4(ByteBuffer buffer, Matrix4fc matrix) {
        // std140 storage is column-major, matching JOML's in-memory layout.
        matrix.getToAddress(MemoryUtil.memAddress(buffer) + buffer.position());
        buffer.position(buffer.position() + 64);
    }

    private static void uploadUniform(int bufferObject, ByteBuffer data) {
        GL15C.glBindBuffer(UBO_TARGET, bufferObject);
        data.rewind();
        GL15C.glBufferSubData(UBO_TARGET, 0, data);
    }

    private static ByteBuffer directByteBuffer(int capacity) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(capacity);
        buffer.order(ByteOrder.nativeOrder());
        return buffer;
    }

    // --- LUT data (port of the upstream CPU setup) ---

    private static short[] lanczosWeights() {
        short[] weights = new short[128];
        for (int i = 0; i < weights.length; i++) {
            float x = 2.0f * i / (weights.length - 1);
            weights[i] = (short) Math.round(lanczos2(x) * 32767.0f);
        }
        return weights;
    }

    private static float lanczos2(float value) {
        if (Math.abs(value) < 1e-6f) {
            return 1.0f;
        }
        float px = (float) Math.PI * value;
        float px2 = 0.5f * px;
        return (float) ((Math.sin(px) / px) * (Math.sin(px2) / px2));
    }

    private static short[] maximumBiasWeights() {
        String path = "/assets/hyperion/shaders/upscaling/fsr2/fsr2_maximum_bias.bin";
        try (InputStream stream = Fsr2Pass.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing FSR2 maximum bias LUT: " + path);
            }
            byte[] bytes = stream.readAllBytes();
            ShortBuffer shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            short[] data = new short[shorts.remaining()];
            shorts.get(data);
            return data;
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not read FSR2 maximum bias LUT", e);
        }
    }

    private static int packHalf2x16(float a, float b) {
        return floatToHalfBits(a) | (floatToHalfBits(b) << 16);
    }

    private static int floatToHalfBits(float value) {
        int bits = Float.floatToRawIntBits(value);
        int sign = (bits >>> 31) & 1;
        int exp = ((bits >>> 23) & 0xff) - 127;
        int frac = bits & 0x7fffff;
        if (exp >= 31) {
            return (sign << 15) | 0x7c00 | (frac != 0 ? 0x0200 : 0);
        }
        if (exp <= -15) {
            if (exp < -24) {
                return sign << 15;
            }
            frac |= 0x800000;
            int shift = 14 - exp;
            int halfFrac = frac >> shift;
            int rem = frac & ((1 << shift) - 1);
            int halfway = 1 << (shift - 1);
            if (rem > halfway || (rem == halfway && (halfFrac & 1) != 0)) {
                halfFrac++;
            }
            return (sign << 15) | halfFrac;
        }
        int halfFrac = frac >> 13;
        int rem = frac & 0x1fff;
        if (rem > 0x1000 || (rem == 0x1000 && (halfFrac & 1) != 0)) {
            halfFrac++;
            if (halfFrac == 0x400) {
                halfFrac = 0;
                exp++;
            }
        }
        return (sign << 15) | ((exp + 15) << 10) | halfFrac;
    }

    // --- Jitter helpers (port of ffxFsr2GetJitterPhaseCount/GetJitterOffset) ---

    public static int jitterPhaseCount(int renderWidth, int displayWidth) {
        double ratio = (double) displayWidth / (double) renderWidth;
        return (int) (8.0 * ratio * ratio);
    }

    public static float halton(int index, int base) {
        float f = 1.0f;
        float result = 0.0f;
        for (int i = index; i > 0; i /= base) {
            f /= base;
            result += f * (i % base);
        }
        return result;
    }

    /** Returns {x, y} jitter in pixels for the given frame index. */
    public static float[] jitterOffset(int frameIndex, int phaseCount) {
        int phase = phaseCount > 0 ? (frameIndex % phaseCount) + 1 : 1;
        return new float[] {halton(phase, 2) - 0.5f, halton(phase, 3) - 0.5f};
    }

    @Override
    public void close() {
        deleteTextures();
        if (spdProgram != null) spdProgram.delete();
        if (reconstructProgram != null) reconstructProgram.delete();
        if (depthClipProgram != null) depthClipProgram.delete();
        if (lockProgram != null) lockProgram.delete();
        if (accumulateProgram != null) accumulateProgram.delete();
        if (rcasProgram != null) rcasProgram.delete();
        if (motionProgram != null) motionProgram.delete();
        if (copyProgram != null) copyProgram.delete();
        spdProgram = reconstructProgram = depthClipProgram = lockProgram = null;
        accumulateProgram = rcasProgram = motionProgram = copyProgram = null;
        if (copyVertexArray != 0) {
            GL30C.glDeleteVertexArrays(copyVertexArray);
            copyVertexArray = 0;
        }
        if (pointSampler != 0) {
            GL33C.glDeleteSamplers(pointSampler);
            pointSampler = 0;
        }
        if (linearSampler != 0) {
            GL33C.glDeleteSamplers(linearSampler);
            linearSampler = 0;
        }
        if (cbFsr2 != 0) GL15C.glDeleteBuffers(cbFsr2);
        if (timerQueriesReady && timerQueries != null) {
            ARBOcclusionQuery.glDeleteQueriesARB(IntBuffer.wrap(timerQueries));
        }
        timerQueries = null;
        timerQueriesReady = false;
        timerSlot = 0;
        if (timerScratch != null) {
            MemoryUtil.memFree(timerScratch);
            timerScratch = null;
        }
        if (cbSpd != 0) GL15C.glDeleteBuffers(cbSpd);
        if (cbRcas != 0) GL15C.glDeleteBuffers(cbRcas);
        if (cbMotion != 0) GL15C.glDeleteBuffers(cbMotion);
        cbFsr2 = cbSpd = cbRcas = cbMotion = 0;
        programsReady = false;
        firstExecution = true;
        pendingReset = true;
    }

    /** Snapshots and restores every GL binding the FSR2 chain touches. */
    private static final class GlSnapshot {
        private int program;
        private int activeTexture;
        private int vertexArray;
        private int uniformBuffer;
        private final int[] textureBindings = new int[SAVED_UNITS];
        private final int[] samplerBindings = new int[SAVED_UNITS];
        private final int[] imageBindings = new int[SAVED_UNITS];
        private final int[] imageLevels = new int[SAVED_UNITS];
        private final int[] imageAccesses = new int[SAVED_UNITS];
        private final int[] imageFormats = new int[SAVED_UNITS];
        private final int[] uboBindings = new int[SAVED_UNITS];
        private int imageUnits;
        private int textureUnits;
        private int uboUnits;
        private final int[] viewport = new int[4];
        private final int[] colorMask = new int[4];
        private boolean blend;
        private boolean depthTest;
        private boolean cull;
        private boolean scissor;
        private boolean depthMask;
        private int unpackAlignment;
        private int unpackRowLength;
        private int unpackSkipPixels;
        private int unpackSkipRows;
        private int unpackSkipImages;
        private int unpackImageHeight;
        private int unpackLsbFirst;
        private int unpackSwapBytes;
        private boolean pixelStoreSaved;

        // Render-thread only and never reentrant (capture is not called
        // from inside a captured frame): reuse one instance instead of
        // allocating the snapshot and its seven int arrays every frame.
        // Every field is rewritten by capture() before restore() reads it.
        private static final GlSnapshot INSTANCE = new GlSnapshot();

        static GlSnapshot capture() {
            return capture(true);
        }

        static GlSnapshot capture(boolean includePixelStore) {
            GlSnapshot snapshot = INSTANCE;
            snapshot.pixelStoreSaved = includePixelStore;
            snapshot.program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
            snapshot.activeTexture = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            snapshot.vertexArray = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
            snapshot.uniformBuffer = GL11C.glGetInteger(UBO_BINDING);
            queryVector(GL11C.GL_VIEWPORT, snapshot.viewport);
            queryVector(GL11C.GL_COLOR_WRITEMASK, snapshot.colorMask);
            snapshot.blend = GL11C.glIsEnabled(GL11C.GL_BLEND);
            snapshot.depthTest = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
            snapshot.cull = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
            snapshot.scissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
            snapshot.depthMask = GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
            if (includePixelStore) {
                snapshot.unpackAlignment = GL11C.glGetInteger(UNPACK_ALIGNMENT);
                snapshot.unpackRowLength = GL11C.glGetInteger(UNPACK_ROW_LENGTH);
                snapshot.unpackSkipPixels = GL11C.glGetInteger(UNPACK_SKIP_PIXELS);
                snapshot.unpackSkipRows = GL11C.glGetInteger(UNPACK_SKIP_ROWS);
                snapshot.unpackSkipImages = GL11C.glGetInteger(UNPACK_SKIP_IMAGES);
                snapshot.unpackImageHeight = GL11C.glGetInteger(UNPACK_IMAGE_HEIGHT);
                snapshot.unpackLsbFirst = GL11C.glGetInteger(UNPACK_LSB_FIRST);
                snapshot.unpackSwapBytes = GL11C.glGetInteger(UNPACK_SWAP_BYTES);
            }
            // Image units are capped by GL_MAX_IMAGE_UNITS (16 on common
            // desktop drivers); querying beyond it only produces
            // GL_INVALID_VALUE spam (and a garbage "saved" binding). The
            // limits are context constants, so cache them after first use
            // instead of paying three glGetInteger calls every frame.
            snapshot.imageUnits = Math.min(SAVED_IMAGE_UNITS, maxImageUnits());
            snapshot.textureUnits = Math.min(SAVED_TEXTURE_UNITS, maxTextureUnits());
            snapshot.uboUnits = Math.min(SAVED_UBO_UNITS, maxUboUnits());
            for (int i = 0; i < SAVED_UNITS; i++) {
                if (i < snapshot.textureUnits) {
                    // Indexed queries: no active-texture switching needed
                    // just to read another unit's bindings.
                    snapshot.textureBindings[i] = queryIndexed(GL11C.GL_TEXTURE_BINDING_2D, i);
                    snapshot.samplerBindings[i] = queryIndexed(SAMPLER_BINDING, i);
                }
                if (i < snapshot.imageUnits) {
                    snapshot.imageBindings[i] = queryIndexed(IMAGE_BINDING_NAME, i);
                    snapshot.imageLevels[i] = queryIndexed(IMAGE_BINDING_LEVEL, i);
                    snapshot.imageAccesses[i] = queryIndexed(IMAGE_BINDING_ACCESS, i);
                    snapshot.imageFormats[i] = queryIndexed(IMAGE_BINDING_FORMAT, i);
                }
                if (i < snapshot.uboUnits) {
                    snapshot.uboBindings[i] = queryIndexed(UBO_BINDING, i);
                }
            }
            GlStateManager._activeTexture(snapshot.activeTexture);
            return snapshot;
        }

        private static int cachedMaxImageUnits = -1;
        private static int cachedMaxTextureUnits = -1;
        private static int cachedMaxUboUnits = -1;

        private static int maxImageUnits() {
            if (cachedMaxImageUnits < 0) {
                cachedMaxImageUnits = Math.max(0, GL11C.glGetInteger(MAX_IMAGE_UNITS));
            }
            return cachedMaxImageUnits;
        }

        private static int maxTextureUnits() {
            if (cachedMaxTextureUnits < 0) {
                cachedMaxTextureUnits = Math.max(0, GL11C.glGetInteger(MAX_TEXTURE_IMAGE_UNITS));
            }
            return cachedMaxTextureUnits;
        }

        private static int maxUboUnits() {
            if (cachedMaxUboUnits < 0) {
                cachedMaxUboUnits = Math.max(0, GL11C.glGetInteger(MAX_UNIFORM_BUFFER_BINDINGS));
            }
            return cachedMaxUboUnits;
        }

        private static IntBuffer vectorBuffer;

        private static void queryVector(int pname, int[] dest) {
            if (vectorBuffer == null) {
                // Slack past the 4 queried values: never let a driver
                // write land exactly at the end of a native allocation.
                vectorBuffer = MemoryUtil.memAllocInt(8);
            }
            vectorBuffer.clear();
            GL11C.glGetIntegerv(pname, vectorBuffer);
            vectorBuffer.get(dest);
        }

        private static IntBuffer queryBuffer;

        private static int queryIndexed(int pname, int index) {
            if (queryBuffer == null) {
                queryBuffer = MemoryUtil.memAllocInt(4);
            }
            queryBuffer.clear();
            GL30C.glGetIntegeri_v(pname, index, queryBuffer);
            return queryBuffer.get(0);
        }

        void restore() {
            for (int i = 0; i < SAVED_UNITS; i++) {
                if (i < textureUnits) {
                    GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + i);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBindings[i]);
                    GL33C.glBindSampler(i, samplerBindings[i]);
                }
                if (i < imageUnits) {
                    if (imageBindings[i] != 0) {
                        GL42C.glBindImageTexture(i, imageBindings[i], imageLevels[i], false, 0,
                                imageAccesses[i], imageFormats[i]);
                    } else {
                        // Format 0 is rejected by strict drivers even when
                        // unbinding; use a harmless placeholder format.
                        GL42C.glBindImageTexture(i, 0, 0, false, 0,
                                GL42C.GL_READ_WRITE, FMT_RGBA8);
                    }
                }
                if (i < uboUnits) {
                    GL31C.glBindBufferBase(UBO_TARGET, i, uboBindings[i]);
                }
            }
            GlStateManager._activeTexture(activeTexture);
            GL15C.glBindBuffer(UBO_TARGET, uniformBuffer);
            GlStateManager._glUseProgram(program);
            GL30C.glBindVertexArray(vertexArray);
            GlStateManager._viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            restoreEnabled(GL11C.GL_BLEND, blend);
            restoreEnabled(GL11C.GL_DEPTH_TEST, depthTest);
            restoreEnabled(GL11C.GL_CULL_FACE, cull);
            restoreEnabled(GL11C.GL_SCISSOR_TEST, scissor);
            GlStateManager._depthMask(depthMask);
            GlStateManager._colorMask(colorMask[0] != 0, colorMask[1] != 0,
                    colorMask[2] != 0, colorMask[3] != 0);
            if (pixelStoreSaved) {
                GL11.glPixelStorei(UNPACK_ALIGNMENT, unpackAlignment);
                GL11.glPixelStorei(UNPACK_ROW_LENGTH, unpackRowLength);
                GL11.glPixelStorei(UNPACK_SKIP_PIXELS, unpackSkipPixels);
                GL11.glPixelStorei(UNPACK_SKIP_ROWS, unpackSkipRows);
                GL11.glPixelStorei(UNPACK_SKIP_IMAGES, unpackSkipImages);
                GL11.glPixelStorei(UNPACK_IMAGE_HEIGHT, unpackImageHeight);
                GL11.glPixelStorei(UNPACK_LSB_FIRST, unpackLsbFirst);
                GL11.glPixelStorei(UNPACK_SWAP_BYTES, unpackSwapBytes);
            }
        }

        private static void restoreEnabled(int capability, boolean enabled) {
            switch (capability) {
                case GL11C.GL_BLEND -> {
                    if (enabled) GlStateManager._enableBlend(); else GlStateManager._disableBlend();
                }
                case GL11C.GL_DEPTH_TEST -> {
                    if (enabled) GlStateManager._enableDepthTest(); else GlStateManager._disableDepthTest();
                }
                case GL11C.GL_CULL_FACE -> {
                    if (enabled) GlStateManager._enableCull(); else GlStateManager._disableCull();
                }
                default -> {
                    if (enabled) GlStateManager._enableScissorTest(); else GlStateManager._disableScissorTest();
                }
            }
        }
    }
}
