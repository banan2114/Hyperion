package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.*;
import dev.hyperion.Hyperion;
import dev.hyperion.HyperionWorldRenderer;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.IHyperionWorldRendererGetter;
import dev.hyperion.sodiumCompat.IRepackagedResult;
import dev.hyperion.util.BufferArena;
import dev.hyperion.util.SegmentedManager;
import dev.hyperion.util.UploadingBufferStream;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkSortOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.util.NativeBuffer;
import net.minecraft.core.SectionPos;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;
import java.util.Arrays;

import static dev.hyperion.Hyperion.LOGGER;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.CHUNK_BUILD;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.CHUNK_SORT;

public class SectionManager {
    public static final int SECTION_SIZE = 32 + 16;

    //Sections should be grouped and batched into sizes of the count of sections in a region
    private final RegionManager regionManager;

    // Packed dense ids: (regionId << 8) | denseSectionSlot. Swap-remove updates
    // this map through RegionManager's SectionMoveListener.
    private final Long2IntOpenHashMap section2id = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap section2terrain = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap section2index = new Long2IntOpenHashMap();
    // The world key alone is not enough to validate an asynchronous result:
    // Sodium can delete a section and allocate a new RenderSection at the same
    // coordinates. Keep the owning object so stale results cannot write into
    // the replacement section (including a reused dense/region id).
    private final Long2ObjectOpenHashMap<RenderSection> sectionOwners = new Long2ObjectOpenHashMap<>();

    public final UploadingBufferStream uploadStream;
    public final BufferArena terrainAreana;
    public final BufferArena translucencyIndexArena;

    private final Long2ObjectOpenHashMap<int[]> translucencyQuadCounts = new Long2ObjectOpenHashMap<int[]>();
    private final TranslucencyRegionTracker translucencyRegionTracker;
    private final LongArrayList regionRemovalKeys = new LongArrayList();

    private final RenderDevice device;
    private final HyperionWorldRenderer worldRenderer;

    private final LongSet hiddenSectionKeys = new LongOpenHashSet();

    public SectionManager(RenderDevice device, long fallbackMemorySize, UploadingBufferStream uploadStream, int quadVertexSize, HyperionWorldRenderer worldRenderer) {
        int maxRegions = 50_000;

        this.device = device;
        this.uploadStream = uploadStream;
        this.worldRenderer = worldRenderer;
        this.translucencyRegionTracker = new TranslucencyRegionTracker(maxRegions);

        this.terrainAreana = new BufferArena(device, fallbackMemorySize, quadVertexSize);
        // A terrain quad occupies 4 * quadVertexSize bytes, while an index
        // quad occupies only 4 bytes. Give the index arena the same quad
        // capacity instead of allocating a second full geometry-sized buffer.
        long indexMemorySize = fallbackMemorySize / Math.max(1, quadVertexSize);
        this.translucencyIndexArena = new BufferArena(device, Math.max(4L, indexMemorySize), 1);
        this.regionManager = new RegionManager(device, maxRegions,
                maxRegions * SectionSlotTable.CAPACITY, uploadStream, worldRenderer::enqueueRegionSort);

        this.section2id.defaultReturnValue(-1);
        this.section2terrain.defaultReturnValue(-1);
        this.section2index.defaultReturnValue(-1);

        this.translucencyQuadCounts.defaultReturnValue(null);

        // A swap-remove changes only the dense id, not the world-space key.
        // Keep the external map in sync and invalidate both visibility slots so
        // temporal history cannot leak from the removed section to the moved one.
        this.regionManager.setSectionMoveListener((key, oldId, newId) -> {
            remapSectionId(this.section2id, key, oldId, newId);
            if (this.worldRenderer != null) {
                this.worldRenderer.invalidateSectionVisibility(oldId, newId);
            }
        });
    }

