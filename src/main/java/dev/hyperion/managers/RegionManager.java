package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import dev.hyperion.Hyperion;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.IDeviceMappedBuffer;
import dev.hyperion.util.IdProvider;
import dev.hyperion.util.UploadingBufferStream;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.core.SectionPos;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.function.Consumer;

// 8x4x8 sections per region.
public class RegionManager {
    public static final int MAX_TRANSFORMATION_SIZE_BITS = 10;
    public static final int MAX_TRANSFORMATION_COUNT = (1 << MAX_TRANSFORMATION_SIZE_BITS);

    private static final boolean SAFETY_CHECKS = Hyperion.IS_DEBUG;
    public static final int META_SIZE = 16;
    private static final int MAX_SECTION_UPLOAD_RUNS = 8;
    private static final int TOTAL_SECTION_META_SIZE = SectionManager.SECTION_SIZE * SectionSlotTable.CAPACITY;

    private final IDeviceMappedBuffer regionBuffer;
    private IDeviceMappedBuffer sectionBuffer;
    private final long sectionBufferSize;
    private final RenderDevice device;
    private final UploadingBufferStream uploadStream;

    private final Long2IntOpenHashMap regionTransformationIdMapping = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap regionMap = new Long2IntOpenHashMap();
    private final IdProvider idProvider = new IdProvider();
    private final Region[] regions;
    private final BitSet activeRegionIds;

    private final ArrayDeque<Region> dirtyRegions = new ArrayDeque<>();
    private final Consumer<Integer> regionUploadCallback;
    private SectionMoveListener sectionMoveListener = (key, oldId, newId) -> { };
    private boolean destroyed;

    public RegionManager(RenderDevice device, int maxRegions, int maxSections, UploadingBufferStream uploadStream, Consumer<Integer> regionUploaded) {
        if (maxRegions <= 0 || maxSections <= 0) {
            throw new IllegalArgumentException("Region and section capacities must be positive");
        }
        this.regionMap.defaultReturnValue(-1);
        this.device = device;
        this.regionBuffer = device.createDeviceOnlyMappedBuffer((long) maxRegions * META_SIZE);
        // sectionData is addressed as (regionId << 8) + denseSlot. Reserve the
        // full 256-slot stride even when maxSections is only an average
        // capacity hint; otherwise high region ids write beyond the buffer.
        long sectionSlots = Math.max((long) maxSections,
                (long) maxRegions * SectionSlotTable.CAPACITY);
        this.sectionBufferSize = sectionSlots * SectionManager.SECTION_SIZE;
        this.uploadStream = uploadStream;
        this.regions = new Region[maxRegions];
        this.activeRegionIds = new BitSet(maxRegions);
        this.regionUploadCallback = regionUploaded;
    }

    /** Called when swap-remove changes a section's dense id. */
    @FunctionalInterface
    public interface SectionMoveListener {
        void onSectionMoved(long sectionKey, int oldSectionId, int newSectionId);
    }

    public void setSectionMoveListener(SectionMoveListener listener) {
        this.sectionMoveListener = listener == null ? (key, oldId, newId) -> { } : listener;
    }

    private IDeviceMappedBuffer ensureSectionBuffer() {
        if (destroyed) {
            throw new IllegalStateException("Region manager is destroyed");
        }
        if (this.sectionBuffer == null) {
            this.sectionBuffer = this.device.createDeviceOnlyMappedBuffer(this.sectionBufferSize);
        }
        return this.sectionBuffer;
    }

    public void delete() {
        destroy();
    }

