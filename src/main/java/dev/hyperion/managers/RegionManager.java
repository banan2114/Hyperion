package dev.hyperion.managers;


import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import dev.hyperion.Hyperion;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.IDeviceMappedBuffer;
import dev.hyperion.util.IdProvider;
import dev.hyperion.util.UploadingBufferStream;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.core.SectionPos;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.function.Consumer;

//8x4x8
public class RegionManager {
    public static final int MAX_TRANSFORMATION_SIZE_BITS = 10;
    public static final int MAX_TRANSFORMATION_COUNT = (1<<MAX_TRANSFORMATION_SIZE_BITS);

    private static final boolean SAFETY_CHECKS = Hyperion.IS_DEBUG;
    public static final int META_SIZE = 16;
    private static final int MAX_SECTION_UPLOAD_RUNS = 8;

    private static final int TOTAL_SECTION_META_SIZE = SectionManager.SECTION_SIZE * 256;

    private final IDeviceMappedBuffer regionBuffer;
    private IDeviceMappedBuffer sectionBuffer;
    private final long sectionBufferSize;
    private final RenderDevice device;
    private final UploadingBufferStream uploadStream;

    private final Long2IntOpenHashMap regionTransformationIdMapping = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap regionMap = new Long2IntOpenHashMap();
    private final IdProvider idProvider = new IdProvider();
    private final Region[] regions;

    private final ArrayDeque<Region> dirtyRegions = new ArrayDeque<>();

    private final Consumer<Integer> regionUploadCallback;

    public RegionManager(RenderDevice device, int maxRegions, int maxSections, UploadingBufferStream uploadStream, Consumer<Integer> regionUploaded) {
        this.regionMap.defaultReturnValue(-1);
        this.device = device;
        this.regionBuffer = device.createDeviceOnlyMappedBuffer((long) maxRegions * META_SIZE);
        this.sectionBufferSize = (long) maxSections * SectionManager.SECTION_SIZE;
        this.uploadStream = uploadStream;
        this.regions = new Region[maxRegions];
        this.regionUploadCallback = regionUploaded;
    }

    private IDeviceMappedBuffer ensureSectionBuffer() {
        if (this.sectionBuffer == null) {
            this.sectionBuffer = this.device.createDeviceOnlyMappedBuffer(this.sectionBufferSize);
        }
        return this.sectionBuffer;
    }

    public void delete() {
        this.regionBuffer.delete();
        if (this.sectionBuffer != null) {
            this.sectionBuffer.delete();
            this.sectionBuffer = null;
        }
    }

    //Commits all the pending region changes to the gpu
    public void commitChanges() {
        if (this.dirtyRegions.isEmpty())
            return;

        while (!this.dirtyRegions.isEmpty()) {
            var region = this.dirtyRegions.pop();
            region.isDirty = false;

            //If the region was removed, check if a new region took its place, if it has, no furthure action is needed
            // as the new region will override the old regions data
            if (region.isRemoved) {
                if (this.regions[region.id] == null) {
                    //There is no region that has replaced the old one at the id so we need to clear the region metadata
                    // to prevent the gpu from rendering arbitary data
                    long regionUpload = this.uploadStream.upload(this.regionBuffer, (long) region.id * META_SIZE, META_SIZE);
                    MemoryUtil.memSet(regionUpload, -1, META_SIZE);

                    long sectionUpload = this.uploadStream.upload(this.ensureSectionBuffer(),
                            (long) region.id * TOTAL_SECTION_META_SIZE,
                            TOTAL_SECTION_META_SIZE);
                    MemoryUtil.memSet(sectionUpload, 0, TOTAL_SECTION_META_SIZE);
                }
            } else {
                // Upload only metadata and section slots that actually changed.
                if (region.metadataDirty) {
                    long regionUpload = this.uploadStream.upload(this.regionBuffer, (long) region.id * META_SIZE, META_SIZE);
                    this.setRegionMetadata(regionUpload, region);
                    region.metadataDirty = false;
                }

                if (region.sectionsDirty) {
                    if (region.dirtySections == null
                            || region.dirtySections.cardinality() == 256
                            || countSectionRuns(region.dirtySections) > MAX_SECTION_UPLOAD_RUNS) {
                        // A full upload is cheaper than dozens of tiny, scattered GL copies.
                        this.uploadSections(region, 0, 255);
                    } else {
                        int first = region.dirtySections.nextSetBit(0);
                        while (first >= 0) {
                            int last = first;
                            while (last + 1 < 256 && region.dirtySections.get(last + 1)) {
                                last++;
                            }
                            this.uploadSections(region, first, last);
                            region.dirtySections.clear(first, last + 1);
                            first = region.dirtySections.nextSetBit(0);
                        }
                    }
                    region.sectionsDirty = false;
                }

                this.regionUploadCallback.accept(region.id);
            }
            region.metadataDirty = false;
            region.sectionsDirty = false;
            if (region.dirtySections != null) {
                region.dirtySections.clear();
            }
        }
    }

