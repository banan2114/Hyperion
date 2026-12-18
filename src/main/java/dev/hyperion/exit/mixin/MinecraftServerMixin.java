package dev.hyperion.exit.mixin;

import dev.hyperion.Hyperion;
import dev.hyperion.exit.FastQuit;
import dev.hyperion.exit.WorldInfo;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Порт FastQuit (MIT): завершение фонового сохранения.
 *
 * <ul>
 *   <li>onServerExit — убирает сервер из savingWorlds, показывает тост
 *       «мир сохранён (время)»;</li>
 *   <li>stopServer — не сохраняет игроков, если мир удаляется;</li>
 *   <li>saveAllChunks — не сохраняет мир, если он удаляется.</li>
 * </ul>
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Inject(method = "onServerExit", at = @At("RETURN"))
    private void hyperion$finishSaving(CallbackInfo ci) {
        //noinspection ConstantConditions
        if ((Object) this instanceof IntegratedServer server) {
            WorldInfo info = FastQuit.savingWorlds.remove(server);

            if (info == null) {
                if (Hyperion.config.fast_exit) {
                    FastQuit.warn("\"" + server.getWorldData().getLevelName() + "\" не был зарегистрирован в savingWorlds!");
                }
                return;
            }

            MutableComponent description = info.deleted
                    ? net.minecraft.network.chat.Component.literal("Мир \"" + server.getWorldData().getLevelName() + "\" удалён")
                    : net.minecraft.network.chat.Component.literal("Мир \"" + server.getWorldData().getLevelName()
                    + "\" сохранён (" + info.getTimeSaving() + ")");

            if (Hyperion.config.fast_exit_toast && !info.deleted) {
                Minecraft client = Minecraft.getInstance();
                client.submit(() -> SystemToast.add(client.getToasts(), SystemToast.SystemToastId.WORLD_BACKUP,
                        net.minecraft.network.chat.Component.literal("Быстрый выход"), description));
            }
            FastQuit.log(description.getString());
        }
    }

    @WrapWithCondition(
            method = "stopServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;saveAll()V"
            )
    )
    private boolean hyperion$cancelPlayerSavingIfDeleted(PlayerList playerList) {
        if (hyperion$isDeleted()) {
            LOGGER.info("Сохранение игроков отменено — мир удаляется");
            return false;
        }
        return true;
    }

    @Inject(
            method = "saveAllChunks",
            at = {
                    @At(
                            value = "INVOKE",
                            target = "Ljava/util/Iterator;next()Ljava/lang/Object;"
                    ),
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;saveDataTag(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/storage/WorldData;Lnet/minecraft/nbt/CompoundTag;)V"
                    )
            },
            cancellable = true
    )
    private void hyperion$cancelSavingIfDeleted(CallbackInfoReturnable<Boolean> cir) {
        if (hyperion$isDeleted()) {
            LOGGER.info("Сохранение мира отменено — мир удаляется");
            cir.setReturnValue(false);
        }
    }

    @Unique
    private boolean hyperion$isDeleted() {
        WorldInfo info = FastQuit.savingWorlds.get(this);
        return info != null && info.deleted;
    }
}
