package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.sodiumCompat.ShaderLoader;
import dev.hyperion.util.FrameTimeProfiler;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.RenderPipeline.GL_DRAW_INDIRECT_ADDRESS_NV;
import static dev.hyperion.gl.shader.ShaderType.*;
import static org.lwjgl.opengl.NVMeshShader.glMultiDrawMeshTasksIndirectNV;
import static org.lwjgl.opengl.NVVertexBufferUnifiedMemory.glBufferAddressRangeNV;

public class PrimaryTerrainRasterizer extends Phase {
    private final TerrainSampler samplers = new TerrainSampler();
    private final Shader shader = Shader.make()
            .addSource(TASK, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/task.glsl")))
            .addSource(MESH, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/mesh.glsl")))
            .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "terrain/frag.frag"))).compile();

    public void raster(int regionCount, long commandAddr, int blockId, int lightId, FrameTimeProfiler frameTimeProfiler) {
        shader.bind();
        samplers.bind(blockId, lightId);

        glBufferAddressRangeNV(GL_DRAW_INDIRECT_ADDRESS_NV, 0, commandAddr, regionCount*8L);//Bind the command buffer
        frameTimeProfiler.startQuery();
        glMultiDrawMeshTasksIndirectNV( 0, regionCount, 0);
        frameTimeProfiler.endQuery();
        samplers.unbind();
    }

    public void delete() {
        samplers.delete();
        shader.delete();
    }
}
