package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import dev.hyperion.util.FrameTimeProfiler;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.RenderPipeline.GL_DRAW_INDIRECT_ADDRESS_NV;
import static dev.hyperion.gl.shader.ShaderType.*;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.TRANSLUCENT_TERRAIN;
import static org.lwjgl.opengl.NVMeshShader.glMultiDrawMeshTasksIndirectNV;
import static org.lwjgl.opengl.NVVertexBufferUnifiedMemory.glBufferAddressRangeNV;

public class TranslucentTerrainRasterizer extends Phase {
    private final TerrainSampler samplers = new TerrainSampler();

    private final Shader shader = Shader.make()
            .addSource(TASK, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/translucent/task.glsl")))
            .addSource(MESH, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/translucent/mesh.glsl")))
            .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/frag.frag"), builder->{builder.add("TRANSLUCENT_PASS");}))
            .compile();

    //Translucency is rendered in a very cursed and incorrect way
    // it hijacks the unassigned indirect command dispatch and uses that to dispatch the translucent chunks as well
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
        RenderPerformanceProfiler.cpuStart(TRANSLUCENT_TERRAIN);
        RenderPerformanceProfiler.gpuStart(TRANSLUCENT_TERRAIN);
        if (legacyProfiler != null) {
            legacyProfiler.startQuery();
        }
        try {
            shader.bind();
            samplers.bind(blockId, lightId);

            //the +8*6 is to offset to the unassigned dispatch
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
            RenderPerformanceProfiler.gpuEnd(TRANSLUCENT_TERRAIN);
            RenderPerformanceProfiler.cpuEnd(TRANSLUCENT_TERRAIN);
            samplers.unbind();
        }
    }

    public void delete() {
        samplers.delete();
        shader.delete();
    }
}
