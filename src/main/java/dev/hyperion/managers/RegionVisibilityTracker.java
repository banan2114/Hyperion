package dev.hyperion.managers;

import dev.hyperion.gl.buffers.Buffer;
import dev.hyperion.gl.shader.Shader;
import dev.hyperion.sodiumCompat.ShaderLoader;
import dev.hyperion.util.DownloadTaskStream;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayDeque;
import java.util.Deque;

import static dev.hyperion.gl.shader.ShaderType.FRAGMENT;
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
    private final Deque<short[]> mappingPool = new ArrayDeque<>();

    public RegionVisibilityTracker(DownloadTaskStream downStream, int maxRegions) {
        this.downStream = downStream;
        this.maxRegions = maxRegions;
        visible = new int[maxRegions];
        frustum = new int[maxRegions];
        for (int i = 0; i < maxRegions; i++) {
            frustum[i] = 0;
            visible[i] = 0;
        }
    }

    private int fram = 0;
    private long epoch = 0;
    //This is kind of evil in the fact that it just reuses the visibility buffer
    public void computeVisibility(int regionCount, Buffer regionVisibilityBuffer, short[] regionMapping) {
        if (regionCount <= 0 || regionCount > maxRegions || regionMapping.length < regionCount) {
            throw new IllegalArgumentException("Invalid visibility snapshot size");
        }
        shader.bind();
        fram++;
        final int visibilityFrame = fram;
        final long callbackEpoch = epoch;
        glDrawMeshTasksNV(0,regionCount);
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

        // The download callback can run several frames later. Give it an owned snapshot
        // and recycle that snapshot only after the callback has finished.
        short[] mapping = this.mappingPool.poll();
        if (mapping == null) {
            mapping = new short[this.maxRegions];
        }
        System.arraycopy(regionMapping, 0, mapping, 0, regionCount);
        final short[] callbackMapping = mapping;

        downStream.download(regionVisibilityBuffer, 0, regionCount, ptr -> {
            try {
                // A reset can recycle a region id before this callback runs.
                // Dropping the whole snapshot is conservative and prevents an
                // old download from updating the new region's statistics.
                if (callbackEpoch != epoch) {
                    return;
                }
                for (int i = 0; i < regionCount; i++) {
                    int regionId = callbackMapping[i] & 0xFFFF;
                    if (regionId >= maxRegions) {
                        continue;
                    }
                    frustum[regionId]++;
                    if (MemoryUtil.memGetByte(ptr + i) == 1) {
                        visible[regionId] = visibilityFrame;
                    }
                }
            } finally {
                mappingPool.offer(callbackMapping);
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
        epoch++;
        frustum[id] = 0;
        visible[id] = 0;
    }

    public int findMostLikelyLeastSeenRegion(int maxIndex) {
        int maxRank = Integer.MIN_VALUE;
        int id = -1;
        for (int i = 0; i < maxIndex; i++) {
            if (frustum[i] <= 200) continue;
            int rank =  - visible[i];
            //int rank = -visible[i];
            if (maxRank < rank) {
                maxRank = rank;
                id = i;
            }
        }
        return id;
    }
}
