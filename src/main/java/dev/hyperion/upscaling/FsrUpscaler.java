package dev.hyperion.upscaling;

import com.mojang.blaze3d.pipeline.MainTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import dev.hyperion.Hyperion;
import dev.hyperion.config.UpscalingMode;
import dev.hyperion.screenshot.HiresScreenshot;
import dev.hyperion.sodiumCompat.IrisCheck;
import dev.hyperion.mixin.minecraft.LevelRendererUpscalingAccessor;
import dev.hyperion.upscaling.RenderTargetStateAccess.RenderTargetState;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

/**
 * Opt-in, single-image FSR 1.0 render-scale prototype.
 *
 * The canonical Minecraft main target keeps its identity. Only its attachment
 * state is temporarily exchanged with a reduced render target while the world is
 * rendered. Existing post-pass references therefore continue to point at the
 * canonical target, and the native state is restored before post-world consumers.
 */
public final class FsrUpscaler {
    public static final FsrUpscaler INSTANCE = new FsrUpscaler();

    private final Fsr1Pass pass = new Fsr1Pass();
    private final Fsr2Pass fsr2Pass = new Fsr2Pass();

    // FSR2 temporal state. Matrices are kept camera-relative (the terrain
    // pipeline's modelView carries no camera translation; see RenderPipeline),
    // so reprojection works on points relative to the current camera.
    private boolean fsr2Active;
    private boolean fsr2Failed;
    private boolean fsr2EngageLogged;
    private boolean fsr1EngageLogged;
    private String upscaleFailedSignature;
    private long lastUpscaleFailureMillis;
    private boolean fsr2MatrixWarned;
    private boolean hasPreviousViewProjection;
    private boolean matricesCaptured;
    private int fsr2FrameCounter;
    private int fsr2FrameSerial;
    private int fsr2LastBeginSerial = -1;
    private float fsr2JitterX;
    private float fsr2JitterY;
    // Jitter actually present in the captured terrain projection (pixels),
    // read back from the matrix itself. The FSR2 constants and the motion-
    // vector cancellation chain use this, not the intended value, so the
    // temporal chain stays consistent whatever mixin order delivered the
    // terrain matrices.
    private float capturedJitterX;
    private float capturedJitterY;
    private boolean fsr2JitterLogged;
    private int fsr2RenderWidth;
    private int fsr2RenderHeight;
    private long fsr2LastFrameMillis;
    private float fsr2DeltaTimeMillis;
    private final Matrix4f capturedProjection = new Matrix4f();
    private final Matrix4f capturedModelView = new Matrix4f();
    private double capturedCameraX;
    private double capturedCameraY;
    private double capturedCameraZ;
    private final Matrix4f previousInvocationProjection = new Matrix4f();
    private final Matrix4f previousInvocationModelView = new Matrix4f();
    private double previousCameraX;
    private double previousCameraY;
    private double previousCameraZ;
    private final Matrix4f currentViewProjection = new Matrix4f();
    private final Matrix4f inverseCurrentViewProjection = new Matrix4f();
    private final Matrix4f previousViewProjection = new Matrix4f();

    private RenderTarget nativeTarget;
    private RenderTarget scaledTarget;
    private RenderTargetState nativeState;
    private RenderTargetState scaledState;
    private int scaledWidth;
    private int scaledHeight;
    private boolean active;
    private boolean scaledTargetStateExchanged;
    private boolean failed;
    private String lastUnavailableReason;

    private FsrUpscaler() {
    }

