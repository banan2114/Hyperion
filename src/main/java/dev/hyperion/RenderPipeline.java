package dev.hyperion;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.*;
import dev.hyperion.config.StatisticsLoggingLevel;
import dev.hyperion.config.TranslucencySortingLevel;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.IDeviceMappedBuffer;
import dev.hyperion.managers.RegionManager;
import dev.hyperion.managers.RegionVisibilityTracker;
import dev.hyperion.managers.SectionManager;
import dev.hyperion.managers.VisibilityLayout;
import dev.hyperion.upscaling.FsrUpscaler;
import dev.hyperion.mixin.minecraft.LightTextureAccessor;
import dev.hyperion.mixin.minecraft.TextureAtlasAccessor;
import dev.hyperion.sodiumCompat.ShaderLoader;
import dev.hyperion.renderers.*;
import dev.hyperion.util.DownloadTaskStream;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.util.FrameTimeProfiler;
import dev.hyperion.util.TickableManager;
import dev.hyperion.util.UploadingBufferStream;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.gl.device.GLRenderDevice;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex;
import org.joml.*;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.system.MemoryUtil;

import java.lang.Math;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import static dev.hyperion.gl.buffers.PersistentSparseAddressableBuffer.alignUp;
import static org.lwjgl.opengl.ARBDirectStateAccess.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30C.GL_R8UI;
import static org.lwjgl.opengl.GL30C.GL_RED_INTEGER;
import static org.lwjgl.opengl.GL42.*;
import static org.lwjgl.opengl.GL43C.GL_SHADER_STORAGE_BARRIER_BIT;
import static org.lwjgl.opengl.NVRepresentativeFragmentTest.GL_REPRESENTATIVE_FRAGMENT_TEST_NV;
import static org.lwjgl.opengl.NVUniformBufferUnifiedMemory.GL_UNIFORM_BUFFER_ADDRESS_NV;
import static org.lwjgl.opengl.NVUniformBufferUnifiedMemory.GL_UNIFORM_BUFFER_UNIFIED_NV;
import static org.lwjgl.opengl.NVVertexBufferUnifiedMemory.*;

public class RenderPipeline {
    public static final int GL_DRAW_INDIRECT_UNIFIED_NV = 0x8F40;
    public static final int GL_DRAW_INDIRECT_ADDRESS_NV = 0x8F41;

    // A clear operation needs a pointer to one value, not a null pointer.
    // Keeping a direct buffer alive also avoids a native allocation per clear.
    private static final ByteBuffer ZERO_BYTE = ByteBuffer.allocateDirect(1);
    private static final long ZERO_BYTE_ADDRESS;
    static {
        ZERO_BYTE.put(0, (byte) 0);
        ZERO_BYTE_ADDRESS = MemoryUtil.memAddress(ZERO_BYTE);
    }

    private final RenderDevice device;
    private final UploadingBufferStream uploadStream;
    private final DownloadTaskStream downloadStream;

    private final SectionManager sectionManager;
    private int blockTextureId;
    private int lightTextureId;

    public final RegionVisibilityTracker regionVisibilityTracking;

    private PrimaryTerrainRasterizer terrainRasterizer;
    private RegionRasterizer regionRasterizer;
    private SectionRasterizer sectionRasterizer;
    private TemporalTerrainRasterizer temporalRasterizer;
    private TranslucentTerrainRasterizer translucencyTerrainRasterizer;
    private SortRegionSectionPhase regionSectionSorter;

    private final IDeviceMappedBuffer sceneUniform;
    private static final int SCENE_SIZE = sceneSize();
    private static final int PROFILER_STATISTICS_SIZE = 16 * 4;

    private static int sceneSize() {
        return (int) alignUp(
                    4*4*4 +  // mat4     MVP
                    4*4*4 + // mat4      MVPInv (Optional)
                    4*4 +   // ivec4     chunkPosition
                    4*4 +   // vec4      subchunkOffset
                    4*4 +   // vec4      fogColour
                    8 +     // uint16_t  *regionIndicies
                    8 +     // Region    *regionData
                    8 +     // Section   *sectionData
                    8 +     // uint8_t   *regionVisibility
                    8 +     // uint8_t   *sectionVisibility
                    8 +     // uvec2     *terrainCommandBuffer
                    8 +     // uvec2     *translucencyCommandBuffer
                    8 +     // uint16_t  *sortingRegionList
                    8 +     // Vertex    *terrainData
                    8 +     // uint      *translucencyIndexData TODO
                    8 +     // mat4      *transformationArray
                    8 +     // uint64_t  *originArray
                    8 +     // uint32_t  *statistics_buffe
                    4*2 +   // vec2      screenSize
                    4*2 +   // vec2      texCoordShrink
                    4 +     // float     fogStart
                    4 +     // float     fogEnd
                    4 +     // bool      isCylindricalFog
                    4 +     // uint      flags
                    2 +     // uint16_t  regionCount
                    1       // uint8_t   frameId
            , 2) + (RenderPerformanceProfiler.isEnabled() ? 8 : 0);
    }

    private final IDeviceMappedBuffer regionVisibility;
    private final IDeviceMappedBuffer sectionVisibility;
    private final IDeviceMappedBuffer terrainCommandBuffer;
    private final IDeviceMappedBuffer translucencyCommandBuffer;
    private final IDeviceMappedBuffer regionSortingList;
    private final IDeviceMappedBuffer statisticsBuffer;
    /** Optional profiler-only storage; the normal statistics buffer stays 16 bytes. */
    private final IDeviceMappedBuffer profilerStatisticsBuffer;
    private final IDeviceMappedBuffer transformationArray;
    private final IDeviceMappedBuffer originOffsetArray;

