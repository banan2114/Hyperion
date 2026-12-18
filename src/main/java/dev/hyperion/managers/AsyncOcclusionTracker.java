package dev.hyperion.managers;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import dev.hyperion.sodiumCompat.IRenderSectionExtension;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkUpdateType;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionFlags;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static java.lang.Thread.MAX_PRIORITY;

public class AsyncOcclusionTracker {
    private final OcclusionCuller occlusionCuller;
    private final Thread cullThread;
    private final Level world;

    private volatile boolean running = true;
    private final AtomicBoolean deleted = new AtomicBoolean();
    private volatile int frame = 0;
    private volatile Viewport viewport = null;

    private final Semaphore framesAhead = new Semaphore(0);

    private static final TextureAtlasSprite[] EMPTY_SPRITES = new TextureAtlasSprite[0];

    private final AtomicReference<List<RenderSection>> atomicBfsResult = new AtomicReference<>();
    private final AtomicReference<List<RenderSection>> blockEntitySectionsRef = new AtomicReference<>(Collections.emptyList());
    private final AtomicReference<TextureAtlasSprite[]> visibleAnimatedSpritesRef = new AtomicReference<>();

    private final ConcurrentLinkedQueue<List<RenderSection>> chunkUpdatesPool = new ConcurrentLinkedQueue<>();
    private final Set<TextureAtlasSprite> animatedSpriteSet = new HashSet<>();
    private final OcclusionCuller.Visitor visitor = this::visitSection;
    private int visibleGeometryCount;

    private Viewport visitorViewport;
    private SectionPos visitorChunkCoord;
    private List<RenderSection> visitorChunkUpdates;
    private List<RenderSection> visitorBlockEntitySections;
    private Set<TextureAtlasSprite> visitorAnimatedSprites;
    private List<RenderSection> blockEntitySectionsBuffer = new ArrayList<>();

    private final Map<ChunkUpdateType, ArrayDeque<RenderSection>> outputRebuildQueue;

    private final float renderDistance;
    private volatile long iterationTimeMillis;
    private volatile boolean shouldUseOcclusionCulling = true;

    private volatile int chunkVisibilityCount = 0;

    public AsyncOcclusionTracker(int renderDistance, Long2ReferenceMap<RenderSection> sections, Level world, Map<ChunkUpdateType, ArrayDeque<RenderSection>> outputRebuildQueue) {
        this.occlusionCuller = new OcclusionCuller(sections, world);
        this.renderDistance = renderDistance * 16f;
        this.outputRebuildQueue = outputRebuildQueue;
        this.world = world;

        this.cullThread = new Thread(this::run);
        this.cullThread.setName("Cull thread");
        this.cullThread.setPriority(MAX_PRIORITY);
        this.cullThread.start();
    }

