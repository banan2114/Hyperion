package dev.hyperion.mixin.loading;

import dev.hyperion.Hyperion;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Порт Ksyxis (MIT, Copyright (c) 2021-2026 VidTu):
 * не добавлять region-ticket на спавн при установке точки спавна
 * (ServerLevel.setDefaultSpawnPos читает spawnChunkRadius — подменяем на 0).
 * Дополняет MinecraftServerLoadingMixin: так спавн-чанки не грузятся и при
 * первичной установке спавна.
 */
@Mixin(ServerLevel.class)
public class ServerLevelLoadingMixin {

    @ModifyVariable(method = "setDefaultSpawnPos", at = @At("STORE"), index = 5, require = 0)
    private int hyperion$skipSpawnTicket(int spawnChunks) {
        return Hyperion.config.skip_spawn_chunks ? 0 : spawnChunks;
    }
}