    // Resident buffer addresses are stable until this pipeline is deleted.
    private final long sceneUniformAddress;
    private final long regionVisibilityAddress;
    private final long sectionVisibilityAddress;
    private final long terrainCommandBufferAddress;
    private final long translucencyCommandBufferAddress;
    private final long regionSortingListAddress;
    private final long transformationArrayAddress;
    private final long originOffsetArrayAddress;
    private final long statisticsBufferAddress;
    private final long profilerStatisticsBufferAddress;
    private final long regionBufferAddress;
    private long sectionBufferAddress;
    private long terrainBufferAddress;
    private long translucencyIndexBufferAddress;

    private final BitSet regionVisibilityTracker;
    // Region visibility is indexed by the current visible-list slot, whereas
    // section visibility is indexed by region id. Keep both mappings explicit.
    private final int[] regionSlots;
    private final BitSet regionSlotOwners;
    private final BitSet currentRegionIds;

    // Reused render-thread scratch objects. Avoid allocating these every frame.
    private final int[] visibleRegionKeys;
    private final short[] regionMap;
    private final Vector3i chunkPos = new Vector3i();
    private final Vector3f delta = new Vector3f();
    private final Matrix4f matrix = new Matrix4f();
    private final Vector4i chunkPosition = new Vector4i();
    private final Vector4f subchunkOffset = new Vector4f();
    private final Vector4f fogColor = new Vector4f();

    // Reusable region sorting list with allocation-free deduplication.
    private final int[] regionSortList;
    private final BitSet regionSortMembership = new BitSet();
    private int regionSortSize;

    private static final class Statistics {
        public int frustumCount;
        public int regionCount;
        public int sectionCount;
        public int quadCount;
        public int cullCount;
    }

    private final Statistics stats;
    private final DownloadTaskStream.IDownloadFinishedCallback statisticsCallback = this::readStatistics;
    private final DownloadTaskStream.IDownloadFinishedCallback profilerStatisticsCallback = this::readProfilerStatistics;
    private final FrameTimeProfiler primaryFrameTimeProfiler = new FrameTimeProfiler(100);
    private final FrameTimeProfiler transluscentFrameTimeProfiler = new FrameTimeProfiler(100);

    public RenderPipeline(RenderDevice device, UploadingBufferStream uploadStream, DownloadTaskStream downloadStream, SectionManager sectionManager) {
        ShaderLoader.clearCache();
        this.device = device;
        this.uploadStream = uploadStream;
        this.downloadStream = downloadStream;
        this.sectionManager = sectionManager;
        this.compiledForFog = Hyperion.config.render_fog;

        terrainRasterizer = new PrimaryTerrainRasterizer();
        regionRasterizer = new RegionRasterizer();
        sectionRasterizer = new SectionRasterizer();
        temporalRasterizer = new TemporalTerrainRasterizer();
        translucencyTerrainRasterizer = new TranslucentTerrainRasterizer();
        regionSectionSorter = new SortRegionSectionPhase();

        int maxRegions = sectionManager.getRegionManager().maxRegions();
        this.visibleRegionKeys = new int[maxRegions];
        this.regionMap = new short[maxRegions];
        this.regionSortList = new int[maxRegions];

        sceneUniform = device.createDeviceOnlyMappedBuffer(SCENE_SIZE + maxRegions*2L);
        regionVisibility = device.createDeviceOnlyMappedBuffer(maxRegions);
        sectionVisibility = device.createDeviceOnlyMappedBuffer(VisibilityLayout.bufferSize(maxRegions));
        terrainCommandBuffer = device.createDeviceOnlyMappedBuffer(maxRegions*8L);
        translucencyCommandBuffer = device.createDeviceOnlyMappedBuffer(maxRegions*8L);
        regionSortingList = device.createDeviceOnlyMappedBuffer(maxRegions*2L);
        this.transformationArray = device.createDeviceOnlyMappedBuffer(RegionManager.MAX_TRANSFORMATION_COUNT * (4*4*4));
        this.originOffsetArray = device.createDeviceOnlyMappedBuffer(RegionManager.MAX_TRANSFORMATION_COUNT * 8);

        regionVisibilityTracker = new BitSet(maxRegions);
        regionSlots = new int[maxRegions];
        Arrays.fill(regionSlots, -1);
        regionSlotOwners = new BitSet(maxRegions);
        currentRegionIds = new BitSet(maxRegions);
        regionVisibilityTracking = new RegionVisibilityTracker(downloadStream, maxRegions);

        statisticsBuffer = device.createDeviceOnlyMappedBuffer(4 * 4);
        profilerStatisticsBuffer = RenderPerformanceProfiler.isEnabled()
                ? device.createDeviceOnlyMappedBuffer(PROFILER_STATISTICS_SIZE)
                : null;
        stats = new Statistics();

        this.sceneUniformAddress = sceneUniform.getDeviceAddress();
        this.regionVisibilityAddress = regionVisibility.getDeviceAddress();
        this.sectionVisibilityAddress = sectionVisibility.getDeviceAddress();
        this.terrainCommandBufferAddress = terrainCommandBuffer.getDeviceAddress();
        this.translucencyCommandBufferAddress = translucencyCommandBuffer.getDeviceAddress();
        this.regionSortingListAddress = regionSortingList.getDeviceAddress();
        this.transformationArrayAddress = transformationArray.getDeviceAddress();
        this.originOffsetArrayAddress = originOffsetArray.getDeviceAddress();
        this.statisticsBufferAddress = statisticsBuffer.getDeviceAddress();
        this.profilerStatisticsBufferAddress = profilerStatisticsBuffer == null
                ? 0 : profilerStatisticsBuffer.getDeviceAddress();
        this.regionBufferAddress = sectionManager.getRegionManager().getRegionBufferAddress();

        //Initialize the transformationArray buffer to the identity affine transform
        {
            long ptr = this.uploadStream.upload(this.transformationArray, 0, RegionManager.MAX_TRANSFORMATION_COUNT * (4*4*4));
            var transform = new Matrix4f().identity();
            for (int i = 0; i < RegionManager.MAX_TRANSFORMATION_COUNT; i++) {
                transform.getToAddress(ptr);
                ptr += 4*4*4;
            }
        }
        // Clear all persistent visibility state. In particular, a reused region
        // id must never inherit the previous region's temporal history.
        nglClearNamedBufferData(this.originOffsetArray.getId(), GL_R8UI, GL_RED_INTEGER, GL_UNSIGNED_BYTE, ZERO_BYTE_ADDRESS);
        nglClearNamedBufferData(this.regionVisibility.getId(), GL_R8UI, GL_RED_INTEGER, GL_UNSIGNED_BYTE, ZERO_BYTE_ADDRESS);
        nglClearNamedBufferData(this.sectionVisibility.getId(), GL_R8UI, GL_RED_INTEGER, GL_UNSIGNED_BYTE, ZERO_BYTE_ADDRESS);

        ShaderLoader.clearCache();
    }