    private void uploadSections(Region region, int first, int last) {
        long sectionOffset = (long) first * SectionManager.SECTION_SIZE;
        long size = (long) (last - first + 1) * SectionManager.SECTION_SIZE;
        long sectionUpload = this.uploadStream.upload(this.ensureSectionBuffer(),
                (long) region.id * TOTAL_SECTION_META_SIZE + sectionOffset,
                size);
        MemoryUtil.memCopy(region.sectionData + sectionOffset, sectionUpload, size);
    }

    private static int countSectionRuns(BitSet sections) {
        int runs = 0;
        int first = sections.nextSetBit(0);
        while (first >= 0) {
            runs++;
            int last = first;
            while (last + 1 < 256 && sections.get(last + 1)) {
                last++;
            }
            first = sections.nextSetBit(last + 1);
        }
        return runs;
    }

    private void setRegionMetadata(long upload, Region region) {
        if (region.geometryDirty) {
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxZ = Integer.MIN_VALUE;
            int lastIdx = 0;
            for (int i = 0; i < 256; i++) {
                if (region.pos2id[i] == -1) continue;//Skip over empty sections
                int x = i&7;
                int y = i>>>6;
                int z = (i>>>3)&7;
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
                lastIdx = i;
            }

            long size = (long)(maxY-minY)<<62 | (long)(maxX-minX)<<59 | (long)(maxZ-minZ)<<56;
            long count = (long)(lastIdx)<<48;
            long x = ((((long) region.rx <<3)+minX)&((1<<24)-1))<<24;
            long y = ((((long) region.ry <<2)+minY)&((1<<24)-1))<<0;
            long z = ((((long) region.rz <<3)+minZ)&((1<<24)-1))<<(64-24);
            region.metadataA = size|count|x|y;
            region.metadataZ = z;
            region.geometryDirty = false;
        }

        long transformationId = (((long)region.transformationId)<<(64-24-MAX_TRANSFORMATION_SIZE_BITS));
        MemoryUtil.memPutLong(upload, region.metadataA);
        MemoryUtil.memPutLong(upload+8, region.metadataZ | transformationId);
    }

    public int getSectionRefId(int section) {
        var region = this.regions[section >>> 8];
        int id = region.pos2id[section&0xFF];
        if (id<0 || id>=256) {
            throw new IllegalStateException();
        }
        return id;
    }

    //Returns a pointer to where the section data can be read or updated
    // it has a lifetime of until any other function call to this class instance
    // will mark the region as dirty and needing an update
    public long setSectionData(int sectionId) {
        var region = this.regions[sectionId >>> 8];
        sectionId &= 0xFF;
        sectionId = region.pos2id[sectionId];
        if (sectionId<0 || sectionId>=256) {
            throw new IllegalStateException();
        }
        this.markSectionDirty(region, sectionId);
        return region.sectionData + (sectionId * SectionManager.SECTION_SIZE);
    }

