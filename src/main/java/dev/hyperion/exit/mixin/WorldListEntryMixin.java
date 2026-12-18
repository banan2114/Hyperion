package dev.hyperion.exit.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.hyperion.exit.FastQuit;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Порт FastQuit (MIT): редактирование/пересоздание/удаление мира, который
 * ещё сохраняется, — берём сессию из FastQuit вместо новой (иначе
 * конфликт блокировки).
 */
@Mixin(WorldSelectionList.WorldListEntry.class)
public abstract class WorldListEntryMixin {

    @WrapOperation(
            method = {"editWorld", "recreateWorld"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/LevelStorageSource;validateAndCreateAccess(Ljava/lang/String;)Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;"
            ),
            require = 2
    )
    private LevelStorageSource.LevelStorageAccess hyperion$editSavingWorld(LevelStorageSource storage, String directoryName, Operation<LevelStorageSource.LevelStorageAccess> original) {
        return FastQuit.getSession(storage.getBaseDir().resolve(directoryName))
                .orElseGet(() -> original.call(storage, directoryName));
    }

    @WrapOperation(
            method = "doDeleteWorld",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/LevelStorageSource;createAccess(Ljava/lang/String;)Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;"
            )
    )
    private LevelStorageSource.LevelStorageAccess hyperion$deleteSavingWorld(LevelStorageSource storage, String directoryName, Operation<LevelStorageSource.LevelStorageAccess> original) {
        return FastQuit.getSession(storage.getBaseDir().resolve(directoryName))
                .orElseGet(() -> original.call(storage, directoryName));
    }
}
