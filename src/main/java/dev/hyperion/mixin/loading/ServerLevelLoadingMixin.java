package dev.hyperion.mixin.loading;

import dev.hyperion.Hyperion;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerLevel.class)
public class ServerLevelLoadingMixin {

    @ModifyVariable(method = "setDefaultSpawnPos", at = @At("STORE"), index = 5, require = 0)
    private int hyperion$skipSpawnTicket(int spawnChunks) {
        return Hyperion.config.skip_spawn_chunks ? 0 : spawnChunks;
    }
}