    static void remapSectionId(Long2IntOpenHashMap section2id, long key, int oldId, int newId) {
        // Do not resurrect a mapping which was already deleted during region
        // removal; only update the entry which still refers to the old slot.
        if (oldId >= 0 && section2id.get(key) == oldId) {
            section2id.put(key, newId);
        }
    }

    static int quadCount(int[] quadCounts) {
        if (quadCounts == null) {
            return 0;
        }
        int total = 0;
        for (var facing : ModelQuadFacing.VALUES) {
            total += quadCounts[facing.ordinal()];
        }
        return total;
    }

    static int[] translucencyCounts(int[] vertexCounts) {
        if (vertexCounts == null) {
            return null;
        }
        int[] result = new int[ModelQuadFacing.VALUES.length];
        for (var facing : ModelQuadFacing.VALUES) {
            result[facing.ordinal()] = vertexCounts[facing.ordinal()] / 4;
        }
        return result;
    }

    static void updateTranslucencyBookkeeping(Long2ObjectOpenHashMap<int[]> quadCounts,
                                               TranslucencyRegionTracker tracker,
                                               long sectionKey, int regionId,
                                               int[] oldCounts, int[] newCounts) {
        int newTotal = quadCount(newCounts);
        tracker.update(regionId, quadCount(oldCounts), newTotal);
        if (newTotal == 0) {
            quadCounts.remove(sectionKey);
        } else {
            quadCounts.put(sectionKey, newCounts);
        }
    }

    static boolean shouldReuseTranslucencyIndex(int[] oldCounts, int[] newCounts,
                                                 boolean reuseUploaded, int oldAddress) {
        return newCounts != null && quadCount(newCounts) > 0 && oldCounts != null
                && Arrays.equals(oldCounts, newCounts) && reuseUploaded && oldAddress != -1;
    }

    static boolean isStaleSortOutput(RenderSection section, int submitTime) {
        return section.isDisposed() || section.getLastUploadFrame() > submitTime;
    }

    static boolean isCurrentSectionOwner(Long2ObjectOpenHashMap<RenderSection> owners,
                                         long sectionKey, RenderSection section) {
        return owners.get(sectionKey) == section;
    }

    private boolean hasSectionAllocations(long sectionKey) {
        return this.section2id.get(sectionKey) != -1
                || this.section2terrain.get(sectionKey) != -1
                || this.section2index.get(sectionKey) != -1
                || this.translucencyQuadCounts.get(sectionKey) != null;
    }

    private void prepareSection(RenderSection section, long sectionKey) {
        RenderSection previous = this.sectionOwners.get(sectionKey);
        if (previous != section && (previous != null || hasSectionAllocations(sectionKey))) {
            // A new Sodium RenderSection at the same coordinates supersedes all
            // allocations belonging to the old object. An allocation without an
            // owner is just as unsafe to associate with a replacement section.
            deleteSection(sectionKey);
        }
        int oldId = this.section2id.get(sectionKey);
        if (oldId != -1 && !this.regionManager.isSectionValid(oldId, sectionKey)) {
            deleteSection(sectionKey);
        } else if (oldId == -1 && hasSectionAllocations(sectionKey)) {
            // Repair an orphaned allocation left by an interrupted/old delete
            // path before it can be associated with a reused section id.
            deleteSection(sectionKey);
        }
        this.sectionOwners.put(sectionKey, section);
    }

    private void clearTranslucencyIndexMetadata(int sectionIdx) {
        long metadata = this.regionManager.setSectionData(sectionIdx) + 32;
        MemoryUtil.memSet(metadata, -1, 16);
    }

    private void freeTranslucencyIndex(long sectionKey) {
        int address = this.section2index.remove(sectionKey);
        if (address == -1) {
            return;
        }
        int sectionIdx = this.section2id.get(sectionKey);
        if (sectionIdx != -1 && this.regionManager.isSectionValid(sectionIdx, sectionKey)) {
            // The shader must not keep using an address after its allocation is
            // released, including when a subsequent allocation fails.
            clearTranslucencyIndexMetadata(sectionIdx);
        }
        this.translucencyIndexArena.free(address);
    }

