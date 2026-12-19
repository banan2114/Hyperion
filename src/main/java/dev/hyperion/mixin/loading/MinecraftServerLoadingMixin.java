package dev.hyperion.mixin.loading;

import dev.hyperion.Hyperion;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(MinecraftServer.class)
public class MinecraftServerLoadingMixin {

    @ModifyVariable(method = "prepareLevels", at = @At("STORE"), index = 5, require = 0)
    private int hyperion$skipSpawnChunks(int spawnChunks) {
        if (Hyperion.config.skip_spawn_chunks && spawnChunks != 0) {
            Hyperion.LOGGER.info("Ksyxis-порт: спавн-чанки отключены (быстрее вход). "
                    + "Фермы у спавна? Включи их через /forceload. "
                    + "Выключить: skip_spawn_chunks=false в hyperion-config.json");
            return 0;
        }
        return spawnChunks;
    }
}
