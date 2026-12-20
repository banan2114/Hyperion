package dev.hyperion.managers;

import dev.hyperion.gl.buffers.Buffer;
import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import dev.hyperion.util.DownloadTaskStream;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayDeque;
import java.util.Deque;

import static dev.hyperion.gl.shader.ShaderType.FRAGMENT;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.REGION_VISIBILITY;
import static dev.hyperion.gl.shader.ShaderType.MESH;
import static org.lwjgl.opengl.GL42.glMemoryBarrier;
import static org.lwjgl.opengl.GL43C.GL_SHADER_STORAGE_BARRIER_BIT;
import static org.lwjgl.opengl.NVMeshShader.glDrawMeshTasksNV;

public class RegionVisibilityTracker {
    private final Shader shader = Shader.make()
            .addSource(MESH, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/queries/region/mesh.glsl")))
            .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/queries/region/fragment.frag")))
            .compile();

    private final DownloadTaskStream downStream;
    private final int[] frustum;
    private final int[] visible;
    private final int maxRegions;
    private final long[] regionEpochs;
    private final Deque<short[]> mappingPool = new ArrayDeque<>();
    private final Deque<long[]> epochPool = new ArrayDeque<>();

    public RegionVisibilityTracker(DownloadTaskStream downStream, int maxRegions) {
        this.downStream = downStream;
        this.maxRegions = maxRegions;
        this.regionEpochs = new long[maxRegions];
        visible = new int[maxRegions];
        frustum = new int[maxRegions];
        for (int i = 0; i < maxRegions; i++) {
            frustum[i] = 0;
            visible[i] = 0;
        }
    }

    private int fram = 0;
    //This is kind of evil in the fact that it just reuses the visibility buffer
    public void computeVisibility(int regionCount, Buffer regionVisibilityBuffer, short[] regionMapping) {
        RenderPerformanceProfiler.cpuStart(REGION_VISIBILITY);
        RenderPerformanceProfiler.gpuStart(REGION_VISIBILITY);
        try {
            computeVisibilityInternal(regionCount, regionVisibilityBuffer, regionMapping);
        } finally {
            RenderPerformanceProfiler.gpuEnd(REGION_VISIBILITY);
            RenderPerformanceProfiler.cpuEnd(REGION_VISIBILITY);
        }
    }

    private void computeVisibilityInternal(int regionCount, Buffer regionVisibilityBuffer, short[] regionMapping) {
        if (regionCount <= 0 || regionCount > maxRegions || regionMapping.length < regionCount) {
            throw new IllegalArgumentException("Invalid visibility snapshot size");
        }
        shader.bind();
        fram++;
        final int visibilityFrame = fram;
        glDrawMeshTasksNV(0,regionCount);
        RenderPerformanceProfiler.recordMeshWorkgroups(regionCount);
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

        // The download callback can run several frames later. Give it owned
        // mapping and per-region generation snapshots, and recycle both only
        // after the callback has finished.
        short[] mapping = this.mappingPool.poll();
        if (mapping == null) {
            mapping = new short[this.maxRegions];
        }
        long[] epochs = this.epochPool.poll();
        if (epochs == null) {
            epochs = new long[this.maxRegions];
        }
        System.arraycopy(regionMapping, 0, mapping, 0, regionCount);
        for (int i = 0; i < regionCount; i++) {
            int regionId = mapping[i] & 0xFFFF;
            epochs[i] = regionId < maxRegions ? regionEpochs[regionId] : 0;
        }
        final short[] callbackMapping = mapping;
        final long[] callbackEpochs = epochs;

        RenderPerformanceProfiler.recordVisibilityReadbackRequest(regionCount);
        downStream.download(regionVisibilityBuffer, 0, regionCount, ptr -> {
            try {
                for (int i = 0; i < regionCount; i++) {
                    int regionId = callbackMapping[i] & 0xFFFF;
                    if (regionId >= maxRegions
                            || regionEpochs[regionId] != callbackEpochs[i]) {
                        // This region was reset and its id may have been reused.
                        // Other regions in the same download remain valid.
                        continue;
                    }
                    frustum[regionId]++;
                    if (MemoryUtil.memGetByte(ptr + i) == 1) {
                        visible[regionId] = visibilityFrame;
                    }
                }
            } finally {
                RenderPerformanceProfiler.recordVisibilityReadbackComplete(regionCount);
                mappingPool.offer(callbackMapping);
                epochPool.offer(callbackEpochs);
            }
        });
    }


    public void delete() {
        shader.delete();
    }

    public void resetRegion(int id) {
        if (id < 0 || id >= maxRegions) {
            return;
        }
        regionEpochs[id]++;
        frustum[id] = 0;
        visible[id] = 0;
    }

    public int findMostLikelyLeastSeenRegion(int maxIndex) {
        int maxRank = Integer.MIN_VALUE;
        int id = -1;
        for (int i = 0; i < maxIndex; i++) {
            if (frustum[i] <= 200) continue;
            int rank =  - visible[i];
            if (maxRank < rank) {
                maxRank = rank;
                id = i;
            }
        }
        return id;
    }

    /** Selects only live regions, avoiding a scan of the allocator high-water mark. */
    public int findMostLikelyLeastSeenRegion(RegionManager regions) {
        int maxRank = Integer.MIN_VALUE;
        int id = -1;
        for (int i = regions.nextActiveRegionId(0); i >= 0; i = regions.nextActiveRegionId(i + 1)) {
            if (i >= frustum.length || !regions.regionExists(i) || frustum[i] <= 200) {
                continue;
            }
            int rank = -visible[i];
            if (maxRank < rank) {
                maxRank = rank;
                id = i;
            }
        }
        return id;
    }
}
