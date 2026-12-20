package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.gl.shader.ShaderType.*;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.SECTION_RASTER;
import static org.lwjgl.opengl.NVMeshShader.glDrawMeshTasksNV;

public class SectionRasterizer extends Phase {

    private final Shader shader = Shader.make()
            .addSource(TASK, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/section_raster/task.glsl")))
            .addSource(MESH, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/section_raster/mesh.glsl")))
            .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/section_raster/fragment.glsl"))).compile();

    public void raster(int regionCount) {
        RenderPerformanceProfiler.cpuStart(SECTION_RASTER);
        RenderPerformanceProfiler.gpuStart(SECTION_RASTER);
        try {
            shader.bind();
            glDrawMeshTasksNV(0, regionCount);
            RenderPerformanceProfiler.recordMeshWorkgroups(regionCount);
        } finally {
            RenderPerformanceProfiler.gpuEnd(SECTION_RASTER);
            RenderPerformanceProfiler.cpuEnd(SECTION_RASTER);
        }
    }

    public void delete() {
        shader.delete();
    }
}
