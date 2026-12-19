package dev.hyperion.runtime.mixin;

import dev.hyperion.runtime.RuntimeSmoke;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only frame hooks; this class is not included in the production JAR. */
@Mixin(Minecraft.class)
public abstract class RuntimeSmokeMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void hyperionRuntimeSmoke$frameStart(boolean tick, CallbackInfo ci) {
        RuntimeSmoke.onFrameStart((Minecraft) (Object) this);
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void hyperionRuntimeSmoke$frameEnd(boolean tick, CallbackInfo ci) {
        RuntimeSmoke.onFrameEnd();
    }
}
