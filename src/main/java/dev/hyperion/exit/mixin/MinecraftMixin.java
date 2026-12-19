package dev.hyperion.exit.mixin;

import dev.hyperion.exit.FastQuit;
import dev.hyperion.exit.WorldInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Порт FastQuit (MIT): ядро быстрого выхода.
 *
 * <p>В disconnect(Screen,boolean) ваниль ждёт полной остановки
 * интегрированного сервера ({@code IntegratedServer.isShutdown()}) прямо в
 * клиентском потоке. Мы подменяем результат на true: сервер регистрируется
 * в {@link FastQuit#savingWorlds} и продолжает сохраняться в фоне, а
 * клиент сразу уходит на титульный экран.</p>
 *
 * <p>При закрытии игры (stop) и краше — наоборот, дожидаемся всех
 * сохранений через {@link FastQuit#exit()}, чтобы не потерять данные.</p>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Redirect(
            method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/server/IntegratedServer;isShutdown()Z"
            )
    )
    private boolean hyperion$fastExit(IntegratedServer server) {
        if (!dev.hyperion.Hyperion.config.fast_exit) {
            return server.isShutdown();
        }
        FastQuit.savingWorlds.put(server, new WorldInfo());

        int priority = dev.hyperion.Hyperion.config.fast_exit_background_priority;
        if (priority != 0) {
            server.getRunningThread().setPriority(priority);
        }

        FastQuit.log("Мир \"" + server.getWorldData().getLevelName() + "\" отключён от клиента — сохраняется в фоне.");
        return true;
    }

    @Inject(
            // In 1.21.1 stop() only clears running; destroy() performs the
            // disconnect before closing the client resources.
            method = "destroy",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;disconnect()V",
                    shift = At.Shift.AFTER
            )
    )
    private void hyperion$waitForSaveOnShutdown(CallbackInfo ci) {
        FastQuit.exit();
    }

    @Inject(
            method = "crash(Lnet/minecraft/client/Minecraft;Ljava/io/File;Lnet/minecraft/CrashReport;)V",
            at = @At("HEAD")
    )
    private static void hyperion$waitForSaveOnCrash(CallbackInfo ci) {
        FastQuit.exit();
    }
}
