package dev.hyperion.exit.mixin;

import dev.hyperion.exit.FastQuit;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;
import java.util.List;

@Mixin(LevelStorageSource.class)
public abstract class LevelStorageSourceMixin {

    @Shadow
    @Final
    private Path baseDir;

    @Inject(method = "validateAndCreateAccess", at = @At("HEAD"))
    private void hyperion$waitForSaveOnSessionCreation(String levelName, CallbackInfoReturnable<LevelStorageSource.LevelStorageAccess> cir) {
        if (!FastQuit.allowMultipleServers()) {
            List<IntegratedServer> servers;
            synchronized (FastQuit.savingWorlds) {
                servers = List.copyOf(FastQuit.savingWorlds.keySet());
            }
            FastQuit.wait(servers);
        }
        FastQuit.getSavingWorld(this.baseDir.resolve(levelName)).ifPresent(FastQuit::wait);
    }

    // method_43418 — приватный метод в loadLevelSummaries: показывает
    // сохраняющиеся в фоне миры в списке миров (имя осталось
    // промежуточным и в mojmap, ломп его не переименовывает)
    @Inject(
            method = "method_43418",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/slf4j/Logger;warn(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"
            ),
            cancellable = true,
            require = 0
    )
    private void hyperion$addCurrentlySavingLevelsToWorldList(LevelStorageSource.LevelDirectory levelDirectory, CallbackInfoReturnable<LevelSummary> cir) {
        FastQuit.getSession(levelDirectory.path()).ifPresent(session -> {
            try (session) {
                cir.setReturnValue(session.getSummary(session.getDataTag()));
            } catch (Exception e) {
                FastQuit.error("Не удалось прочитать данные сохраняющегося мира!", e);
            }
        });
    }
}