    public void setTransformation(int id, Matrix4fc transform) {
        if (id < 0 || id >= RegionManager.MAX_TRANSFORMATION_COUNT) {
            throw new IllegalArgumentException("Id out of bounds: " + id);
        }
        long ptr = this.uploadStream.upload(this.transformationArray, id * (4*4*4), 4*4*4);
        transform.getToAddress(ptr);
    }

    public void setOrigin(int id, int x, int y, int z) {
        if (id < 0 || id >= RegionManager.MAX_TRANSFORMATION_COUNT) {
            throw new IllegalArgumentException("Id out of bounds: " + id);
        }
        long ptr = this.uploadStream.upload(this.originOffsetArray, id * 8, 8);
        long pos = 0;
        pos |= x&0x1ffffff;
        pos |= ((long)(z&0x1ffffff))<<25;
        pos |= ((long)(y&0x3fff))<<50;

        MemoryUtil.memPutLong(ptr, pos);
    }

    private int prevRegionCount;
    private boolean deleted;
    private int frameId;
    private boolean compiledForFog = false;

    private long getSectionBufferAddress(RegionManager rm) {
        if (this.sectionBufferAddress == 0) {
            this.sectionBufferAddress = rm.getSectionBufferAddress();
        }
        return this.sectionBufferAddress;
    }

    private long getTerrainBufferAddress() {
        if (this.terrainBufferAddress == 0) {
            this.terrainBufferAddress = this.sectionManager.terrainAreana.getDeviceAddress();
        }
        return this.terrainBufferAddress;
    }

    private long getTranslucencyIndexBufferAddress() {
        if (this.translucencyIndexBufferAddress == 0) {
            this.translucencyIndexBufferAddress = this.sectionManager.translucencyIndexArena.getDeviceAddress();
        }
        return this.translucencyIndexBufferAddress;
    }

    private TextureAtlasAccessor refreshTextureBindings(Minecraft minecraft) {
        var atlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        this.blockTextureId = atlas.getId();
        this.lightTextureId = ((LightTextureAccessor) minecraft.gameRenderer.lightTexture())
                .getLightTexture().getId();
        return (TextureAtlasAccessor) atlas;
    }

    // Frustum transitions invalidate GPU history before the next draw. Temporal
    // coherence is an optimization, not a reason to leave stale visibility behind.
    public void renderFrame(Viewport frustum, ChunkRenderMatrices crm, double px, double py, double pz) {
        // Guarantee the terrain projection carries this frame's FSR2 jitter
        // (no-op unless FSR2 is active), then feed the reprojection history
        // with the exact matrices used for drawing below.
        Matrix4fc jitteredProjection = FsrUpscaler.INSTANCE.hyperion$ensureTerrainJitter(crm.projection());
        if (jitteredProjection != crm.projection()) {
            crm = new ChunkRenderMatrices(jitteredProjection, crm.modelView());
        }
        FsrUpscaler.INSTANCE.hyperion$captureMatrices(crm.projection(), crm.modelView(), px, py, pz);
        RenderPerformanceProfiler.beginFrame();
        if (!RenderPerformanceProfiler.isEnabled()) {
            renderFrameInternal(frustum, crm, px, py, pz);
            return;
        }
        RenderPerformanceProfiler.cpuStart(RenderPerformanceProfiler.Stage.PIPELINE);
        RenderPerformanceProfiler.gpuStart(RenderPerformanceProfiler.Stage.PIPELINE);
        try {
            renderFrameInternal(frustum, crm, px, py, pz);
        } finally {
            RenderPerformanceProfiler.gpuEnd(RenderPerformanceProfiler.Stage.PIPELINE);
            RenderPerformanceProfiler.cpuEnd(RenderPerformanceProfiler.Stage.PIPELINE);
            RenderPerformanceProfiler.poll();
        }
    }