    /** Called around GameRenderer.render; no allocation occurs on the native path. */
    public boolean beginFrame(Minecraft minecraft, boolean renderWorld) {
        if (HiresScreenshot.isPendingOrCapturing()) {
            // The framebuffer size is flipped for a hi-res screenshot; render
            // it on the plain native (doubled) target without target exchange.
            return false;
        }
        fsr2FrameSerial++;
        if (active || !renderWorld || minecraft.noRender || minecraft.level == null
                || !minecraft.isGameLoadFinished()) {
            return false;
        }
        if ((failed || fsr2Failed) && upscaleFailedSignature != null
                && !upscaleConfigSignature().equals(upscaleFailedSignature)
                && System.currentTimeMillis() - lastUpscaleFailureMillis >= 2000) {
            // The user changed upscaling settings after a failure; retry from
            // scratch instead of staying latched off until the game restarts.
            failed = false;
            fsr2Failed = false;
            fsr2EngageLogged = false;
            fsr1EngageLogged = false;
            Hyperion.LOGGER.info("Retrying upscaling after a configuration change");
        }
        if (Hyperion.config.upscaling_mode != UpscalingMode.FSR2) {
            fsr2EngageLogged = false;
        }
        if (Hyperion.config.upscaling_mode == UpscalingMode.OFF) {
            fsr1EngageLogged = false;
        }
        // The selected mode runs; a failed FSR2 latches down to the FSR1
        // spatial pass at the same scale, then to native. 100% means native.
        boolean useFsr2 = Hyperion.config.upscaling_mode == UpscalingMode.FSR2
                && !fsr2Failed;
        int scalePercent = DrsController.effectivePercent(Hyperion.config);
        boolean useFsr1 = !useFsr2
                && Hyperion.config.upscaling_mode != UpscalingMode.OFF
                && Fsr1Math.isScaling(true, scalePercent);
        if (!useFsr2 && !useFsr1) {
            return false;
        }
        if (failed || scaledTargetStateExchanged) {
            return false;
        }
        if (!Hyperion.IS_ENABLED) {
            return reject("the Hyperion GPU renderer is not active");
        }
        if (IrisCheck.isShaderPackInUse()) {
            return reject("Iris shader packs are not supported by this prototype");
        }
        if (Minecraft.useShaderTransparency()) {
            return reject("Fabulous/transparency post-processing is not supported yet");
        }
        boolean outlinesEnabled = ((LevelRendererUpscalingAccessor) minecraft.levelRenderer)
                .hyperion$shouldShowEntityOutlines();
        // With no glowing entity vanilla clears entityTarget to transparent
        // black; its later alpha-blended blit is a no-op after the native
        // upscale is restored. Actual outline processing stays on native path.
        boolean activeEntityOutlines = outlinesEnabled && hasGlowingEntity(minecraft);
        if (minecraft.gameRenderer.currentEffect() != null || activeEntityOutlines) {
            return reject("vanilla post effects or active entity outlines are not supported yet");
        }
        if (outlinesEnabled && !hasVanillaOutlineResources(minecraft)) {
            return reject("custom entity-outline or blit resources are not supported yet");
        }

        RenderTarget target = minecraft.getMainRenderTarget();
        if (!(target instanceof MainTarget) || !target.useDepth || !isAllocated(target)) {
            return reject("the active main render target is not an allocated FBO depth MainTarget");
        }

        int nativeWidth = minecraft.getWindow().getWidth();
        int nativeHeight = minecraft.getWindow().getHeight();
        if (nativeWidth <= 0 || nativeHeight <= 0
                || target.width != nativeWidth || target.height != nativeHeight) {
            return reject("the main target and window dimensions are not synchronized");
        }

        final int newScaledWidth;
        final int newScaledHeight;
        try {
            newScaledWidth = Fsr1Math.scaleDimension(nativeWidth, scalePercent);
            newScaledHeight = Fsr1Math.scaleDimension(nativeHeight, scalePercent);
        } catch (RuntimeException e) {
            return reject("invalid FSR1 render scale: " + e.getMessage());
        }
        if (newScaledWidth >= nativeWidth && newScaledHeight >= nativeHeight) {
            return false;
        }

        if (useFsr2) {
            try {
                fsr2Pass.initialize(nativeWidth, nativeHeight);
            } catch (RuntimeException e) {
                fsr2Failed = true;
                markFailureSignature();
                Hyperion.LOGGER.warn("FSR2 prototype disabled after shader initialization failed; "
                        + "using the FSR1/native path", e);
                return false;
            }
        } else {
            try {
                pass.initialize();
            } catch (RuntimeException e) {
                failed = true;
                markFailureSignature();
                Hyperion.LOGGER.warn("FSR1 prototype disabled after shader initialization failed", e);
                return false;
            }
        }

        RenderTarget newScaledTarget = null;
        RenderTarget replacedTarget = null;
        RenderTargetState oldNativeState = null;
        RenderTargetState oldScaledState = null;
        boolean exchangeStarted = false;
        try {
            if (scaledTarget != null
                    && (!isAllocated(scaledTarget)
                    || scaledTarget.width != newScaledWidth || scaledTarget.height != newScaledHeight)) {
                replacedTarget = scaledTarget;
                replacedTarget.destroyBuffers();
                scaledTarget = null;
                replacedTarget = null;
            }
            if (scaledTarget == null) {
                scaledTarget = createReducedTarget(newScaledWidth, newScaledHeight);
            }
            newScaledTarget = scaledTarget;
            if (!isAllocated(newScaledTarget)
                    || newScaledTarget.width != newScaledWidth || newScaledTarget.height != newScaledHeight) {
                throw new IllegalStateException("Reduced render-target allocation returned an invalid target");
            }

            RenderTargetStateAccess nativeAccess = access(target);
            RenderTargetStateAccess scaledAccess = access(newScaledTarget);
            oldNativeState = nativeAccess.hyperion$getState();
            oldScaledState = scaledAccess.hyperion$getState();
            if (oldNativeState == null || oldScaledState == null) {
                throw new IllegalStateException("Render-target state access returned no state");
            }

            // Save the frame before the first state write. If the second write
            // fails, cleanup still has both objects and both original states.
            this.nativeTarget = target;
            this.scaledTarget = newScaledTarget;
            this.nativeState = oldNativeState;
            this.scaledState = oldScaledState;
            this.scaledWidth = newScaledWidth;
            this.scaledHeight = newScaledHeight;

            exchangeStarted = true;
            scaledTargetStateExchanged = true;
            nativeAccess.hyperion$setState(oldScaledState);
            scaledAccess.hyperion$setState(oldNativeState);
            this.active = true;
            if (useFsr2) {
                prepareFsr2Frame(newScaledWidth, newScaledHeight, nativeWidth, nativeHeight);
            }

            // Clear the reduced color and depth allocation with the canonical
            // target's clear color, then leave that reduced target bound.
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            lastUnavailableReason = null;
            if (useFsr2 && !fsr2EngageLogged) {
                fsr2EngageLogged = true;
                Hyperion.LOGGER.info("FSR2 temporal upscaling active at {}% scale ({}x{} -> {}x{})",
                        scalePercent, nativeWidth, nativeHeight, newScaledWidth, newScaledHeight);
            } else if (useFsr1 && !fsr1EngageLogged) {
                fsr1EngageLogged = true;
                Hyperion.LOGGER.info("FSR1 upscaling active at {}% scale ({}x{} -> {}x{})",
                        scalePercent, nativeWidth, nativeHeight, newScaledWidth, newScaledHeight);
            }
            return true;
        } catch (RuntimeException e) {
            // The second state write can fail after the first one succeeded.
            // Restore both sides independently instead of relying on a single
            // "statesExchanged" flag, then bind the native target again.
            boolean nativeStateRestored = !exchangeStarted;
            boolean scaledStateRestored = !exchangeStarted;
            if (oldNativeState != null) {
                try {
                    access(target).hyperion$setState(oldNativeState);
                    nativeStateRestored = true;
                } catch (RuntimeException cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            if (oldScaledState != null && newScaledTarget != null) {
                try {
                    access(newScaledTarget).hyperion$setState(oldScaledState);
                    scaledStateRestored = true;
                } catch (RuntimeException cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            if (exchangeStarted && nativeStateRestored && scaledStateRestored) {
                scaledTargetStateExchanged = false;
            }
            active = false;
            fsr2Active = false;
            if (!scaledTargetStateExchanged) {
                RenderTarget cleanupTarget = newScaledTarget != null ? newScaledTarget : scaledTarget;
                if (cleanupTarget == null) {
                    cleanupTarget = replacedTarget;
                }
                // Only destroy an attachment set after both Java target states
                // have been restored. Otherwise it may still alias the native
                // FBO/textures and must be retained for another cleanup attempt.
                if (cleanupTarget != null && cleanupTarget != target) {
                    try {
                        cleanupTarget.destroyBuffers();
                    } catch (RuntimeException cleanupError) {
                        e.addSuppressed(cleanupError);
                    }
                }
                scaledTarget = null;
                clearFrameFields();
            }
            if (target != null) {
                try {
                    if (oldNativeState != null) {
                        access(target).hyperion$setState(oldNativeState);
                    }
                    target.bindWrite(true);
                } catch (RuntimeException cleanupError) {
                    e.addSuppressed(cleanupError);
                    restoreNativeBinding(target, oldNativeState);
                }
            }
            failed = true;
            markFailureSignature();
            Hyperion.LOGGER.warn("FSR1 prototype disabled after render-target initialization failed", e);
            return false;
        }
    }

    private static boolean hasGlowingEntity(Minecraft minecraft) {
        // shouldShowEntityOutlines() only reports that the outline post-chain
        // exists; it is normally true even when no entity is glowing. Check the
        // same glow predicate used by LevelRenderer so ordinary gameplay does
        // not disable FSR, while actual outline processing keeps the native path.
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (minecraft.shouldEntityAppearGlowing(entity)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasVanillaOutlineResources(Minecraft minecraft) {
        // PostChain gives every temporary target a transparent-black clear
        // color. With no glowing entity, the final empty blit therefore leaves
        // the upscaled color unchanged. A resource pack can replace that
        // assumption (including the blit shaders), so use the native path rather
        // than silently accepting an overridden outline pipeline.
        return isVanillaResource(minecraft, "shaders/post/entity_outline.json")
                && isVanillaResource(minecraft, "shaders/core/blit_screen.json")
                && isVanillaResource(minecraft, "shaders/core/blit_screen.vsh")
                && isVanillaResource(minecraft, "shaders/core/blit_screen.fsh");
    }

    private static boolean isVanillaResource(Minecraft minecraft, String path) {
        return minecraft.getResourceManager()
                .getResource(ResourceLocation.withDefaultNamespace(path))
                .map(resource -> resource.source() == minecraft.getVanillaPackResources()
                        || "vanilla".equals(resource.sourcePackId()))
                .orElse(false);
    }

    /** Restores the world viewport after vanilla's same-size target optimizations. */
    public void hyperion$onTargetBound(RenderTarget target) {
        if (active && target == nativeTarget) {
            GlStateManager._viewport(0, 0, scaledWidth, scaledHeight);
        }
    }

    /** Completes the world upscale before screenshots, post-pass code, or the native GUI pass. */
    public void finishWorldPass() {
        if (!active) {
            return;
        }
        active = false;

        RenderTarget target = nativeTarget;
        RenderTarget scaled = scaledTarget;
        RenderTargetState oldNativeState = nativeState;
        RenderTargetState oldScaledState = scaledState;
        boolean restored = false;
        try {
            if (target == null || scaled == null || oldNativeState == null || oldScaledState == null) {
                throw new IllegalStateException("FSR1 frame state is incomplete");
            }

            restoreTargetStates(target, scaled, oldNativeState, oldScaledState);
            scaledTargetStateExchanged = false;
            restored = true;
            target.bindWrite(true);

            if (fsr2Active) {
                renderFsr2Frame(oldScaledState, oldNativeState);
            } else {
                // The reduced texture stays alive for reuse on the next frame.
                // The destination is the native target.
                pass.render(oldScaledState.colorTextureId(),
                        oldScaledState.width(), oldScaledState.height(),
                        oldNativeState.width(), oldNativeState.height());
            }
        } catch (RuntimeException e) {
            failed = true;
            if (fsr2Active) {
                fsr2Failed = true;
            }
            markFailureSignature();
            Hyperion.LOGGER.warn("Upscale pass failed; restoring the native target", e);
        } finally {
            fsr2Active = false;
            restoreNativeBinding(target, oldNativeState);
            if (restored && !scaledTargetStateExchanged) {
                clearFrameFields();
            }
        }
    }

    private void prepareFsr2Frame(int renderWidth, int renderHeight,
                                  int displayWidth, int displayHeight) {
        boolean consecutive = fsr2LastBeginSerial == fsr2FrameSerial - 1;
        if (!consecutive) {
            hasPreviousViewProjection = false;
            fsr2JitterLogged = false;
        }
        fsr2LastBeginSerial = fsr2FrameSerial;
        int phaseCount = Fsr2Pass.jitterPhaseCount(renderWidth, displayWidth);
        int phase = phaseCount > 0 ? (fsr2FrameCounter % phaseCount) + 1 : 1;
        fsr2FrameCounter++;
        // Same formula as Fsr2Pass.jitterOffset, without the per-frame array.
        fsr2JitterX = Fsr2Pass.halton(phase, 2) - 0.5f;
        fsr2JitterY = Fsr2Pass.halton(phase, 3) - 0.5f;
        fsr2RenderWidth = renderWidth;
        fsr2RenderHeight = renderHeight;
        long now = System.currentTimeMillis();
        fsr2DeltaTimeMillis = fsr2LastFrameMillis == 0L
                ? 16.7f
                : Math.max(0.0f, Math.min(100.0f, (float) (now - fsr2LastFrameMillis)));
        fsr2LastFrameMillis = now;
        matricesCaptured = false;
        fsr2Active = true;
    }

    private void renderFsr2Frame(RenderTargetState scaledState, RenderTargetState nativeState) {
        if (!matricesCaptured) {
            // No terrain matrices this frame (e.g. empty visible set): the
            // spatial FSR1 pass is always valid and breaks temporal history.
            if (!fsr2MatrixWarned) {
                Hyperion.LOGGER.debug("FSR2 frame without captured matrices; using spatial upscale");
                fsr2MatrixWarned = true;
            }
            hasPreviousViewProjection = false;
            pass.render(scaledState.colorTextureId(), scaledState.width(), scaledState.height(),
                    nativeState.width(), nativeState.height());
            return;
        }
        // Current view-projection, camera-relative: P * MV * T(-camera).
        currentViewProjection.set(capturedProjection).mul(capturedModelView)
                .translate((float) -capturedCameraX, (float) -capturedCameraY,
                        (float) -capturedCameraZ);
        inverseCurrentViewProjection.set(currentViewProjection).invert();
        boolean reset = !hasPreviousViewProjection;
        if (reset) {
            previousViewProjection.set(currentViewProjection);
        } else {
            // Previous VP re-expressed against the current camera origin:
            // Pp * MVp * T(cameraNow - cameraPrev).
            previousViewProjection.set(previousInvocationProjection)
                    .mul(previousInvocationModelView)
                    .translate((float) (capturedCameraX - previousCameraX),
                            (float) (capturedCameraY - previousCameraY),
                            (float) (capturedCameraZ - previousCameraZ));
        }
        float[] fovNearFar = extractFovNearFar(capturedProjection);
        fsr2Pass.render(scaledState.colorTextureId(), scaledState.depthBufferId(),
                scaledState.width(), scaledState.height(),
                nativeState.width(), nativeState.height(),
                capturedJitterX, capturedJitterY, fsr2DeltaTimeMillis,
                Hyperion.config.fsr2_sharpness,
                fovNearFar[0], fovNearFar[1], fovNearFar[2],
                previousViewProjection, inverseCurrentViewProjection, reset);
        previousInvocationProjection.set(capturedProjection);
        previousInvocationModelView.set(capturedModelView);
        previousCameraX = capturedCameraX;
        previousCameraY = capturedCameraY;
        previousCameraZ = capturedCameraZ;
        hasPreviousViewProjection = true;
    }

    /**
     * Extracts {verticalFovRadians, near, far} from a standard perspective
     * projection. Jitter only touches column 3 rows 0/1, so the jittered
     * matrix yields identical values.
     */
    // Render-thread scratch reused every frame (was memAlloc/memFree per call).
    private static FloatBuffer fovScratch;

    private static float[] extractFovNearFar(Matrix4fc projection) {
        if (fovScratch == null) {
            fovScratch = MemoryUtil.memAllocFloat(16);
        }
        FloatBuffer buffer = fovScratch;
        projection.getToAddress(MemoryUtil.memAddress(buffer));
        buffer.rewind();
        float p11 = buffer.get(5);
        float p22 = buffer.get(10);
        float p23 = buffer.get(14);
        float fovY = 2.0f * (float) Math.atan(1.0 / p11);
        float near = p23 / (p22 - 1.0f);
        float far = p23 / (p22 + 1.0f);
        return new float[] {fovY, near, far};
    }

    // Render-thread scratch reused for projection element reads.
    private static FloatBuffer projectionScratch;

    private static float projectionElement(Matrix4fc projection, int index) {
        if (projectionScratch == null) {
            projectionScratch = MemoryUtil.memAllocFloat(16);
        }
        projection.getToAddress(MemoryUtil.memAddress(projectionScratch));
        return projectionScratch.get(index);
    }

    /**
     * Returns the terrain projection guaranteed to carry this frame's FSR2
     * jitter. The getProjectionMatrix mixin covers the vanilla path, but the
     * terrain matrices travel through Sodium's ChunkRenderMatrices; if that
     * chain delivered an unjittered (or differently jittered) matrix, adjust
     * a copy here so terrain, entities and the FSR2 constants all agree.
     * Returns the input instance when it already carries the intended jitter.
     * Jitter lives in elements [8]/[9] (column 2, rows 0/1): -tx/-ty.
     */
    public Matrix4fc hyperion$ensureTerrainJitter(Matrix4fc projection) {
        if (!fsr2Active || fsr2RenderWidth <= 0 || fsr2RenderHeight <= 0) {
            return projection;
        }
        float tx = 2.0f * fsr2JitterX / fsr2RenderWidth;
        float ty = 2.0f * fsr2JitterY / fsr2RenderHeight;
        float dx = tx + projectionElement(projection, 8);
        float dy = ty + projectionElement(projection, 9);
        if (Math.abs(dx) < 1e-6f && Math.abs(dy) < 1e-6f) {
            return projection;
        }
        return new Matrix4f().translate(dx, dy, 0.0f).mul(projection);
    }

    /**
     * Called by the terrain pipeline with the current frame's matrices.
     * No-ops unless an FSR2 frame is in progress.
     */
    public void hyperion$captureMatrices(Matrix4fc projection, Matrix4fc modelView,
                                         double cameraX, double cameraY, double cameraZ) {
        if (!fsr2Active) {
            return;
        }
        capturedProjection.set(projection);
        capturedModelView.set(modelView);
        capturedJitterX = -projectionElement(projection, 8) * fsr2RenderWidth * 0.5f;
        capturedJitterY = -projectionElement(projection, 9) * fsr2RenderHeight * 0.5f;
        if (!fsr2JitterLogged) {
            fsr2JitterLogged = true;
            Hyperion.LOGGER.info("FSR2 terrain projection jitter captured=({}, {}) intended=({}, {})",
                    capturedJitterX, capturedJitterY, fsr2JitterX, fsr2JitterY);
        }
        capturedCameraX = cameraX;
        capturedCameraY = cameraY;
        capturedCameraZ = cameraZ;
        matricesCaptured = true;
        fsr2MatrixWarned = false;
    }

    public boolean hyperion$isFsr2Active() {
        return fsr2Active;
    }

    /**
     * Applies the current frame's FSR2 subpixel jitter to a projection matrix:
     * a clip-space offset of 2*jitter/renderSize. FSR2 works in texel-index
     * space (row 0 = GL texel row 0), where positive jitter shifts content
     * toward higher texel rows, which is positive NDC Y in OpenGL, so neither
     * component is negated. Returns the input unchanged while FSR2 is
     * inactive.
     */
    public Matrix4fc hyperion$jitterProjection(Matrix4fc projection) {
        if (!fsr2Active || fsr2RenderWidth <= 0 || fsr2RenderHeight <= 0) {
            return projection;
        }
        float tx = 2.0f * fsr2JitterX / fsr2RenderWidth;
        float ty = 2.0f * fsr2JitterY / fsr2RenderHeight;
        return new Matrix4f().translate(tx, ty, 0.0f).mul(projection);
    }

    /** Exception-safe cleanup for an interrupted GameRenderer.render call. */
    public void endFrame() {
        DrsController.onFrame(Hyperion.config);
        // A failed startup can save both target states before an exchange flag
        // is set. Do not discard that pending state just because the flag is
        // false; it still needs an independent restoration attempt.
        if (!active && !hyperion$hasFrameState()) {
            return;
        }
        active = false;
        if (fsr2Active) {
            fsr2Active = false;
            hasPreviousViewProjection = false;
        }
        RenderTarget target = nativeTarget;
        RenderTarget scaled = scaledTarget;
        RenderTargetState oldNativeState = nativeState;
        RenderTargetState oldScaledState = scaledState;
        boolean complete = target != null && scaled != null
                && oldNativeState != null && oldScaledState != null;
        boolean restored = false;
        try {
            if (complete) {
                restoreTargetStates(target, scaled, oldNativeState, oldScaledState);
                scaledTargetStateExchanged = false;
                restored = true;
            } else {
                throw new IllegalStateException("FSR1 frame state is incomplete");
            }
        } catch (RuntimeException e) {
            failed = true;
            Hyperion.LOGGER.warn("Could not restore FSR1 target state during cleanup", e);
        } finally {
            restoreNativeBinding(target, oldNativeState);
            if (restored && !scaledTargetStateExchanged) {
                clearFrameFields();
            }
            if (scaledTargetStateExchanged || !restored) {
                failed = true;
            }
        }
    }

    private static void restoreTargetStates(RenderTarget target, RenderTarget scaled,
                                            RenderTargetState nativeState, RenderTargetState scaledState) {
        RuntimeException failure = null;
        try {
            access(target).hyperion$setState(nativeState);
        } catch (RuntimeException e) {
            failure = e;
        }
        try {
            access(scaled).hyperion$setState(scaledState);
        } catch (RuntimeException e) {
            if (failure == null) {
                failure = e;
            } else {
                failure.addSuppressed(e);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static void restoreNativeBinding(RenderTarget target, RenderTargetState nativeState) {
        if (target == null) {
            return;
        }
        try {
            if (nativeState != null) {
                access(target).hyperion$setState(nativeState);
            }
            target.bindWrite(true);
        } catch (RuntimeException e) {
            Hyperion.LOGGER.warn("Could not restore the native framebuffer binding", e);
            if (nativeState != null) {
                try {
                    // Do not depend on a partially restored Java target when
                    // recovering the actual GL binding after an exception.
                    GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, nativeState.frameBufferId());
                    GlStateManager._viewport(0, 0, nativeState.viewWidth(), nativeState.viewHeight());
                } catch (RuntimeException fallbackError) {
                    Hyperion.LOGGER.warn("Could not restore the native GL framebuffer state", fallbackError);
                }
            }
        }
    }

    public boolean hyperion$isActive() {
        return active;
    }

    public boolean hyperion$hasFrameState() {
        return nativeTarget != null || scaledTargetStateExchanged;
    }

    public int hyperion$scaledWidth(int originalWidth) {
        return active ? scaledWidth : originalWidth;
    }

    public int hyperion$scaledHeight(int originalHeight) {
        return active ? scaledHeight : originalHeight;
    }

    public void shutdown() {
        endFrame();
        // A failure latch from a previous renderer/world lifecycle must not
        // disable the prototype for the rest of the client session; the next
        // beginFrame re-evaluates every precondition from scratch.
        failed = false;
        fsr2Failed = false;
        fsr2EngageLogged = false;
        fsr1EngageLogged = false;
        upscaleFailedSignature = null;
        fsr2Active = false;
        hasPreviousViewProjection = false;
        matricesCaptured = false;
        fsr2FrameCounter = 0;
        lastUnavailableReason = null;
        if (scaledTarget != null) {
            if (!scaledTargetStateExchanged && nativeTarget == null) {
                try {
                    scaledTarget.destroyBuffers();
                } catch (RuntimeException e) {
                    Hyperion.LOGGER.warn("Could not release the reduced FSR1 target", e);
                }
                scaledTarget = null;
            } else {
                // The reduced object may currently own the native attachments.
                // Never delete it until both target states have been restored.
                Hyperion.LOGGER.warn("Skipping reduced FSR1 target destruction because its native state could not be restored");
            }
        }
        try {
            pass.close();
        } catch (RuntimeException e) {
            Hyperion.LOGGER.warn("Could not release FSR1 shader resources", e);
        }
        try {
            fsr2Pass.close();
        } catch (RuntimeException e) {
            Hyperion.LOGGER.warn("Could not release FSR2 shader resources", e);
        } finally {
            if (!scaledTargetStateExchanged && nativeTarget == null) {
                scaledTarget = null;
                clearFrameFields();
            }
        }
    }

    private void markFailureSignature() {
        upscaleFailedSignature = upscaleConfigSignature();
        lastUpscaleFailureMillis = System.currentTimeMillis();
    }

    private static String upscaleConfigSignature() {
        return Hyperion.config.upscaling_mode + ":" + Hyperion.config.upscale_render_scale_percent
                + ":" + Hyperion.config.fsr2_sharpness;
    }

    private boolean reject(String reason) {
        if (!reason.equals(lastUnavailableReason)) {
            Hyperion.LOGGER.info("Upscaling is using the native path: {}", reason);
            lastUnavailableReason = reason;
        }
        return false;
    }

    private static final class ReducedTarget extends RenderTarget {
        private ReducedTarget() {
            super(true);
        }
    }

    private static boolean isAllocated(RenderTarget target) {
        // Zero is the default framebuffer/texture name in OpenGL, not an
        // allocated render-target attachment. Vanilla uses -1 for unallocated
        // objects, but accepting zero here could exchange in the wrong FBO.
        return target.frameBufferId > 0 && target.getColorTextureId() > 0
                && (!target.useDepth || target.getDepthTextureId() > 0);
    }

    private static ReducedTarget createReducedTarget(int width, int height) {
        ReducedTarget target = new ReducedTarget();
        try {
            // Allocate separately from construction so a failed allocation can
            // still destroy any attachments that were already created.
            target.createBuffers(width, height, Minecraft.ON_OSX);
            if (!isAllocated(target) || target.width != width || target.height != height) {
                throw new IllegalStateException("Reduced render-target allocation returned an invalid target");
            }
            return target;
        } catch (RuntimeException | Error e) {
            try {
                target.destroyBuffers();
            } catch (RuntimeException | Error cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    private void clearFrameFields() {
        nativeTarget = null;
        nativeState = null;
        scaledState = null;
        scaledWidth = 0;
        scaledHeight = 0;
    }

    private static RenderTargetStateAccess access(RenderTarget target) {
        return (RenderTargetStateAccess) target;
    }
}
