package dev.hyperion.mixin.profiler;

import dev.hyperion.profiler.HyperionProfilerClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Production whole-frame hook; no test-only source-set classes are involved. */
@Mixin(Minecraft.class)
public abstract class MinecraftProfilerMixin {
    @Inject(method = "runTick", at = @At("RETURN"))
    private void hyperionProfiler$frameEnd(boolean tick, CallbackInfo ci) {
        HyperionProfilerClient.onFrameEnd((Minecraft) (Object) this);
    }
}
