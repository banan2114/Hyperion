package dev.hyperion.worldgenprofile.mixin;

import dev.hyperion.worldgenprofile.ProfileTimer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;

@Mixin(MinecraftServer.class)
public abstract class WorldgenProfileServerMixin {
    @Inject(method = "prepareLevels", at = @At("HEAD"))
    private void hyperion$resetWorldgenProfile(CallbackInfo ci) {
        if (Boolean.getBoolean("hyperion.worldgen.probe")) {
            ProfileTimer.reset();
        }
    }

    @Inject(method = "halt(Z)V", at = @At("HEAD"))
    private void hyperion$writeWorldgenProfile(boolean halt, CallbackInfo ci) {
        if (!Boolean.getBoolean("hyperion.worldgen.probe")) {
            return;
        }
        try {
            ProfileTimer.writeReport(FabricLoader.getInstance().getGameDir().resolve("worldgen-profile-report.txt"));
        } catch (IOException exception) {
            throw new IllegalStateException("Could not write the worldgen profile report", exception);
        }
    }
}
