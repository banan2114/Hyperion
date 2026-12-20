package dev.hyperion.renderers;

import dev.hyperion.gl.shader.Shader;
import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.sodiumCompat.ShaderLoader;
import net.minecraft.resources.ResourceLocation;

import static dev.hyperion.gl.shader.ShaderType.COMPUTE;
import static dev.hyperion.profiler.RenderPerformanceProfiler.Stage.REGION_SECTION_SORT;
import static org.lwjgl.opengl.GL43C.glDispatchCompute;

public class SortRegionSectionPhase extends Phase {
    private final Shader shader = Shader.make()
            .addSource(COMPUTE, ShaderLoader.parse(ResourceLocation.fromNamespaceAndPath("hyperion", "sorting/region_section_sorter.comp")))
            .compile();

    public SortRegionSectionPhase() {
    }

    public void dispatch(int sortingRegionCount) {
        RenderPerformanceProfiler.cpuStart(REGION_SECTION_SORT);
        RenderPerformanceProfiler.gpuStart(REGION_SECTION_SORT);
        try {
            shader.bind();
            glDispatchCompute(sortingRegionCount, 1, 1);
            RenderPerformanceProfiler.recordComputeWorkgroups(sortingRegionCount);
        } finally {
            RenderPerformanceProfiler.gpuEnd(REGION_SECTION_SORT);
            RenderPerformanceProfiler.cpuEnd(REGION_SECTION_SORT);
        }
    }

    public void delete() {
        shader.delete();
    }
}