    public void removeSection(int sectionId) {
        var region = this.regions[sectionId >>> 8];
        sectionId &= 0xFF;
        if (region == null) {
            throw new IllegalStateException("Region is null");
        }
        int sectionPos = sectionId;
        sectionId = region.pos2id[sectionId];

        //Set the metadata of the section to empty
        MemoryUtil.memSet(region.sectionData + (long) sectionId * SectionManager.SECTION_SIZE, 0, SectionManager.SECTION_SIZE);
        region.pos2id[sectionPos] = (short) -1;
        region.id2pos[sectionId] = (short) -1;
        region.verifyIntegrity();

        int endId = --region.count;
        //If the endId is not the sectionId we need to move whatever was at the end to the new position
        if (endId != sectionId) {
            int oldPos = region.id2pos[endId];
            if (oldPos == -1) {
                throw new IllegalStateException();
            }
            //Copy the data from the last element to the now vacant slot
            MemoryUtil.memCopy(region.sectionData + (long) endId * SectionManager.SECTION_SIZE, region.sectionData + (long) sectionId * SectionManager.SECTION_SIZE, SectionManager.SECTION_SIZE);
            MemoryUtil.memSet(region.sectionData + (long) endId * SectionManager.SECTION_SIZE, 0, SectionManager.SECTION_SIZE);

            if (region.id2pos[endId] == -1 || region.pos2id[oldPos] == -1) {
                throw new IllegalStateException();
            }

            region.id2pos[endId] = (short) -1;
            region.pos2id[oldPos] = (short) -1;
            region.id2pos[sectionId] = (short) oldPos;
            region.pos2id[oldPos] = (short) sectionId;


            //TODO:FIXME! the issue is that the internal tracking id needs to be updated, that is the id to the section
            // needs to change
            // to the region needs to change

            long ptr = region.sectionData + (long) sectionId * SectionManager.SECTION_SIZE + 4;
            int data = MemoryUtil.memGetInt(ptr);
            data &= ~(0xFF<<18);
            data |= sectionId<<18;
            MemoryUtil.memPutInt(ptr, data);

            region.verifyIntegrity();
        }



        region.geometryDirty = true;
        if (region.count == 0) {
            //Remove the region and mark it as removed
            region.isRemoved = true;
            region.delete();
            this.regions[region.id] = null;
            this.idProvider.release(region.id);
            this.regionMap.remove(region.key);
            this.markDirty(region);
        } else {
            this.markRegionMetadataDirty(region);
            this.markSectionDirty(region, sectionId);
            if (endId != sectionId) {
                this.markSectionDirty(region, endId);
            }
        }
        region.verifyIntegrity();
    }

    public int allocateSection(int sectionX, int sectionY, int sectionZ) {
        long regionKey = SectionPos.asLong(sectionX>>3, sectionY>>2, sectionZ>>3);
        int regionId = this.regionMap.get(regionKey);
        if (regionId == -1) {
            regionId = this.idProvider.provide();
            this.regionMap.put(regionKey, regionId);
        }

        //The region doesnt exist so we must create a new one
        if (this.regions[regionId] == null) {
            this.regions[regionId] = new Region(regionId, sectionX>>3, sectionY>>2, sectionZ>>3);
            this.regions[regionId].transformationId = this.regionTransformationIdMapping.get(regionKey);
        }
        var region = this.regions[regionId];

        int sectionKey = ((sectionY & 3) << 6 | sectionX & 7 | (sectionZ & 7) << 3);
        int sectionId = region.count++;
        if (region.pos2id[sectionKey] != -1 || region.id2pos[sectionId] != -1) {
            throw new IllegalStateException("Section id not free!");
        }

        region.pos2id[sectionKey] = (short) sectionId;
        region.id2pos[sectionId] = (short) sectionKey;
        region.geometryDirty = true;


        this.markRegionMetadataDirty(region);
        this.markSectionDirty(region, sectionId);

        region.verifyIntegrity();
        return sectionKey | (regionId << 8);
    }

    // Adds the region to the dirty list if it wasnt already in it.
    private void enqueueDirty(Region region) {
        if (region.isDirty)
            return;
        region.isDirty = true;
        this.dirtyRegions.add(region);
    }

    // Full-region dirty state, used when a region is removed.
    private void markDirty(Region region) {
        region.metadataDirty = true;
        region.sectionsDirty = true;
        if (region.dirtySections == null) {
            region.dirtySections = new BitSet(256);
        }
        region.dirtySections.set(0, 256);
        this.enqueueDirty(region);
    }

    private void markRegionMetadataDirty(Region region) {
        region.metadataDirty = true;
        this.enqueueDirty(region);
    }

    private void markSectionDirty(Region region, int sectionId) {
        region.sectionsDirty = true;
        if (region.dirtySections == null) {
            region.dirtySections = new BitSet(256);
        }
        region.dirtySections.set(sectionId);
        this.enqueueDirty(region);
    }

    public int regionCount() {
        return this.regionMap.size();
    }

    public int maxRegions() {
        return this.regions.length;
    }

    public int maxRegionIndex() {
        return this.idProvider.maxIndex();
    }

    public boolean regionExists(int regionId) {
        return this.regions[regionId] != null;
    }

    public boolean isRegionVisible(Viewport frustum, int regionId) {
        var region = this.regions[regionId];
        if (region == null) {
            return false;
        } else {
            return frustum.isBoxVisible((region.rx<<7)+(1<<6),(region.ry<<6)+(1<<5), (region.rz<<7)+(1<<6), 1<<6, 1<<5, 1<<6);
        }
    }