    public void uploadIndexBuffer(IntBuffer indexBuffer, int[] quadCountData, long upload) {
        int quadOffset = 0;
        for (var facing : ModelQuadFacing.VALUES) {
            int facingQuadCount = quadCountData[facing.ordinal()];
            int sourceIndex = quadOffset * 6;
            long destination = upload + (long) quadOffset * 4;
            for (int i = 0; i < facingQuadCount; i++) {
                // We only need 1 index out of 6 because we are working with quad indexes, also /4 because we have 4 vertices per quad
                int idx = (indexBuffer.get(sourceIndex) / 4) + quadOffset;
                MemoryUtil.memPutInt(destination, idx);
                sourceIndex += 6;
                destination += 4;
            }
            quadOffset += facingQuadCount;
        }
    }

    public void uploadChunkSort(ChunkSortOutput sortOutput) {
        RenderPerformanceProfiler.cpuStart(CHUNK_SORT);
        try {
            uploadChunkSortInternal(sortOutput);
        } finally {
            RenderPerformanceProfiler.cpuEnd(CHUNK_SORT);
        }
    }

    private void uploadChunkSortInternal(ChunkSortOutput sortOutput) {
        RenderSection section = sortOutput.render;
        long sectionKey = SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ());

        // These checks must precede every arena allocation. In particular, a
        // deleted section can have the same world key and a reused packed id as
        // its replacement; neither fact makes an old sort result valid.
        if (isStaleSortOutput(section, sortOutput.submitTime)
                || !isCurrentSectionOwner(this.sectionOwners, sectionKey, section)) {
            return;
        }
        int sectionIdx = this.section2id.get(sectionKey);
        if (sectionIdx == -1 || !this.regionManager.isSectionValid(sectionIdx, sectionKey)) {
            return;
        }

        NativeBuffer indexBuffer = sortOutput.getIndexBuffer();
        if (indexBuffer == null) {
            RenderPerformanceProfiler.recordSortOutput(0);
            return;
        }
        int[] quadCountData = this.translucencyQuadCounts.get(sectionKey);
        int totalQuads = quadCount(quadCountData);
        if (quadCountData == null || totalQuads <= 0) {
            RenderPerformanceProfiler.recordSortOutput(0);
            return;
        }

        // Quick dirty integrity check to prevent race condition crash because translucencyQuadCounts can be overridden by an already reprocessed chunk
        if (totalQuads * 6 * 4 != indexBuffer.getLength()) {
            RenderPerformanceProfiler.recordSortOutput(0);
            LOGGER.error("ChunkSortOutput integrity check failed, aborting (totalQuads={};indexBuffer={})", totalQuads, indexBuffer.getLength() / 24);
            return;
        }
        RenderPerformanceProfiler.recordSortOutput(totalQuads);

        int indexDataAddress;
        {
            // NativeBuffer length is bytes: six 32-bit indices per source
            // quad, but uploadIndexBuffer writes one 32-bit index per quad.
            int idxBufferLength = totalQuads;
            IntBuffer idxBuffer = indexBuffer.getDirectBuffer().asIntBuffer();

            indexDataAddress = this.section2index.get(sectionKey);
            if (indexDataAddress != -1 && !this.translucencyIndexArena.canReuse(indexDataAddress, idxBufferLength)) {
                freeTranslucencyIndex(sectionKey);
                indexDataAddress = -1;
            }

            if (indexDataAddress == -1) {
                indexDataAddress = this.translucencyIndexArena.allocQuads(idxBufferLength);
                if (indexDataAddress == SegmentedManager.SIZE_LIMIT) {
                    // freeTranslucencyIndex cleared a replaced pointer above;
                    // also clear a pre-existing sentinel when there was none.
                    clearTranslucencyIndexMetadata(sectionIdx);
                    LOGGER.error("Translucency index arena is out of memory; skipping section sort data");
                    return;
                }
            }

            this.section2index.put(sectionKey, indexDataAddress);

            long upload = translucencyIndexArena.upload(uploadStream, indexDataAddress, idxBufferLength);
            uploadIndexBuffer(idxBuffer, quadCountData, upload);
        }