    private void renderFrameInternal(Viewport frustum, ChunkRenderMatrices crm, double px, double py, double pz) {//NOTE: can use any of the command list rendering commands to basicly draw X indirects using the same shader, thus allowing for terrain to be rendered very efficently

        var rm = sectionManager.getRegionManager();
        if (rm.regionCount() == 0) {
            RenderPerformanceProfiler.recordRegions(0, 0);
            invalidateAllVisibility();
            tickWithoutRender();
            return;//Dont render anything if there is nothing to render
        }

        final int DEBUG_RENDER_LEVEL = 0;//0: no debug, 1: region debug, 2: section debug
        final boolean WRITE_DEPTH = false;


        Vector3i chunkPos = this.chunkPos.set(
                ((int) Math.floor(px)) >> 4,
                ((int) Math.floor(py)) >> 4,
                ((int) Math.floor(pz)) >> 4);
        //  /tp @p 0.0 -1.62 0.0 0 0
        //Clear the first gl error, not our fault
        //glGetError();

        Minecraft minecraft = Minecraft.getInstance();
        int screenWidth = minecraft.getWindow().getWidth();
        int screenHeight = minecraft.getWindow().getHeight();

        var textureAtlas = refreshTextureBindings(minecraft);

        double subTexelPrecision = (1 << GLRenderDevice.INSTANCE.getSubTexelPrecisionBits());
        double subTexelOffset = 1.0f / CompactChunkVertex.TEXTURE_MAX_VALUE;

        float subTexelWidth = (float)(subTexelOffset - (((1.0D / textureAtlas.hyperion$getWidth()) / subTexelPrecision)));
        float subTexelHeight = (float)(subTexelOffset - (((1.0D / textureAtlas.hyperion$getHeight()) / subTexelPrecision)));

        int visibleRegions = 0;
        currentRegionIds.clear();

        int keepDistance = Hyperion.config.region_keep_distance;
        boolean enforceKeepDistance = keepDistance != 257 && keepDistance != 32
                && keepDistance > minecraft.options.getEffectiveRenderDistance();

        //Enqueue all the visible regions
        {
            RenderPerformanceProfiler.cpuStart(RenderPerformanceProfiler.Stage.REGION_TRAVERSAL);
            try {

            //The region data indicies is located at the end of the sceneUniform
            for (int i = rm.nextActiveRegionId(0); i >= 0; i = rm.nextActiveRegionId(i + 1)) {
                if (enforceKeepDistance
                        && !rm.withinSquare(keepDistance + 4, i, chunkPos.x, chunkPos.y, chunkPos.z)) {
                    removeRegion(i);
                    continue;
                }

                if (rm.isRegionVisible(frustum, i)) {
                    //Note, its sorted like this because of overdraw, also the translucency command buffer is written to
                    // in a reverse order to this in the section_raster/task.glsl shader
                    int slot = visibleRegions++;
                    this.visibleRegionKeys[slot] = ((rm.distance(i, chunkPos.x, chunkPos.y, chunkPos.z))<<16)|i;
                    currentRegionIds.set(i);
                    regionVisibilityTracker.set(i);

                    if (rm.isRegionInACameraAxis(i, px, py, pz)) {
                        enqueueRegionSort(i);
                    }

                } else {
                    if (regionVisibilityTracker.get(i)) {// Going from visible to non-visible.
                        // Clear all 256 bytes, including the last temporal-history slot.
                        clearSectionVisibility(i, 0, VisibilityLayout.SECTIONS_PER_REGION);
                    }
                    regionVisibilityTracker.clear(i);
                }

            }

            RenderPerformanceProfiler.recordRegions(rm.regionCount(), visibleRegions);
            if (visibleRegions == 0) {
                updateRegionSlots(rm, 0);
                tickWithoutRender();
                return;
            }
            Arrays.sort(this.visibleRegionKeys, 0, visibleRegions);
            long addr = uploadStream.upload(sceneUniform, SCENE_SIZE, visibleRegions*2);
            for (int j = 0; j < visibleRegions; j++) {
                // High bits are only the overdraw sort key; mappings need the region id.
                int regionId = this.visibleRegionKeys[j] & 0xFFFF;
                regionMap[j] = (short) regionId;
                MemoryUtil.memPutShort(addr+((long) j <<1), (short) regionId);
            }
            updateRegionSlots(rm, visibleRegions);

            if (Hyperion.config.statistics_level != StatisticsLoggingLevel.NONE) {
                stats.frustumCount = visibleRegions;
            }
            } finally {
                RenderPerformanceProfiler.cpuEnd(RenderPerformanceProfiler.Stage.REGION_TRAVERSAL);
            }
        }

        {
            Vector3f delta = this.delta.set(
                    (float) (px-(chunkPos.x<<4)),
                    (float) (py-(chunkPos.y<<4)),
                    (float) (pz-(chunkPos.z<<4)));
            delta.negate();
            long addr = uploadStream.upload(sceneUniform, 0, SCENE_SIZE);
            Matrix4f matrix = this.matrix.set(crm.projection())
                    .mul(crm.modelView())
                    .translate(delta);//Translate the subchunk position
            matrix.getToAddress(addr);
            addr += 4*4*4;
            if (this.compiledForFog) {
                this.matrix.set(crm.projection())
                        .mul(crm.modelView())
                        .invert()
                        .getToAddress(addr);
                addr += 4*4*4;
            }
            this.chunkPosition.set(chunkPos.x, chunkPos.y, chunkPos.z, 0).getToAddress(addr);//Chunk the camera is in
            addr += 16;
            this.subchunkOffset.set(delta.x, delta.y, delta.z, 0).getToAddress(addr);//Subchunk offset (note, delta is already negated)
            addr += 16;
            float[] fogColor = RenderSystem.getShaderFogColor();
            this.fogColor.set(fogColor[0], fogColor[1], fogColor[2], fogColor[3]).getToAddress(addr);
            addr += 16;
            MemoryUtil.memPutLong(addr, this.sceneUniformAddress + SCENE_SIZE);//Put in the location of the region indexs
            addr += 8;
            MemoryUtil.memPutLong(addr, this.regionBufferAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, getSectionBufferAddress(rm));
            addr += 8;
            MemoryUtil.memPutLong(addr, this.regionVisibilityAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, this.sectionVisibilityAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, this.terrainCommandBufferAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, this.translucencyCommandBufferAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, this.regionSortingListAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, getTerrainBufferAddress());
            addr += 8;
            MemoryUtil.memPutLong(addr, getTranslucencyIndexBufferAddress());
            addr += 8;
            MemoryUtil.memPutLong(addr, this.transformationArrayAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, this.originOffsetArrayAddress);
            addr += 8;
            MemoryUtil.memPutLong(addr, this.statisticsBufferAddress);//Logging buffer
            addr += 8;
            if (RenderPerformanceProfiler.isEnabled()) {
                MemoryUtil.memPutLong(addr, this.profilerStatisticsBufferAddress);
                addr += 8;
            }
            //Convert it into the expected size values and floats
            MemoryUtil.memPutFloat(addr, ((float)screenWidth)/2);
            addr += 4;
            MemoryUtil.memPutFloat(addr, ((float)screenHeight)/2);
            addr += 4;
            MemoryUtil.memPutFloat(addr, subTexelWidth);
            addr += 4;
            MemoryUtil.memPutFloat(addr, subTexelHeight);
            addr += 4;
            MemoryUtil.memPutFloat(addr, RenderSystem.getShaderFogStart());//FogStart
            addr += 4;
            MemoryUtil.memPutFloat(addr, RenderSystem.getShaderFogEnd());//FogEnd
            addr += 4;
            MemoryUtil.memPutInt(addr, RenderSystem.getShaderFogShape().getIndex());//IsSphericalFog
            addr += 4;
            int flags = 0;
            flags |= SodiumClientMod.options().performance.useBlockFaceCulling?1:0;
            MemoryUtil.memPutInt(addr, flags);//Flags
            addr += 4;
            MemoryUtil.memPutShort(addr, (short) visibleRegions);
            addr += 2;
            MemoryUtil.memPutByte(addr, (byte) (frameId++));
        }

        if (Hyperion.config.translucency_sorting_level == TranslucencySortingLevel.NONE) {
            clearRegionsToSort();
        }

        int regionSortSize = this.regionSortSize;

        if (regionSortSize != 0){
            RenderPerformanceProfiler.cpuStart(RenderPerformanceProfiler.Stage.REGION_SORT);
            try {
                long regionSortUpload = uploadStream.upload(regionSortingList, 0, regionSortSize * 2);
                for (int i = 0; i < regionSortSize; i++) {
                    MemoryUtil.memPutShort(regionSortUpload, (short) this.regionSortList[i]);
                    regionSortUpload += 2;
                }
                clearRegionsToSort();
            } finally {
                RenderPerformanceProfiler.cpuEnd(RenderPerformanceProfiler.Stage.REGION_SORT);
            }
        }

        RenderPerformanceProfiler.cpuStart(RenderPerformanceProfiler.Stage.UPLOAD);
        try {
            sectionManager.commitChanges();//Commit all uploads done to the terrain and meta data
            uploadStream.commit();
        } finally {
            RenderPerformanceProfiler.cpuEnd(RenderPerformanceProfiler.Stage.UPLOAD);
        }

        TickableManager.TickAll();

        //if ((err = glGetError()) != 0) {
        //    throw new IllegalStateException("GLERROR: "+err);
        //}


        glEnableClientState(GL_UNIFORM_BUFFER_UNIFIED_NV);
        glEnableClientState(GL_VERTEX_ATTRIB_ARRAY_UNIFIED_NV);
        glEnableClientState(GL_ELEMENT_ARRAY_UNIFIED_NV);
        glEnableClientState(GL_DRAW_INDIRECT_UNIFIED_NV);
        //Bind the uniform, it doesnt get wiped between shader changes
        glBufferAddressRangeNV(GL_UNIFORM_BUFFER_ADDRESS_NV, 0, this.sceneUniformAddress, SCENE_SIZE);

        if (prevRegionCount != 0) {
            glEnable(GL_DEPTH_TEST);
            terrainRasterizer.raster(prevRegionCount, this.terrainCommandBufferAddress,
                    blockTextureId, lightTextureId, primaryFrameTimeProfiler);
            glMemoryBarrier(GL_FRAMEBUFFER_BARRIER_BIT);
        }

        //NOTE: For GL_REPRESENTATIVE_FRAGMENT_TEST_NV to work, depth testing must be disabled, or depthMask = false
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glDepthMask(false);
        if (DEBUG_RENDER_LEVEL == 1 && WRITE_DEPTH) {
            glDepthMask(true);
        }
        if (DEBUG_RENDER_LEVEL != 1) {
            glColorMask(false, false, false, false);
        }
        if (DEBUG_RENDER_LEVEL == 0)
        {
            glEnable(GL_REPRESENTATIVE_FRAGMENT_TEST_NV);
        }

        regionRasterizer.raster(visibleRegions);

        if (DEBUG_RENDER_LEVEL == 1) {
            glColorMask(false, false, false, false);
        }

        //glMemoryBarrier(GL_SHADER_GLOBAL_ACCESS_BARRIER_BIT_NV);
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

        //glColorMask(true, true, true, true);

        if (DEBUG_RENDER_LEVEL == 2) {
            glColorMask(true, true, true, true);
        }
        if (DEBUG_RENDER_LEVEL == 2 && WRITE_DEPTH) {
            glDepthMask(true);
        }

        sectionRasterizer.raster(visibleRegions);
        glDisable(GL_REPRESENTATIVE_FRAGMENT_TEST_NV);
        glDepthMask(true);
        glColorMask(true, true, true, true);

        //glMemoryBarrier(GL_SHADER_GLOBAL_ACCESS_BARRIER_BIT_NV);
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

        prevRegionCount = visibleRegions;

        //Do temporal rasterization
        if (Hyperion.config.enable_temporal_coherence) {
            glMemoryBarrier(GL_COMMAND_BARRIER_BIT);
            temporalRasterizer.raster(visibleRegions, this.terrainCommandBufferAddress,
                    blockTextureId, lightTextureId);
        }


        {//Do proper visibility tracking
            glDepthMask(false);
            glColorMask(false, false, false, false);
            glEnable(GL_REPRESENTATIVE_FRAGMENT_TEST_NV);

            regionVisibilityTracking.computeVisibility(visibleRegions, regionVisibility, regionMap);

            glDisable(GL_REPRESENTATIVE_FRAGMENT_TEST_NV);
            glDepthMask(true);
            glColorMask(true, true, true, true);
        }



        if (regionSortSize != 0) {
            glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);
            regionSectionSorter.dispatch(regionSortSize);
            glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);
        }

        glDisableClientState(GL_UNIFORM_BUFFER_UNIFIED_NV);
        glDisableClientState(GL_VERTEX_ATTRIB_ARRAY_UNIFIED_NV);
        glDisableClientState(GL_ELEMENT_ARRAY_UNIFIED_NV);
        glDisableClientState(GL_DRAW_INDIRECT_UNIFIED_NV);
        glDepthFunc(GL11C.GL_LEQUAL);
        glDisable(GL_DEPTH_TEST);


        //if ((err = glGetError()) != 0) {
        //    throw new IllegalStateException("GLERROR: "+err);
        //}
    }

    private void clearSectionVisibility(int regionId, int firstSlot, int count) {
        if (regionId < 0 || regionId >= regionSlots.length
                || firstSlot < 0 || count <= 0
                || firstSlot + count > VisibilityLayout.SECTIONS_PER_REGION) {
            throw new IllegalArgumentException("Invalid section visibility clear range");
        }
        nglClearNamedBufferSubData(sectionVisibility.getId(), GL_R8UI,
                VisibilityLayout.sectionOffset(regionId, firstSlot), count,
                GL_RED_INTEGER, GL_UNSIGNED_BYTE, ZERO_BYTE_ADDRESS);
    }

    private void clearRegionVisibilitySlot(int slot) {
        if (slot < 0 || slot >= regionVisibility.getSize()) {
            return;
        }
        nglClearNamedBufferSubData(regionVisibility.getId(), GL_R8UI, slot, 1,
                GL_RED_INTEGER, GL_UNSIGNED_BYTE, ZERO_BYTE_ADDRESS);
    }

    private void updateRegionSlots(RegionManager rm, int visibleRegions) {
        // Only tracked regions and actual slot owners need to be visited. The
        // region scan above has already recorded the exact current visible set.
        for (int id = regionSlotOwners.nextSetBit(0); id >= 0; ) {
            int next = regionSlotOwners.nextSetBit(id + 1);
            if (!rm.regionExists(id) || !currentRegionIds.get(id)) {
                invalidateRegionVisibility(id);
            } else if (regionSlots[id] >= visibleRegions) {
                // This slot is outside the new visible prefix and will not be
                // overwritten by this frame's visibility query.
                clearRegionVisibilitySlot(regionSlots[id]);
            }
            // Reset the owner in the same pass instead of walking the bitset a
            // second time before rebuilding the visible prefix below.
            regionSlots[id] = -1;
            regionSlotOwners.clear(id);
            id = next;
        }

        // Removed regions are skipped by the scan itself, so their tracker
        // bits can only be cleaned up here.
        for (int id = regionVisibilityTracker.nextSetBit(0); id >= 0; ) {
            int next = regionVisibilityTracker.nextSetBit(id + 1);
            if (!currentRegionIds.get(id)) {
                invalidateRegionVisibility(id);
            }
            id = next;
        }

        // Active prefix slots are overwritten by the query shader. Only the
        // CPU mapping is rebuilt here; the owner pass above cleared old slots.
        for (int i = 0; i < visibleRegions; i++) {
            int regionId = regionMap[i] & 0xFFFF;
            if (regionId < regionSlots.length) {
                regionSlots[regionId] = i;
                regionSlotOwners.set(regionId);
            }
        }
    }

    private void invalidateRegionVisibility(int regionId) {
        if (regionId < 0 || regionId >= regionSlots.length) {
            return;
        }
        clearSectionVisibility(regionId, 0, VisibilityLayout.SECTIONS_PER_REGION);
        int slot = regionSlots[regionId];
        if (slot >= 0) {
            clearRegionVisibilitySlot(slot);
            regionSlots[regionId] = -1;
        }
        regionSlotOwners.clear(regionId);
        regionVisibilityTracker.clear(regionId);
        regionVisibilityTracking.resetRegion(regionId);
    }

    private void invalidateAllVisibility() {
        for (int id = regionVisibilityTracker.nextSetBit(0); id >= 0; ) {
            int next = regionVisibilityTracker.nextSetBit(id + 1);
            invalidateRegionVisibility(id);
            id = next;
        }
        for (int id = regionSlotOwners.nextSetBit(0); id >= 0; ) {
            int next = regionSlotOwners.nextSetBit(id + 1);
            invalidateRegionVisibility(id);
            id = next;
        }
        prevRegionCount = 0;
    }

    /** Clears history for a deleted section and for both sides of a swap-remove. */
    public void invalidateSectionVisibility(int oldSectionId, int newSectionId) {
        invalidateOneSectionVisibility(oldSectionId);
        if (newSectionId != oldSectionId) {
            invalidateOneSectionVisibility(newSectionId);
        }
    }

    private void invalidateOneSectionVisibility(int sectionId) {
        int regionId = sectionId >>> 8;
        int slot = sectionId & 0xFF;
        if (regionId >= 0 && regionId < regionSlots.length) {
            clearSectionVisibility(regionId, slot, 1);
        }
    }

    private void tickWithoutRender() {
        prevRegionCount = 0;
        sectionManager.commitChanges();
        clearRegionsToSort();
        uploadStream.commit();
        TickableManager.TickAll();
    }

    void enqueueRegionSort(int regionId) {
        if (regionId < 0 || regionId >= this.regionSortList.length
                || this.regionSortMembership.get(regionId)
                || Hyperion.config.translucency_sorting_level == TranslucencySortingLevel.NONE
                || !this.sectionManager.hasTranslucentSections(regionId)) {
            return;
        }
        this.regionSortMembership.set(regionId);
        this.regionSortList[this.regionSortSize++] = regionId;
    }

    private void clearRegionsToSort() {
        this.regionSortMembership.clear();
        this.regionSortSize = 0;
    }

    private void removeRegion(int id) {
        invalidateRegionVisibility(id);
        var rm = sectionManager.getRegionManager();
        if (rm.regionExists(id)) {
            sectionManager.removeRegionById(id);
        }
    }

    /** Returns false when there is no region left to evict. */
    public boolean removeARegion() {
        var rm = sectionManager.getRegionManager();
        int id = regionVisibilityTracking.findMostLikelyLeastSeenRegion(rm);
        if (id < 0 || !rm.regionExists(id)) {
            id = rm.nextActiveRegionId(0);
        }
        if (id < 0) {
            return false;
        }
        removeRegion(id);
        return true;
    }

    /*
    private void setRegionVisible(long rid) {
        glClearNamedBufferSubData(regionVisibility.getId(), GL_R8UI, rid, 1, GL_RED_INTEGER, GL_UNSIGNED_BYTE, new int[]{(byte)(1)});
    }*/

    private void readStatistics(long addr) {
        stats.regionCount = MemoryUtil.memGetInt(addr);
        stats.sectionCount = MemoryUtil.memGetInt(addr + 4);
        stats.quadCount = MemoryUtil.memGetInt(addr + 8);
        stats.cullCount = MemoryUtil.memGetInt(addr + 12);
        RenderPerformanceProfiler.recordGeometryStats(stats.quadCount);
    }

    /** Reads optional workgroup counters without touching the normal statistics fields. */
    private void readProfilerStatistics(long addr) {
        long taskWorkgroups = readUnsignedInt(addr + 4 * 4)
                + readUnsignedInt(addr + 6 * 4)
                + readUnsignedInt(addr + 8 * 4)
                + readUnsignedInt(addr + 10 * 4);
        long meshWorkgroups = readUnsignedInt(addr + 5 * 4)
                + readUnsignedInt(addr + 7 * 4)
                + readUnsignedInt(addr + 9 * 4)
                + readUnsignedInt(addr + 11 * 4)
                + readUnsignedInt(addr + 12 * 4)
                + readUnsignedInt(addr + 13 * 4);
        RenderPerformanceProfiler.recordGpuWorkgroups(
                meshWorkgroups, taskWorkgroups, readUnsignedInt(addr + 14 * 4));
    }

    private static long readUnsignedInt(long addr) {
        return Integer.toUnsignedLong(MemoryUtil.memGetInt(addr));
    }

    //Translucency is rendered in a very cursed and incorrect way
    // it hijacks the unassigned indirect command dispatch and uses that to dispatch the translucent chunks as well
    public void renderTranslucent() {
        if (!RenderPerformanceProfiler.isEnabled()) {
            renderTranslucentInternal();
            return;
        }
        RenderPerformanceProfiler.cpuStart(RenderPerformanceProfiler.Stage.TRANSLUCENT_PIPELINE);
        RenderPerformanceProfiler.gpuStart(RenderPerformanceProfiler.Stage.TRANSLUCENT_PIPELINE);
        try {
            renderTranslucentInternal();
        } finally {
            RenderPerformanceProfiler.gpuEnd(RenderPerformanceProfiler.Stage.TRANSLUCENT_PIPELINE);
            RenderPerformanceProfiler.cpuEnd(RenderPerformanceProfiler.Stage.TRANSLUCENT_PIPELINE);
            RenderPerformanceProfiler.poll();
        }
    }

    private void renderTranslucentInternal() {
        refreshTextureBindings(Minecraft.getInstance());
        glEnableClientState(GL_UNIFORM_BUFFER_UNIFIED_NV);
        glEnableClientState(GL_VERTEX_ATTRIB_ARRAY_UNIFIED_NV);
        glEnableClientState(GL_ELEMENT_ARRAY_UNIFIED_NV);
        glEnableClientState(GL_DRAW_INDIRECT_UNIFIED_NV);
        //Need to rebind the uniform since it might have been wiped
        glBufferAddressRangeNV(GL_UNIFORM_BUFFER_ADDRESS_NV, 0, this.sceneUniformAddress, SCENE_SIZE);

        //Translucency sorting
        {
            glEnable(GL_DEPTH_TEST);
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            translucencyTerrainRasterizer.raster(prevRegionCount, this.translucencyCommandBufferAddress,
                    blockTextureId, lightTextureId, transluscentFrameTimeProfiler);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
            glDisable(GL_DEPTH_TEST);
        }

        glDisableClientState(GL_UNIFORM_BUFFER_UNIFIED_NV);
        glDisableClientState(GL_VERTEX_ATTRIB_ARRAY_UNIFIED_NV);
        glDisableClientState(GL_ELEMENT_ARRAY_UNIFIED_NV);
        glDisableClientState(GL_DRAW_INDIRECT_UNIFIED_NV);




        boolean profilerEnabled = RenderPerformanceProfiler.isEnabled();
        // The normal statistics buffer and its 16-byte download/upload remain unchanged.
        if (Hyperion.config.statistics_level.ordinal() > StatisticsLoggingLevel.FRUSTUM.ordinal()
                || profilerEnabled) {
            downloadStream.download(statisticsBuffer, 0, 4 * 4, statisticsCallback);
        }

        // Optional GPU workgroup counters use separate profiler-only storage.
        if (profilerEnabled) {
            downloadStream.download(profilerStatisticsBuffer, 0, PROFILER_STATISTICS_SIZE,
                    profilerStatisticsCallback);
        }

        if (Hyperion.config.statistics_level.ordinal() > StatisticsLoggingLevel.FRUSTUM.ordinal()
                || profilerEnabled) {
            //glMemoryBarrier(GL_ALL_BARRIER_BITS);
            //Stupid bloody nvidia not following spec forcing me to use a upload stream
            long upload = this.uploadStream.upload(statisticsBuffer, 0, 4 * 4);
            MemoryUtil.memSet(upload, 0, 4 * 4);
            //glClearNamedBufferSubData(statisticsBuffer.getId(), GL_R32UI, 0, 4 * 4, GL_RED_INTEGER, GL_UNSIGNED_INT, new int[]{0});
        }
        if (profilerEnabled) {
            long upload = this.uploadStream.upload(profilerStatisticsBuffer, 0, PROFILER_STATISTICS_SIZE);
            MemoryUtil.memSet(upload, 0, PROFILER_STATISTICS_SIZE);
        }
    }

    public void delete() {
        if (deleted) {
            return;
        }
        deleted = true;
        regionVisibilityTracking.delete();
        primaryFrameTimeProfiler.delete();
        transluscentFrameTimeProfiler.delete();
        RenderPerformanceProfiler.delete();

        sceneUniform.delete();
        regionVisibility.delete();
        sectionVisibility.delete();
        terrainCommandBuffer.delete();
        translucencyCommandBuffer.delete();
        regionSortingList.delete();

        terrainRasterizer.delete();
        regionRasterizer.delete();
        sectionRasterizer.delete();
        temporalRasterizer.delete();
        translucencyTerrainRasterizer.delete();
        regionSectionSorter.delete();
        this.transformationArray.delete();
        this.originOffsetArray.delete();

        if (statisticsBuffer != null) {
            statisticsBuffer.delete();
        }
        if (profilerStatisticsBuffer != null) {
            profilerStatisticsBuffer.delete();
        }
    }

    public void addDebugInfo(List<String> info) {
        if (Hyperion.config.statistics_level != StatisticsLoggingLevel.NONE) {
            StringBuilder builder = new StringBuilder();
            builder.append("Statistics: ");
            if (Hyperion.config.statistics_level.ordinal() >=  StatisticsLoggingLevel.FRUSTUM.ordinal()) {
                builder.append("F: ").append(stats.frustumCount);
            }
            if (Hyperion.config.statistics_level.ordinal() >=  StatisticsLoggingLevel.REGIONS.ordinal()) {
                builder.append(", R: ").append(stats.regionCount);
            }
            if (Hyperion.config.statistics_level.ordinal() >=  StatisticsLoggingLevel.SECTIONS.ordinal()) {
                builder.append(", S: ").append(stats.sectionCount);
            }
            if (Hyperion.config.statistics_level.ordinal() >=  StatisticsLoggingLevel.QUADS.ordinal()) {
                builder.append(", Q: ").append(stats.quadCount);
            }
            if (Hyperion.config.statistics_level.ordinal() >=  StatisticsLoggingLevel.CULL.ordinal()) {
                builder.append(", C: ").append(stats.cullCount);
            }
            info.addAll(List.of(builder.toString().split("\n")));
        }
        info.add("Primary frame time: " + String.format("%.03f", primaryFrameTimeProfiler.getAverageMs()) + "ms");
        info.add("Translucent frame time: " + String.format("%.03f", transluscentFrameTimeProfiler.getAverageMs()) + "ms");
        if (RenderPerformanceProfiler.isEnabled()) {
            var snapshot = RenderPerformanceProfiler.snapshot();
            info.add("Performance: active/visible regions=" + snapshot.activeRegions() + "/" + snapshot.visibleRegions()
                    + ", sections=" + snapshot.checkedSections() + "/" + snapshot.visibleSections()
                    + ", quads=" + snapshot.quads() + ", mesh/compute workgroups="
                    + snapshot.meshWorkgroups() + "/" + snapshot.computeWorkgroups());
            info.add("Performance: uploaded bytes/frame=" + snapshot.uploadedBytesPerFrame()
                    + ", visibility readbacks/frame=" + snapshot.visibilityReadbacksPerFrame()
                    + ", traversal completed/coalesced/skipped=" + snapshot.completedTraversals() + "/"
                    + snapshot.coalescedTraversals() + "/" + snapshot.skippedTraversals());
            var pipelineCpu = snapshot.cpu().get(RenderPerformanceProfiler.Stage.PIPELINE);
            var pipelineGpu = snapshot.gpu().get(RenderPerformanceProfiler.Stage.PIPELINE);
            info.add("Performance GPU workgroups latest mesh/task/compute=" + snapshot.gpuMeshWorkgroups()
                    + "/" + snapshot.gpuTaskWorkgroups() + "/" + snapshot.gpuComputeWorkgroups());
            info.add("Performance pipeline CPU ms median/p95/p99="
                    + String.format("%.3f/%.3f/%.3f", pipelineCpu.medianMs(), pipelineCpu.p95Ms(), pipelineCpu.p99Ms())
                    + ", GPU ms=" + String.format("%.3f/%.3f/%.3f",
                    pipelineGpu.medianMs(), pipelineGpu.p95Ms(), pipelineGpu.p99Ms()));
        }
    }

    public void reloadShaders() {
        ShaderLoader.clearCache();
        this.compiledForFog = Hyperion.config.render_fog;
        terrainRasterizer.delete();
        regionRasterizer.delete();
        sectionRasterizer.delete();
        temporalRasterizer.delete();
        translucencyTerrainRasterizer.delete();
        regionSectionSorter.delete();

        terrainRasterizer = new PrimaryTerrainRasterizer();
        regionRasterizer = new RegionRasterizer();
        sectionRasterizer = new SectionRasterizer();
        temporalRasterizer = new TemporalTerrainRasterizer();
        translucencyTerrainRasterizer = new TranslucentTerrainRasterizer();
        regionSectionSorter = new SortRegionSectionPhase();
        ShaderLoader.clearCache();
    }
}