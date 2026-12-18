package dev.hyperion.exit.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.serialization.Dynamic;
import dev.hyperion.exit.FastQuit;
import dev.hyperion.exit.Synchronized;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.DirectoryLock;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import net.minecraft.world.level.storage.PlayerDataStorage;
import net.minecraft.world.level.storage.WorldData;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Порт FastQuit (MIT): потокобезопасная работа с сессией сохраняющегося
 * мира (методы сессии объявлены synchronized через {@link Synchronized}),
 * плюс ожидание сохранения перед бэкапом/удалением и корректное закрыпие
 * блокировки сессии.
 */
@Mixin(LevelStorageSource.LevelStorageAccess.class)
public abstract class LevelStorageAccessMixin {

    @Shadow
    @Final
    private String levelId;

    @Synchronized
    @Shadow
    public abstract PlayerDataStorage createPlayerStorage();

    @Synchronized
    @Shadow
    public abstract @Nullable LevelSummary getSummary(Dynamic<?> dynamic);

    @Synchronized
    @Shadow
    private @Nullable Dynamic<?> getDataTag(boolean old) throws IOException {
        throw new AssertionError();
    }

    @Synchronized
    @Shadow
    public abstract void saveDataTag(RegistryAccess registryAccess, WorldData worldData, @Nullable CompoundTag tag);

    @Synchronized
    @Shadow
    public abstract long makeWorldBackup() throws IOException;

    @Synchronized
    @Shadow
    public abstract void deleteLevel() throws IOException;

    @Synchronized
    @Shadow
    private void modifyLevelDataWithoutDatafix(Consumer<CompoundTag> compoundTagProcessor) throws IOException {
        throw new AssertionError();
    }

    @Synchronized
    @Shadow
    public abstract void close() throws IOException;

    // Fallback: бэкап из любого места, а не только из EditWorldScreen
    @Inject(method = "makeWorldBackup", at = @At("HEAD"))
    private void hyperion$waitForSaveOnBackup(CallbackInfoReturnable<Long> cir) {
        this.hyperion$getSavingWorld().ifPresent(FastQuit::wait);
    }

    @Inject(method = "deleteLevel", at = @At("TAIL"))
    private void hyperion$deleteSavingWorld(CallbackInfo ci) {
        this.hyperion$getSavingWorld().map(FastQuit.savingWorlds::get).ifPresent(info -> info.deleted = true);
    }

    @WrapWithCondition(
            method = "close",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/DirectoryLock;close()V"
            )
    )
    private boolean hyperion$checkSessionClose(DirectoryLock lock) {
        return !FastQuit.occupiedSessions.remove((LevelStorageSource.LevelStorageAccess) (Object) this);
    }

    @Inject(method = "checkLock", at = @At("HEAD"))
    private void hyperion$warnIfUnSynchronizedSessionAccess(CallbackInfo ci) {
        if (!Thread.holdsLock(this)) {
            this.hyperion$getSavingWorld().ifPresent(server -> {
                FastQuit.warn("Несинхронизированный доступ к сессии \"" + this.levelId + "\"!");
                if (!server.isSameThread()) {
                    FastQuit.wait(server);
                }
            });
        }
    }

    @Unique
    private Optional<IntegratedServer> hyperion$getSavingWorld() {
        return FastQuit.getSavingWorld((LevelStorageSource.LevelStorageAccess) (Object) this);
    }
}
