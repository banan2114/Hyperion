package dev.hyperion.mixin.minecraft;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LevelRenderer.class)
public interface LevelRendererUpscalingAccessor {
    @Invoker("shouldShowEntityOutlines")
    boolean hyperion$shouldShowEntityOutlines();
}