    /** Releases both GPU buffers and the native storage of every active region. */
    public void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        dirtyRegions.clear();
        for (int i = 0; i < regions.length; i++) {
            Region region = regions[i];
            if (region != null) {
                region.delete();
                regions[i] = null;
            }
        }
        regionMap.clear();
        regionTransformationIdMapping.clear();
        activeRegionIds.clear();
        if (this.sectionBuffer != null) {
            this.sectionBuffer.delete();
            this.sectionBuffer = null;
        }
        this.regionBuffer.delete();
    }

    // Commits all pending region changes to the GPU.
    public void commitChanges() {
        if (destroyed || dirtyRegions.isEmpty()) {
            return;
        }

        while (!dirtyRegions.isEmpty()) {
            Region region = dirtyRegions.pop();
            region.isDirty = false;

            // If the region was removed and its id has already been reused,
            // the new region's full dirty upload supersedes this old entry.
            if (region.isRemoved) {
                if (this.regions[region.id] == null) {
                    long regionUpload = this.uploadStream.upload(this.regionBuffer, (long) region.id * META_SIZE, META_SIZE);
                    MemoryUtil.memSet(regionUpload, -1, META_SIZE);

                    long sectionUpload = this.uploadStream.upload(this.ensureSectionBuffer(),
                            (long) region.id * TOTAL_SECTION_META_SIZE,
                            TOTAL_SECTION_META_SIZE);
                    MemoryUtil.memSet(sectionUpload, 0, TOTAL_SECTION_META_SIZE);
                }
            } else if (region.sectionData.address() != 0) {
                if (region.metadataDirty) {
                    long regionUpload = this.uploadStream.upload(this.regionBuffer, (long) region.id * META_SIZE, META_SIZE);
                    this.setRegionMetadata(regionUpload, region);
                    region.metadataDirty = false;
                }

                if (region.sectionsDirty) {
                    if (region.dirtySections == null
                            || region.dirtySections.cardinality() == SectionSlotTable.CAPACITY
                            || countSectionRuns(region.dirtySections) > MAX_SECTION_UPLOAD_RUNS) {
                        // A full upload is cheaper than dozens of tiny, scattered GL copies.
                        this.uploadSections(region, 0, SectionSlotTable.CAPACITY - 1);
                    } else {
                        int first = region.dirtySections.nextSetBit(0);
                        while (first >= 0) {
                            int last = first;
                            while (last + 1 < SectionSlotTable.CAPACITY && region.dirtySections.get(last + 1)) {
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
        region.sectionData.copyTo(sectionUpload, first, last);
    }

    private static int countSectionRuns(BitSet sections) {
        int runs = 0;
        int first = sections.nextSetBit(0);
        while (first >= 0) {
            runs++;
            int last = first;
            while (last + 1 < SectionSlotTable.CAPACITY && sections.get(last + 1)) {
                last++;
            }
            first = sections.nextSetBit(last + 1);
        }
        return runs;
    }

    private void setRegionMetadata(long upload, Region region) {
        if (region.geometryDirty) {
            int sectionCount = region.sections.size();
            if (sectionCount == 0) {
                // The region rasterizer treats this as an empty region. This
                // state is normally replaced by the removed-region path.
                region.metadataA = -1;
                region.metadataZ = 0;
                region.geometryDirty = false;
            } else {
                int minX = region.sections.getMinX();
                int maxX = region.sections.getMaxX();
                int minY = region.sections.getMinY();
                int maxY = region.sections.getMaxY();
                int minZ = region.sections.getMinZ();
                int maxZ = region.sections.getMaxZ();

                long size = (long) (maxY - minY) << 62
                        | (long) (maxX - minX) << 59
                        | (long) (maxZ - minZ) << 56;
                // The shader adds one to this value. Dense ids are contiguous
                // after swap-remove, so size-1 is the correct encoded count;
                // the highest spatial position is not a dense id.
                long count = (long) (sectionCount - 1) << 48;
                long x = ((((long) region.rx << 3) + minX) & ((1 << 24) - 1)) << 24;
                long y = ((((long) region.ry << 2) + minY) & ((1 << 24) - 1));
                long z = ((((long) region.rz << 3) + minZ) & ((1 << 24) - 1)) << (64 - 24);
                region.metadataA = size | count | x | y;
                region.metadataZ = z;
                region.geometryDirty = false;
            }
        }

        long transformationId = ((long) region.transformationId) << (64 - 24 - MAX_TRANSFORMATION_SIZE_BITS);
        MemoryUtil.memPutLong(upload, region.metadataA);
        MemoryUtil.memPutLong(upload + 8, region.metadataZ | transformationId);
    }

    public int getSectionRefId(int section) {
        Region region = requireRegion(section >>> 8);
        int denseId = section & 0xFF;
        if (denseId >= SectionSlotTable.CAPACITY || region.sections.getSectionPos(denseId) < 0) {
            throw new IllegalStateException("Section is not allocated");
        }
        return denseId;
    }

    /** Checks both halves of a packed id against the current world-space key. */
    boolean isSectionValid(int sectionId, long sectionKey) {
        if (sectionId < 0) {
            return false;
        }
        int regionId = sectionId >>> 8;
        if (!regionExists(regionId)) {
            return false;
        }
        Region region = this.regions[regionId];
        int denseId = sectionId & 0xFF;
        if (denseId >= SectionSlotTable.CAPACITY) {
            return false;
        }
        int sectionPos = region.sections.getSectionPos(denseId);
        return sectionPos >= 0 && SectionKeyUtils.sectionKey(
                region.rx, region.ry, region.rz, sectionPos) == sectionKey;
    }

    // Returns a pointer to section data. Section ids are packed dense ids:
    // region id in the high bits and dense slot in the low eight bits.
    public long setSectionData(int sectionId) {
        Region region = requireRegion(sectionId >>> 8);
        int denseId = sectionId & 0xFF;
        if (denseId >= SectionSlotTable.CAPACITY || region.sections.getSectionPos(denseId) < 0) {
            throw new IllegalStateException("Section is not allocated");
        }
        region.ensureSectionDataCapacity(denseId + 1);
        this.markSectionDirty(region, denseId);
        return region.sectionData.address() + (denseId * (long) SectionManager.SECTION_SIZE);
    }

    public void removeSection(int sectionId) {
        if (destroyed) {
            throw new IllegalStateException("Region manager is destroyed");
        }
        Region region = requireRegion(sectionId >>> 8);
        int removedId = sectionId & 0xFF;
        int sectionPos = region.sections.getSectionPos(removedId);
        if (removedId >= SectionSlotTable.CAPACITY || sectionPos < 0) {
            throw new IllegalStateException("Section is not allocated");
        }

        SectionSlotTable.Removal removal = region.sections.remove(sectionPos);
        region.ensureSectionDataCapacity(removedId + 1);
        if (removal.moved()) {
            region.ensureSectionDataCapacity(removal.movedFromId() + 1);
        }
        long sectionData = region.sectionData.address();
        MemoryUtil.memSet(sectionData + removedId * (long) SectionManager.SECTION_SIZE,
                0, SectionManager.SECTION_SIZE);

        if (removal.moved()) {
            int from = removal.movedFromId();
            int to = removal.movedToId();
            // Copy the last dense entry into the hole, then clear its old slot.
            MemoryUtil.memCopy(sectionData + from * (long) SectionManager.SECTION_SIZE,
                    sectionData + to * (long) SectionManager.SECTION_SIZE,
                    SectionManager.SECTION_SIZE);
            MemoryUtil.memSet(sectionData + from * (long) SectionManager.SECTION_SIZE,
                    0, SectionManager.SECTION_SIZE);

            // The translucency shader reads this embedded dense id from the
            // moved section header, so update it along with the CPU mapping.
            long ptr = sectionData + to * (long) SectionManager.SECTION_SIZE + 4;
            int data = MemoryUtil.memGetInt(ptr);
            data &= ~(0xFF << 18);
            data |= to << 18;
            MemoryUtil.memPutInt(ptr, data);

            long movedKey = SectionKeyUtils.sectionKey(region.rx, region.ry, region.rz, removal.movedSectionPos());
            int oldPackedId = (region.id << 8) | from;
            int newPackedId = (region.id << 8) | to;
            this.sectionMoveListener.onSectionMoved(movedKey, oldPackedId, newPackedId);
        }

        region.geometryDirty = true;
        if (region.sections.size() == 0) {
            region.isRemoved = true;
            region.delete();
            this.regions[region.id] = null;
            this.activeRegionIds.clear(region.id);
            this.idProvider.release(region.id);
            this.regionMap.remove(region.key);
            this.markDirty(region);
        } else {
            this.markRegionMetadataDirty(region);
            this.markSectionDirty(region, removedId);
            if (removal.moved()) {
                this.markSectionDirty(region, removal.movedFromId());
            }
        }
        region.verifyIntegrity();
    }

    public int allocateSection(int sectionX, int sectionY, int sectionZ) {
        if (destroyed) {
            throw new IllegalStateException("Region manager is destroyed");
        }
        long regionKey = SectionPos.asLong(sectionX >> 3, sectionY >> 2, sectionZ >> 3);
        int regionId = this.regionMap.get(regionKey);
        if (regionId == -1) {
            regionId = this.idProvider.provide();
            if (regionId >= this.regions.length) {
                throw new IllegalStateException("Region capacity exceeded: " + this.regions.length);
            }
            this.regionMap.put(regionKey, regionId);
        }

        if (this.regions[regionId] == null) {
            this.regions[regionId] = new Region(regionId, sectionX >> 3, sectionY >> 2, sectionZ >> 3);
            this.regions[regionId].transformationId = this.regionTransformationIdMapping.get(regionKey);
            this.activeRegionIds.set(regionId);
        }
        Region region = this.regions[regionId];

        int sectionKey = ((sectionY & 3) << 6) | (sectionX & 7) | ((sectionZ & 7) << 3);
        // allocate() validates before incrementing the dense count.
        int sectionId = region.sections.allocate(sectionKey);
        region.ensureSectionDataCapacity(sectionId + 1);
        region.geometryDirty = true;

        this.markRegionMetadataDirty(region);
        this.markSectionDirty(region, sectionId);
        region.verifyIntegrity();
        // Keep SectionManager's external map in the same dense-id domain as
        // setSectionData/removeSection. Swap-remove can then remap it directly.
        return (regionId << 8) | sectionId;
    }

    private void enqueueDirty(Region region) {
        if (destroyed || region.isDirty) {
            return;
        }
        region.isDirty = true;
        this.dirtyRegions.add(region);
    }

    private void markDirty(Region region) {
        region.metadataDirty = true;
        region.sectionsDirty = true;
        if (region.dirtySections == null) {
            region.dirtySections = new BitSet(SectionSlotTable.CAPACITY);
        }
        region.dirtySections.set(0, SectionSlotTable.CAPACITY);
        this.enqueueDirty(region);
    }

    private void markRegionMetadataDirty(Region region) {
        region.metadataDirty = true;
        this.enqueueDirty(region);
    }

    private void markSectionDirty(Region region, int sectionId) {
        region.sectionsDirty = true;
        if (region.dirtySections == null) {
            region.dirtySections = new BitSet(SectionSlotTable.CAPACITY);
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

    public int nextActiveRegionId(int fromId) {
        return this.activeRegionIds.nextSetBit(Math.max(0, fromId));
    }

    public boolean regionExists(int regionId) {
        return regionId >= 0 && regionId < regions.length && this.regions[regionId] != null;
    }

    /** Fills occupied section keys without mutating the dense-id table. */
    public void collectSectionKeys(int regionId, LongArrayList keys) {
        Region region = requireRegion(regionId);
        SectionKeyUtils.collectSectionKeys(region.sections, region.rx, region.ry, region.rz, keys);
    }

    public boolean isRegionVisible(Viewport frustum, int regionId) {
        Region region = requireRegion(regionId);
        return frustum.isBoxVisible((region.rx << 7) + (1 << 6), (region.ry << 6) + (1 << 5),
                (region.rz << 7) + (1 << 6), 1 << 6, 1 << 5, 1 << 6);
    }

    public int distance(int regionId, int camChunkX, int camChunkY, int camChunkZ) {
        Region region = requireRegion(regionId);
        return (Math.abs((region.rx << 3) + 4 - camChunkX)
                + Math.abs((region.ry << 2) + 2 - camChunkY)
                + Math.abs((region.rz << 3) + 4 - camChunkZ)
                + Math.abs((region.rx << 3) + 3 - camChunkX)
                + Math.abs((region.ry << 2) + 1 - camChunkY)
                + Math.abs((region.rz << 3) + 3 - camChunkZ)) >> 1;
    }

    public boolean withinSquare(int dist, int regionId, int camChunkX, int camChunkY, int camChunkZ) {
        Region region = requireRegion(regionId);
        return Math.abs((region.rx << 3) + 4 - camChunkX) <= dist
                && Math.abs((region.ry << 2) + 2 - camChunkY) <= dist
                && Math.abs((region.rz << 3) + 4 - camChunkZ) <= dist;
    }

    public boolean isRegionInACameraAxis(int regionId, double camX, double camY, double camZ) {
        Region region = requireRegion(regionId);
        return (region.rx << 7 <= camX && camX <= ((region.rx + 1) << 7))
                || (region.ry << 6 <= camY && camY <= ((region.ry + 1) << 6))
                || (region.rz << 7 <= camZ && camZ <= ((region.rz + 1) << 7));
    }

    public long getRegionBufferAddress() {
        return this.regionBuffer.getDeviceAddress();
    }

    public long getSectionBufferAddress() {
        // The scene uniform is uploaded before the first dirty-region commit.
        // Initialize the lazy buffer here so its address is never captured as 0.
        return this.ensureSectionBuffer().getDeviceAddress();
    }

    public long regionIdToKey(int regionId) {
        return requireRegion(regionId).key;
    }

    public void setRegionTransformId(int x, int y, int z, int id) {
        if (id < 0 || id >= MAX_TRANSFORMATION_COUNT) {
            throw new IllegalArgumentException("Transformation id out of bounds");
        }
        long regionKey = SectionPos.asLong(x, y, z);
        int oldId = this.regionTransformationIdMapping.put(regionKey, id);
        if (oldId != id) {
            int regionId = this.regionMap.get(regionKey);
            if (regionId == -1) {
                // The transform is retained for a region created later.
                return;
            }
            Region region = requireRegion(regionId);
            region.transformationId = id;
            this.markRegionMetadataDirty(region);
        }
    }

    private Region requireRegion(int regionId) {
        if (!regionExists(regionId)) {
            throw new IllegalStateException("Region does not exist: " + regionId);
        }
        return this.regions[regionId];
    }

    private static class Region {
        private final int rx;
        private final int ry;
        private final int rz;
        private final long key;
        private final int id;
        private final SectionSlotTable sections = new SectionSlotTable();

        public int transformationId;
        private boolean isDirty;
        private boolean isRemoved;
        private boolean metadataDirty = true;
        private boolean sectionsDirty = true;
        private boolean geometryDirty = true;
        private long metadataA;
        private long metadataZ;
        private BitSet dirtySections;

        // Native staging storage grows with the occupied dense-id range.
        private final SectionDataStorage sectionData;

        private Region(int id, int rx, int ry, int rz) {
            this.sectionData = new SectionDataStorage(SectionManager.SECTION_SIZE, 16,
                    SectionSlotTable.CAPACITY, 32, 16);
            initializeTranslucencyIndices(0, this.sectionData.capacity());
            this.key = SectionPos.asLong(rx, ry, rz);
            this.id = id;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.dirtySections = new BitSet(SectionSlotTable.CAPACITY);
            this.dirtySections.set(0, SectionSlotTable.CAPACITY);
        }

        private void ensureSectionDataCapacity(int required) {
            int oldCapacity = this.sectionData.capacity();
            this.sectionData.ensureCapacity(required);
            initializeTranslucencyIndices(oldCapacity, this.sectionData.capacity());
        }

        private void initializeTranslucencyIndices(int first, int end) {
            for (int i = first; i < end; i++) {
                MemoryUtil.memSet(this.sectionData.address() + (SectionManager.SECTION_SIZE * (long) i) + 32,
                        -1, 16);
            }
        }

        public void delete() {
            this.sectionData.free();
        }

        public void verifyIntegrity() {
            if (SAFETY_CHECKS) {
                this.sections.verifyIntegrity();
            }
        }
    }
}
