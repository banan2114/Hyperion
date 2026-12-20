package dev.hyperion.mixin.profiler;

import dev.hyperion.profiler.HyperionProfilerClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Handles the local /hyperion benchmark commands without a server command. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerProfilerMixin {
    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void hyperionProfiler$sendCommand(String command, CallbackInfo ci) {
        if (HyperionProfilerClient.onCommand(command)) {
            ci.cancel();
        }
    }

    @Inject(method = "sendUnsignedCommand", at = @At("HEAD"), cancellable = true)
    private void hyperionProfiler$sendUnsignedCommand(
            String command,
            CallbackInfoReturnable<Boolean> cir) {
        if (HyperionProfilerClient.onCommand(command)) {
            cir.setReturnValue(true);
        }
    }
}
