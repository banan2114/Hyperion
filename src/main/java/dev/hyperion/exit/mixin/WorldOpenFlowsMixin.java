package dev.hyperion.exit.mixin;

import dev.hyperion.exit.FastQuit;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт FastQuit (MIT): при загрузке мира, который ещё сохраняется,
 * ждём завершения сохранения (с отменой по кнопке «Назад»).
 */
@Mixin(WorldOpenFlows.class)
public abstract class WorldOpenFlowsMixin {

    @Shadow
    @Final
    private LevelStorageSource levelSource;

    @Inject(method = "openWorld(Ljava/lang/String;Ljava/lang/Runnable;)V", at = @At("HEAD"), cancellable = true)
    private void hyperion$waitForSaveOnWorldLoad(String levelName, Runnable onCancel, CallbackInfo ci) {
        FastQuit.getSavingWorld(this.levelSource.getBaseDir().resolve(levelName))
                .ifPresent(server -> FastQuit.wait(server, ci));
        if (ci.isCancelled()) {
            onCancel.run();
        }
    }
}
