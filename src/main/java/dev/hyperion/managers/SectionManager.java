package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.*;
import dev.hyperion.Hyperion;
import dev.hyperion.HyperionWorldRenderer;
import dev.hyperion.gl.RenderDevice;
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

import static dev.hyperion.Hyperion.LOGGER;

public class SectionManager {
    public static final int SECTION_SIZE = 32 + 16;

    //Sections should be grouped and batched into sizes of the count of sections in a region
    private final RegionManager regionManager;

    // Packed dense ids: (regionId << 8) | denseSectionSlot. Swap-remove updates
    // this map through RegionManager's SectionMoveListener.
    private final Long2IntOpenHashMap section2id = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap section2terrain = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap section2index = new Long2IntOpenHashMap();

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

    private static int quadCount(int[] quadCounts) {
        int total = 0;
        for (var facing : ModelQuadFacing.VALUES) {
            total += quadCounts[facing.ordinal()];
        }
        return total;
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
        NativeBuffer indexBuffer = sortOutput.getIndexBuffer();
        // Early exit
        if (indexBuffer == null) {
            return;
        }

        RenderSection section = sortOutput.render;
        long sectionKey = SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ());
        var quadCountData = this.translucencyQuadCounts.get(sectionKey);
        if (quadCountData == null) { // early exist if we don't have a section
            return;
        }

        // Quick dirty integrity check to prevent race condition crash because translucencyQuadCounts can be overridden by an already reprocessed chunk
        int totalQuads = quadCount(quadCountData);
        if (totalQuads * 6 * 4 != indexBuffer.getLength()) {
            LOGGER.error("ChunkSortOutput integrity check failed, aborting (totalQuads={};indexBuffer={})", totalQuads, indexBuffer.getLength() / 24);
            return;
        }

        int indexDataAddress;
        {
            // NativeBuffer length is bytes: six 32-bit indices per source
            // quad, but uploadIndexBuffer writes one 32-bit index per quad.
            int idxBufferLength = totalQuads;
            IntBuffer idxBuffer = indexBuffer.getDirectBuffer().asIntBuffer();

            indexDataAddress = this.section2index.get(sectionKey);
            if (indexDataAddress != -1 && !this.translucencyIndexArena.canReuse(indexDataAddress, idxBufferLength)) {
                this.section2index.remove(sectionKey);
                this.translucencyIndexArena.free(indexDataAddress);
                indexDataAddress = -1;
            }

            if (indexDataAddress == -1) {
                indexDataAddress = this.translucencyIndexArena.allocQuads(idxBufferLength);
                if (indexDataAddress == SegmentedManager.SIZE_LIMIT) {
                    LOGGER.error("Translucency index arena is out of memory; skipping section sort data");
                    return;
                }
            }

            this.section2index.put(sectionKey, indexDataAddress);

            long upload = translucencyIndexArena.upload(uploadStream, indexDataAddress, idxBufferLength);
            uploadIndexBuffer(idxBuffer, quadCountData, upload);
        }

        int sectionIdx = this.section2id.get(sectionKey);
        if (sectionIdx == -1) {
            // We shouldn't get there, section should be created by ChunkBuildOutput
            LOGGER.error("Got translucency data but no section found for {}", sectionKey);
            return;
        }

        long metadata = regionManager.setSectionData(sectionIdx);
        metadata += 32; // Go to translucency data offset
        MemoryUtil.memPutInt(metadata, indexDataAddress);
    }

    public void uploadChunkBuildResult(ChunkBuildOutput result) {
        var output = ((IRepackagedResult)result).getOutput();

        RenderSection section = result.render;
        int chunkX = section.getChunkX();
        int chunkY = section.getChunkY();
        int chunkZ = section.getChunkZ();
        long sectionKey = SectionPos.asLong(chunkX, chunkY, chunkZ);

        if (output == null) {
            deleteSection(sectionKey);
            return;
        }
        int quadCount = output.quads();
        if (quadCount == 0) {
            deleteSection(sectionKey);
            return;
        }

        // We need to store quadCount per ModelFacing to pad translucency sorting data
        var translucentData = result.meshes.get(DefaultTerrainRenderPasses.TRANSLUCENT);
        int oldTranslucentQuads = 0;
        int newTranslucentQuads = 0;
        if (translucentData != null) {
            int[] quadOffsets = translucencyQuadCounts.get(sectionKey);
            oldTranslucentQuads = quadOffsets == null ? 0 : quadCount(quadOffsets);
            if (quadOffsets == null) {
                quadOffsets = new int[]{0, 0, 0, 0, 0, 0, 0};
            }
            for (var facing : ModelQuadFacing.VALUES) {
                quadOffsets[facing.ordinal()] = translucentData.getVertexCounts()[facing.ordinal()] / 4;
            }
            newTranslucentQuads = quadCount(quadOffsets);

            translucencyQuadCounts.put(sectionKey, quadOffsets);
        }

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



        //Get the section id or allocate a new instance for it
        int sectionIdx = this.section2id.get(sectionKey);
        if (sectionIdx == -1) {
            sectionIdx = this.regionManager.allocateSection(
                    SectionPos.x(sectionKey), SectionPos.y(sectionKey), SectionPos.z(sectionKey));
            this.section2id.put(sectionKey, sectionIdx);
            if (this.worldRenderer != null) {
                this.worldRenderer.invalidateSectionVisibility(sectionIdx, sectionIdx);
            }
        }

        if (translucentData != null) {
            translucencyRegionTracker.update(sectionIdx >>> 8, oldTranslucentQuads, newTranslucentQuads);
        }

        long metadata = regionManager.setSectionData(sectionIdx);
        boolean hideSectionBitSet = this.hiddenSectionKeys.contains(sectionKey);
        Vector3i min  = output.min();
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
        //Only update the section if it is loaded
        if (sectionId != -1) {
            long metadata = this.regionManager.setSectionData(sectionId);
            MemoryUtil.memPutInt(metadata + 4, (MemoryUtil.memGetInt(metadata + 4)&~(1<<17))| (hide?1:0)<<17);
        }
    }

    public void deleteSection(RenderSection section) {
        deleteSection(SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ()));
    }

    private void deleteSection(long sectionKey) {
        int sectionIdx = this.section2id.remove(sectionKey);
        // Free arena entries even if another mapping is already inconsistent;
        // otherwise a stale map entry leaks GPU memory permanently.
        int terrainIndex = this.section2terrain.remove(sectionKey);
        if (terrainIndex != -1) {
            this.terrainAreana.free(terrainIndex);
        }
        int indexIdx = this.section2index.remove(sectionKey);
        if (indexIdx != -1) {
            this.translucencyIndexArena.free(indexIdx);
        }
        int[] quadOffsets = this.translucencyQuadCounts.remove(sectionKey);
        if (sectionIdx != -1) {
            this.regionManager.removeSection(sectionIdx);
            if (quadOffsets != null) {
                this.translucencyRegionTracker.remove(sectionIdx >>> 8, quadCount(quadOffsets));
            }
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
        if (!this.regionManager.regionExists(regionId)) return;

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




