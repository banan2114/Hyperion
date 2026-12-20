package dev.hyperion.worldgenprobe.mixin;

import dev.hyperion.worldgenprobe.WorldgenProbe;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public abstract class WorldgenProbeServerMixin {
    @Inject(method = "prepareLevels", at = @At("RETURN"))
    private void hyperion$runWorldgenProbe(CallbackInfo ci) {
        if (Boolean.getBoolean("hyperion.worldgen.probe")) {
            WorldgenProbe.run((MinecraftServer) (Object) this);
        }
    }
}
