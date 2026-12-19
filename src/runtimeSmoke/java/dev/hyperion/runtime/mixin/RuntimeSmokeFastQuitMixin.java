package dev.hyperion.runtime.mixin;

import dev.hyperion.exit.FastQuit;
import dev.hyperion.runtime.RuntimeSmoke;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only observer; it does not change FastQuit's shutdown behavior. */
@Mixin(FastQuit.class)
public abstract class RuntimeSmokeFastQuitMixin {
    @Inject(method = "exit", at = @At("HEAD"))
    private static void hyperionRuntimeSmoke$exitStart(CallbackInfo ci) {
        RuntimeSmoke.onFastQuitExitStart();
    }

    @Inject(method = "exit", at = @At("RETURN"))
    private static void hyperionRuntimeSmoke$exitEnd(CallbackInfo ci) {
        RuntimeSmoke.onFastQuitExitEnd();
    }
}
