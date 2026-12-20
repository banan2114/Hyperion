package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.gl.shader.ShaderType.FRAGMENT;
import static dev.hyperion.gl.shader.ShaderType.MESH;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.REGION_RASTER;
import static org.lwjgl.opengl.NVMeshShader.glDrawMeshTasksNV;

public class RegionRasterizer extends Phase {
    private final Shader shader = Shader.make()
                    .addSource(MESH, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/region_raster/mesh.glsl")))
                    .addSource(FRAGMENT, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "occlusion/region_raster/fragment.frag")))
                    .compile();

    public void raster(int regionCount) {
        RenderPerformanceProfiler.cpuStart(REGION_RASTER);
        RenderPerformanceProfiler.gpuStart(REGION_RASTER);
        try {
            shader.bind();
            glDrawMeshTasksNV(0, regionCount);
            RenderPerformanceProfiler.recordMeshWorkgroups(regionCount);
        } finally {
            RenderPerformanceProfiler.gpuEnd(REGION_RASTER);
            RenderPerformanceProfiler.cpuEnd(REGION_RASTER);
        }
    }

    public void delete() {
        shader.delete();
    }
}