    private void run() {
        while (running) {
            framesAhead.acquireUninterruptibly();
            if (!running) break;
            long startTime = System.nanoTime();

            final boolean animateVisibleSpritesOnly = SodiumClientMod.options().performance.animateOnlyVisibleTextures;
            List<RenderSection> chunkUpdates = chunkUpdatesPool.poll();
            if (chunkUpdates == null) {
                chunkUpdates = new ArrayList<>();
            } else {
                chunkUpdates.clear();
            }
            List<RenderSection> blockEntitySections = blockEntitySectionsBuffer;
            blockEntitySections.clear();
            if (animateVisibleSpritesOnly) {
                animatedSpriteSet.clear();
            }

            visitorViewport = viewport;
            visitorChunkCoord = visitorViewport.getChunkCoord();
            visitorChunkUpdates = chunkUpdates;
            visitorBlockEntitySections = blockEntitySections;
            visitorAnimatedSprites = animateVisibleSpritesOnly ? animatedSpriteSet : null;
            visibleGeometryCount = 0;

            frame++;
            float searchDistance = this.getSearchDistance();
            boolean useOcclusionCulling = this.shouldUseOcclusionCulling;
            try {
                this.occlusionCuller.findVisible(visitor, visitorViewport, searchDistance, useOcclusionCulling, frame);
            } catch (Throwable e) {
                System.err.println("Error doing traversal");
                e.printStackTrace();
            }

            if (!chunkUpdates.isEmpty()) {
                var previous = atomicBfsResult.getAndSet(chunkUpdates);
                if (previous != null) {
                    // The previous result was never consumed by update(), so it is safe to recycle it.
                    for (var section : previous) {
                        if (section.isDisposed())
                            continue;
                        ((IRenderSectionExtension) section).isSeen(false);
                    }
                    previous.clear();
                    chunkUpdatesPool.offer(previous);
                }
            } else {
                chunkUpdatesPool.offer(chunkUpdates);
            }
            this.chunkVisibilityCount = visibleGeometryCount;
            if (blockEntitySections.isEmpty()) {
                blockEntitySectionsRef.set(Collections.emptyList());
            } else {
                blockEntitySectionsRef.set(blockEntitySections);
                // Do not reuse a published list: the render thread may still be reading it.
                blockEntitySectionsBuffer = new ArrayList<>();
            }
            if (animateVisibleSpritesOnly) {
                visibleAnimatedSpritesRef.set(animatedSpriteSet.isEmpty()
                        ? EMPTY_SPRITES
                        : animatedSpriteSet.toArray(EMPTY_SPRITES));
            } else {
                visibleAnimatedSpritesRef.set(null);
            }
            iterationTimeMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime);
        }
    }

    private void visitSection(RenderSection section) {
        if (section.getPendingUpdate() != null && section.getTaskCancellationToken() == null) {
            if (!((IRenderSectionExtension) section).isSubmittedRebuild() && !((IRenderSectionExtension) section).isSeen()) {
                ((IRenderSectionExtension) section).isSeen(true);
                visitorChunkUpdates.add(section);
            }
        }

        int flags = section.getFlags();
        if ((flags & (1 << RenderSectionFlags.HAS_BLOCK_GEOMETRY)) != 0) {
            visibleGeometryCount++;
        }

        boolean checkBlockEntities = (flags & (1 << RenderSectionFlags.HAS_BLOCK_ENTITIES)) != 0;
        boolean checkAnimatedSprites = visitorAnimatedSprites != null
                && (flags & (1 << RenderSectionFlags.HAS_ANIMATED_SPRITES)) != 0;
        SectionPos position = checkBlockEntities || checkAnimatedSprites ? section.getPosition() : null;
        if (checkBlockEntities && position.closerThan(visitorChunkCoord, 33)) {
            visitorBlockEntitySections.add(section);
        }
        if (checkAnimatedSprites && position.closerThan(visitorChunkCoord, 33)) {
            var animatedSprites = section.getAnimatedSprites();
            if (animatedSprites != null) {
                Collections.addAll(visitorAnimatedSprites, animatedSprites);
            }
        }
    }

    public final void update(Viewport viewport, Camera camera, boolean spectator) {
        if (!running) {
            return;
        }
        this.shouldUseOcclusionCulling = this.shouldUseOcclusionCulling(camera, spectator);

        this.viewport = viewport;

        if (framesAhead.availablePermits() < 5) {//This stops a runaway when the traversal time is greater than frametime
            framesAhead.release();
        }

        var bfsResult = atomicBfsResult.getAndSet(null);
        if (bfsResult != null) {
            for (var section : bfsResult) {
                if (section.isDisposed())
                    continue;
                var type = section.getPendingUpdate();
                if (type != null && section.getTaskCancellationToken() == null) {
                    var queue = outputRebuildQueue.get(type);
                    if (queue.size() < type.getMaximumQueueSize()) {
                        ((IRenderSectionExtension) section).isSubmittedRebuild(true);
                        queue.add(section);
                    }
                }
                //Reset that the section has not been seen (whether its been submitted to the queue or not)
                ((IRenderSectionExtension) section).isSeen(false);
            }
            bfsResult.clear();
            chunkUpdatesPool.offer(bfsResult);
        }
    }

    public void delete() {
        if (!deleted.compareAndSet(false, true)) {
            return;
        }
        running = false;
        // Wake a worker waiting for its next frame. A worker already inside
        // traversal is allowed to finish, then observes running == false.
        framesAhead.release(1000);
        boolean interrupted = false;
        while (true) {
            try {
                cullThread.join();
                break;
            } catch (InterruptedException e) {
                // Do not tear down renderer state while this thread is alive.
                interrupted = true;
            }
        }
        clearPendingResults();
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void clearPendingResults() {
        resetAndClear(atomicBfsResult.getAndSet(null));
        List<RenderSection> pooled;
        while ((pooled = chunkUpdatesPool.poll()) != null) {
            resetAndClear(pooled);
        }
        blockEntitySectionsRef.set(Collections.emptyList());
        visibleAnimatedSpritesRef.set(null);
        blockEntitySectionsBuffer.clear();
        animatedSpriteSet.clear();
        visitorViewport = null;
        visitorChunkCoord = null;
        visitorChunkUpdates = null;
        visitorBlockEntitySections = null;
        visitorAnimatedSprites = null;
    }

    private static void resetAndClear(List<RenderSection> sections) {
        if (sections == null) {
            return;
        }
        for (RenderSection section : sections) {
            if (!section.isDisposed()) {
                ((IRenderSectionExtension) section).isSeen(false);
            }
        }
        if (!sections.isEmpty()) {
            sections.clear();
        }
    }


    private float getSearchDistance() {
        return renderDistance;
    }

    private float getSearchDistance2() {
        float distance;
        if (SodiumClientMod.options().performance.useFogOcclusion) {
            distance = this.getEffectiveRenderDistance();
        } else {
            distance = this.getRenderDistance();
        }

        return distance;
    }

    private boolean shouldUseOcclusionCulling(Camera camera, boolean spectator) {
        if (spectator) {
            BlockPos origin = camera.getBlockPosition();
            if (this.world.getBlockState(origin).isSolidRender(this.world, origin)) {
                return false;
            }
        }
        return Minecraft.getInstance().smartCull;
    }

    private float getEffectiveRenderDistance() {
        float[] color = RenderSystem.getShaderFogColor();
        float distance = RenderSystem.getShaderFogEnd();
        float renderDistance = this.getRenderDistance();
        return !Mth.equal(color[3], 1.0F) ? renderDistance : Math.min(renderDistance, distance + 0.5F);
    }

    private float getRenderDistance() {
        return (float)this.renderDistance;
    }

    public int getFrame() {
        return frame;
    }

    public List<RenderSection> getLatestSectionsWithEntities() {
        return blockEntitySectionsRef.get();
    }

    @Nullable
    public TextureAtlasSprite[] getVisibleAnimatedSprites() {
        return visibleAnimatedSpritesRef.get();
    }

    public long getIterationTime() {
        return this.iterationTimeMillis;
    }

    public int[] getBuildQueueSizes() {
        var ret = new int[this.outputRebuildQueue.size()];
        for (var type : ChunkUpdateType.values()) {
            ret[type.ordinal()] = this.outputRebuildQueue.get(type).size();
        }
        return ret;
    }

    public int getLastVisibilityCount() {
        return this.chunkVisibilityCount;
    }
}
