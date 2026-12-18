package dev.hyperion.mixin.loading;

import dev.hyperion.Hyperion;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Порт Ksyxis (MIT, Copyright (c) 2021-2026 VidTu):
 * не загружать спавн-чанки при старте мира.
 *
 * <p>MinecraftServer.prepareLevels читает гейм-правило spawnChunkRadius
 * (по умолчанию 2 → 5×5 спавн-чанков) и грузит их. Мы подменяем значение
 * на 0 — спавн-чанки не грузятся ни при входе, ни в фоне: быстрее загрузка
 * мира, меньше RAM и фоновых тиков.</p>
 *
 * <p>Внимание: фермы и механизмы у спавна перестают тикать — используй
 * {@code /forceload}, если они нужны. Отключение: skip_spawn_chunks=false
 * в config/hyperion-config.json. Автоматически выключается, если установлен
 * оригинальный Ksyxis.</p>
 */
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
