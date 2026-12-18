package dev.hyperion.mixin.sodium;

import dev.hyperion.Hyperion;
import dev.hyperion.HyperionWorldRenderer;
import dev.hyperion.sodiumCompat.IHyperionWorldRendererSetter;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.BuilderTaskOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collection;

import static dev.hyperion.Hyperion.LOGGER;

@Mixin(value = RenderRegionManager.class, remap = false)
public abstract class MixinRenderRegionManager implements IHyperionWorldRendererSetter {
    @Unique private HyperionWorldRenderer renderer;

    @Shadow
    protected abstract void uploadResults(CommandList commandList, RenderRegion region, Collection<BuilderTaskOutput> results);

    @Redirect(method = "uploadResults(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Ljava/util/Collection;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegionManager;uploadResults(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;Ljava/util/Collection;)V"))
    private void redirectUpload(RenderRegionManager instance, CommandList cmdList, RenderRegion pass, Collection<BuilderTaskOutput> results) {
        if (Hyperion.IS_ENABLED) {
            for (BuilderTaskOutput result : results) {
                renderer.uploadBuildResult(result);
            }
        } else {
            uploadResults(cmdList, pass, results);
        }
    }

    @Override
    public void setWorldRenderer(HyperionWorldRenderer renderer) {
        this.renderer = renderer;
    }
}
