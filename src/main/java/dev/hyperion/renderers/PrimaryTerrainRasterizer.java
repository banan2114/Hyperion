package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import dev.hyperion.util.FrameTimeProfiler;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.RenderPipeline.GL_DRAW_INDIRECT_ADDRESS_NV;
import static dev.hyperion.gl.shader.ShaderType.*;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.PRIMARY_TERRAIN;
import static org.lwjgl.opengl.NVMeshShader.glMultiDrawMeshTasksIndirectNV;
import static org.lwjgl.opengl.NVVertexBufferUnifiedMemory.glBufferAddressRangeNV;

public class PrimaryTerrainRasterizer extends Phase {
    private final TerrainSampler samplers = new TerrainSampler();
    private final Shader shader = Shader.make()
            .addSource(TASK, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/task.glsl")))
            .addSource(MESH, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/mesh.glsl")))
            .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/frag.frag"))).compile();

    /** Compatibility overload for the previous debug-profiler call signature. */
    public void raster(int regionCount, long commandAddr, int blockId, int lightId,
                       FrameTimeProfiler frameTimeProfiler) {
        rasterInternal(regionCount, commandAddr, blockId, lightId, frameTimeProfiler);
    }

    public void raster(int regionCount, long commandAddr, int blockId, int lightId) {
        rasterInternal(regionCount, commandAddr, blockId, lightId, null);
    }

    private void rasterInternal(int regionCount, long commandAddr, int blockId, int lightId,
                                FrameTimeProfiler legacyProfiler) {
        RenderPerformanceProfiler.cpuStart(PRIMARY_TERRAIN);
        RenderPerformanceProfiler.gpuStart(PRIMARY_TERRAIN);
        if (legacyProfiler != null) {
            legacyProfiler.startQuery();
        }
        try {
            shader.bind();
            samplers.bind(blockId, lightId);

            glBufferAddressRangeNV(GL_DRAW_INDIRECT_ADDRESS_NV, 0, commandAddr, regionCount*8L);//Bind the command buffer
            glMultiDrawMeshTasksIndirectNV(0, regionCount, 0);
            if (legacyProfiler != null) {
                legacyProfiler.endQuery();
            }
            RenderPerformanceProfiler.recordMeshWorkgroups(regionCount);
        } finally {
            if (legacyProfiler != null) {
                legacyProfiler.endQuery();
            }
            RenderPerformanceProfiler.gpuEnd(PRIMARY_TERRAIN);
            RenderPerformanceProfiler.cpuEnd(PRIMARY_TERRAIN);
            samplers.unbind();
        }
    }

    public void delete() {
        samplers.delete();
        shader.delete();
    }
}