        // All section lifecycle changes and result uploads happen on the
        // render thread. The owner/id checks above therefore remain valid
        // through this upload; a second check could otherwise free a replacement
        // section's allocation after Sodium has already changed the owner.
        long metadata = regionManager.setSectionData(sectionIdx);
        metadata += 32; // Go to translucency data offset
        MemoryUtil.memPutInt(metadata, indexDataAddress);
    }

    public void uploadChunkBuildResult(ChunkBuildOutput result) {
        RenderPerformanceProfiler.cpuStart(CHUNK_BUILD);
        try {
            uploadChunkBuildResultInternal(result);
        } finally {
            RenderPerformanceProfiler.cpuEnd(CHUNK_BUILD);
        }
    }

    private void uploadChunkBuildResultInternal(ChunkBuildOutput result) {
        RenderSection section = result.render;
        int chunkX = section.getChunkX();
        int chunkY = section.getChunkY();
        int chunkZ = section.getChunkZ();
        long sectionKey = SectionPos.asLong(chunkX, chunkY, chunkZ);
        if (isStaleSortOutput(section, result.submitTime)) {
            return;
        }
        RenderSection currentOwner = this.sectionOwners.get(sectionKey);
        if (currentOwner != null && currentOwner != section && !currentOwner.isDisposed()) {
            // Sodium disposes the old RenderSection before installing its
            // replacement. Never let an older object replace a live owner and
            // its allocations merely because its coordinates match.
            return;
        }
        prepareSection(section, sectionKey);

        var output = ((IRepackagedResult)result).getOutput();
        if (output == null || output.quads() == 0) {
            RenderPerformanceProfiler.recordBuildOutput(0);
            deleteSection(sectionKey);
            return;
        }
        int quadCount = output.quads();
        RenderPerformanceProfiler.recordBuildOutput(quadCount);

        // A missing translucent mesh is a real transition to no translucency,
        // not a reason to retain the previous mesh's counts and index buffer.
        var translucentMesh = result.meshes.get(DefaultTerrainRenderPasses.TRANSLUCENT);
        int[] oldQuadCounts = this.translucencyQuadCounts.get(sectionKey);
        int[] newQuadCounts = translucentMesh == null
                ? null : translucencyCounts(translucentMesh.getVertexCounts());

        int terrainAddress;
        {
            //Attempt to reuse the same memory
            terrainAddress = this.section2terrain.get(sectionKey);
            if (terrainAddress != -1 && !this.terrainAreana.canReuse(terrainAddress, quadCount)) {
                this.section2terrain.remove(sectionKey);
                this.terrainAreana.free(terrainAddress);
                terrainAddress = -1;
            }

            if (terrainAddress == -1) {
                terrainAddress = this.terrainAreana.allocQuads(quadCount);
            }

            if (terrainAddress == SegmentedManager.SIZE_LIMIT) {
                Hyperion.LOGGER.error("Terrain arena critically out of memory, expect issues with chunks!! " +
                        " quad_used: " + this.terrainAreana.getUsedMB() +
                        " physically used: " + this.terrainAreana.getMemoryUsed() +
                        " limit: " + ((IHyperionWorldRendererGetter)(SodiumWorldRenderer.instance())).getRenderer().getMaxGeometryMemory());

                deleteSection(sectionKey);
                return;
            }

            this.section2terrain.put(sectionKey, terrainAddress);

            var geometry = output.geometry();
            long geometryUpload = terrainAreana.upload(uploadStream, terrainAddress, quadCount);
            MemoryUtil.memCopy(MemoryUtil.memAddress(geometry.getDirectBuffer()), geometryUpload, geometry.getLength());
        }

        // Get the section id or allocate a new instance for it. prepareSection
        // has already rejected an id which now belongs to another world key.
        int oldSectionIdx = this.section2id.get(sectionKey);
        int sectionIdx = oldSectionIdx;
        if (sectionIdx == -1) {
            sectionIdx = this.regionManager.allocateSection(
                    SectionPos.x(sectionKey), SectionPos.y(sectionKey), SectionPos.z(sectionKey));
            this.section2id.put(sectionKey, sectionIdx);
            if (this.worldRenderer != null) {
                this.worldRenderer.invalidateSectionVisibility(sectionIdx, sectionIdx);
            }
        }

        // Sodium can reuse an existing index allocation only when it explicitly
        // reuses the uploaded translucent data. Every other mesh transition
        // invalidates the old pointer before the subsequent sort result arrives.
        boolean reuseIndex = oldSectionIdx == sectionIdx && shouldReuseTranslucencyIndex(
                oldQuadCounts, newQuadCounts, result.isReusingUploadedIndexData(), this.section2index.get(sectionKey));

        // prepareSection removes all old state when an owner or packed id
        // changes. Consequently old counts and the new region id always belong
        // to the same section generation; only a newly allocated id has none.
        int[] previousCounts = oldSectionIdx == sectionIdx ? oldQuadCounts : null;
        updateTranslucencyBookkeeping(this.translucencyQuadCounts, this.translucencyRegionTracker,
                sectionKey, sectionIdx >>> 8, previousCounts, newQuadCounts);

        // The helper replaces rather than mutates the array: a stale sort result
        // must not observe a mixture of old and new per-facing counts.
        if (!reuseIndex) {
            freeTranslucencyIndex(sectionKey);
        }

        long metadata = regionManager.setSectionData(sectionIdx);
        boolean hideSectionBitSet = this.hiddenSectionKeys.contains(sectionKey);
        Vector3i min = output.min();
        Vector3i size = output.size();

        //bits 18->26 taken by section id (used for translucency sorting/rendering)
        // 26->32 is free
        int px = chunkX<<8 | size.x<<4 | min.x;
        // setSectionData above validated the packed id; the low byte is already
        // the dense section id required by the shader.
        int py = (chunkY&0x1FF)<<8 | size.y<<4 | min.y | (hideSectionBitSet?1<<17:0) | ((sectionIdx & 0xFF)<<18);
        int pz = chunkZ<<8 | size.z<<4 | min.z;
        int pw = terrainAddress;
        MemoryUtil.memPutInt(metadata, px);
        MemoryUtil.memPutInt(metadata + 4, py);
        MemoryUtil.memPutInt(metadata + 8, pz);
        MemoryUtil.memPutInt(metadata + 12, pw);
        metadata += 4*4;

        //Write the geometry offsets, packed into ints
        var offsets = output.offsets();
        for (int i = 0; i < 4; i++) {
            int geo = Short.toUnsignedInt(offsets[i*2])|(Short.toUnsignedInt(offsets[i*2+1])<<16);
            MemoryUtil.memPutInt(metadata, geo);
            metadata += 4;
        }
        if (!reuseIndex) {
            // The shader uses -1 to select quad order. Clear the complete tail,
            // including the sentinel used by newly grown section storage.
            MemoryUtil.memSet(metadata, -1, 16);
        }
    }

    public void setHideBit(int x, int y, int z, boolean hide) {
        long sectionKey = SectionPos.asLong(x, y, z);

        if (hide) {
            //Do a fast return if it was already hidden
            if (!this.hiddenSectionKeys.add(sectionKey)) {
                return;
            }
        } else {
            //Do a fast return if the section was not hidden
            if (!this.hiddenSectionKeys.remove(sectionKey)) {
                return;
            }
        }

        int sectionId = this.section2id.get(sectionKey);
        //Only update the section if it is loaded and still owns this world key
        if (sectionId != -1 && this.regionManager.isSectionValid(sectionId, sectionKey)) {
            long metadata = this.regionManager.setSectionData(sectionId);
            MemoryUtil.memPutInt(metadata + 4, (MemoryUtil.memGetInt(metadata + 4)&~(1<<17))| (hide?1:0)<<17);
        }
    }

    public void deleteSection(RenderSection section) {
        long sectionKey = SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ());
        RenderSection owner = this.sectionOwners.get(sectionKey);
        // A delayed delete from an old RenderSection must not delete the new
        // section which has already reused the same coordinates.
        if (owner != null && owner != section) {
            return;
        }
        deleteSection(sectionKey);
    }

    private void deleteSection(long sectionKey) {
        int sectionIdx = this.section2id.get(sectionKey);
        boolean validSection = sectionIdx != -1
                && this.regionManager.isSectionValid(sectionIdx, sectionKey);
        this.sectionOwners.remove(sectionKey);

        // Free arena entries even if another mapping is already inconsistent;
        // otherwise a stale map entry leaks GPU memory permanently. Keep the
        // packed id until freeTranslucencyIndex has cleared its shader pointer.
        int terrainIndex = this.section2terrain.remove(sectionKey);
        if (terrainIndex != -1) {
            this.terrainAreana.free(terrainIndex);
        }
        freeTranslucencyIndex(sectionKey);
        this.section2id.remove(sectionKey);
        int[] quadOffsets = this.translucencyQuadCounts.remove(sectionKey);
        if (validSection) {
            if (quadOffsets != null) {
                // Remove the old region contribution before removing/swapping
                // the section, so a reused region id cannot inherit it.
                this.translucencyRegionTracker.remove(sectionIdx >>> 8, quadCount(quadOffsets));
            }
            this.regionManager.removeSection(sectionIdx);
            if (this.worldRenderer != null) {
                this.worldRenderer.invalidateSectionVisibility(sectionIdx, sectionIdx);
            }
        }
    }

    public void destroy() {
        this.regionManager.destroy();
        this.section2id.clear();
        this.section2terrain.clear();
        this.section2index.clear();
        this.sectionOwners.clear();
        this.translucencyQuadCounts.clear();
        this.translucencyRegionTracker.clear();
        this.hiddenSectionKeys.clear();
        this.terrainAreana.delete();
        this.translucencyIndexArena.delete();
    }

    public void commitChanges() {
        this.regionManager.commitChanges();
    }

    public RegionManager getRegionManager() {
        return regionManager;
    }

    public boolean hasTranslucentSections(int regionId) {
        return this.translucencyRegionTracker.hasTranslucentSections(regionId);
    }

    public void removeRegionById(int regionId) {
        if (!this.regionManager.regionExists(regionId)) {
            // The region may already have been removed by the last section
            // deletion. Do not leave its old total to leak into a reused id.
            if (regionId >= 0 && regionId < this.regionManager.maxRegions()) {
                this.translucencyRegionTracker.clearRegion(regionId);
            }
            return;
        }

        // A region has 256 possible positions, but usually far fewer occupied
        // sections. Collect the real keys first because swap-remove changes the
        // dense ids while the region is being torn down.
        this.regionRemovalKeys.clear();
        this.regionManager.collectSectionKeys(regionId, this.regionRemovalKeys);
        for (int i = 0; i < this.regionRemovalKeys.size(); i++) {
            this.deleteSection(this.regionRemovalKeys.getLong(i));
        }
        this.regionRemovalKeys.clear();

        if (!this.regionManager.regionExists(regionId)) {
            this.translucencyRegionTracker.clearRegion(regionId);
        }
    }
}




