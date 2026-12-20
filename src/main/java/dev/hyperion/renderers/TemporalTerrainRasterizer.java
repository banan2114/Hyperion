package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.RenderPipeline.GL_DRAW_INDIRECT_ADDRESS_NV;
import static dev.hyperion.gl.shader.ShaderType.*;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.TEMPORAL_TERRAIN;
import static org.lwjgl.opengl.NVMeshShader.glMultiDrawMeshTasksIndirectNV;
import static org.lwjgl.opengl.NVVertexBufferUnifiedMemory.glBufferAddressRangeNV;

public class TemporalTerrainRasterizer extends Phase {
    private final TerrainSampler samplers = new TerrainSampler();
    private final Shader shader = Shader.make()
            .addSource(TASK, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/temporal_task.glsl")))
            .addSource(MESH, ShaderLoader.parse(
                    ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/mesh.glsl"),
                    builder -> builder.add("TEMPORAL_TERRAIN")))
            .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/frag.frag"))).compile();

    public void raster(int regionCount, long commandAddr, int blockId, int lightId) {
        RenderPerformanceProfiler.cpuStart(TEMPORAL_TERRAIN);
        RenderPerformanceProfiler.gpuStart(TEMPORAL_TERRAIN);
        try {
            shader.bind();
            samplers.bind(blockId, lightId);

            glBufferAddressRangeNV(GL_DRAW_INDIRECT_ADDRESS_NV, 0, commandAddr, regionCount*8L);//Bind the command buffer
            glMultiDrawMeshTasksIndirectNV(0, regionCount, 0);
            RenderPerformanceProfiler.recordMeshWorkgroups(regionCount);
        } finally {
            RenderPerformanceProfiler.gpuEnd(TEMPORAL_TERRAIN);
            RenderPerformanceProfiler.cpuEnd(TEMPORAL_TERRAIN);
            samplers.unbind();
        }
    }

    public void delete() {
        samplers.delete();
        shader.delete();
    }
}