    public int distance(int regionId, int camChunkX, int camChunkY, int camChunkZ) {
        var region = this.regions[regionId];
        return  (Math.abs((region.rx<<3)+4-camChunkX)+
                Math.abs((region.ry<<2)+2-camChunkY)+
                Math.abs((region.rz<<3)+4-camChunkZ)+
                Math.abs((region.rx<<3)+3-camChunkX)+
                Math.abs((region.ry<<2)+1-camChunkY)+
                Math.abs((region.rz<<3)+3-camChunkZ))>>1;
    }

    public boolean withinSquare(int dist, int regionId, int camChunkX, int camChunkY, int camChunkZ) {
        var region = this.regions[regionId];
        return  Math.abs((region.rx<<3)+4-camChunkX)<=dist &&
                Math.abs((region.ry<<2)+2-camChunkY)<=dist &&
                Math.abs((region.rz<<3)+4-camChunkZ)<=dist;
    }

    public boolean isRegionInACameraAxis(int regionId, double camX, double camY, double camZ) {
        var region = this.regions[regionId];
        //TODO: also account for region area instead of entire region
        return (region.rx<<7 <= camX && camX <= ((region.rx+1)<<7)) ||
               (region.ry<<6 <= camY && camY <= ((region.ry+1)<<6)) ||
               (region.rz<<7 <= camZ && camZ <= ((region.rz+1)<<7));
    }

    public long getRegionBufferAddress() {
        return this.regionBuffer.getDeviceAddress();
    }

    public long getSectionBufferAddress() {
        return this.sectionBuffer == null ? 0 : this.sectionBuffer.getDeviceAddress();
    }

    public long regionIdToKey(int regionId) {
        if (this.regions[regionId] == null) {
            throw new IllegalStateException();
        }
        return this.regions[regionId].key;
    }

    public void setRegionTransformId(int x, int y, int z, int id) {
        if (id < 0 || id >= MAX_TRANSFORMATION_COUNT) {
            throw new IllegalArgumentException("Transformation id out of bounds");
        }
        long regionKey = SectionPos.asLong(x, y, z);
        int oldId = this.regionTransformationIdMapping.put(regionKey, id);
        if (oldId != id) {
            //The region has a new id so need to set and propagate the data
            int regionId = this.regionMap.get(regionKey);
            if (regionId == -1) {
                //Region doesnt exist in memory so ignore it
                return;
            }
            var region = this.regions[regionId];
            region.transformationId = id;
            this.markRegionMetadataDirty(region);
        }
    }

    private static class Region {
        private final int rx;
        private final int ry;
        private final int rz;
        private final long key;
        private final int id;

        public int transformationId = 0;

        private int count;
        // Both maps contain only -1..255, so signed shorts are sufficient.
        private final short[] pos2id = new short[256];
        private final short[] id2pos = new short[256];

        private boolean isDirty;
        private boolean isRemoved;
        private boolean metadataDirty = true;
        private boolean sectionsDirty = true;
        private boolean geometryDirty = true;
        private long metadataA;
        private long metadataZ;
        private BitSet dirtySections;

        //Contains also all the metadata about the sections within, then on commit, upload the entire regions metadata
        // this should :tm: _drastically_ improve performance when mass edits are done to the world and the section metadata
        private final long sectionData = MemoryUtil.nmemAlloc(8*4*8*SectionManager.SECTION_SIZE);

        private Region(int id, int rx, int ry, int rz) {
            Arrays.fill(this.pos2id, (short) -1);
            Arrays.fill(this.id2pos, (short) -1);
            // A new region may reuse an id whose old GPU data has not been cleared yet.
            this.dirtySections = new BitSet(256);
            this.dirtySections.set(0, 256);

            MemoryUtil.memSet(sectionData, 0, 256 * SectionManager.SECTION_SIZE);
            // Init translucencyIndex to -1
            for (int i = 0; i < 256; i++) {
                MemoryUtil.memSet(sectionData + (SectionManager.SECTION_SIZE * i) + 32, -1, 16);
            }

            this.key = SectionPos.asLong(rx, ry, rz);
            this.id = id;

            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
        }

        public void delete() {
            MemoryUtil.nmemFree(this.sectionData);
        }

        public void verifyIntegrity() {
            if (!SAFETY_CHECKS) return;
            for (int i = 0; i < 256; i++) {
                if (this.id2pos[i] != -1 && this.pos2id[this.id2pos[i]] != i) {
                    throw new IllegalStateException();
                }
                if (this.pos2id[i] != -1 && this.id2pos[this.pos2id[i]] != i) {
                    throw new IllegalStateException();
                }
            }
        }
    }

    public void destroy() {
        if (this.sectionBuffer != null) {
            this.sectionBuffer.delete();
            this.sectionBuffer = null;
        }
        this.regionBuffer.delete();
    }
}
