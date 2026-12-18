package dev.hyperion.exit;

import dev.hyperion.Hyperion;
import dev.hyperion.exit.mixin.LevelStorageSessionAccessor;
import dev.hyperion.exit.mixin.MinecraftAccessor;
import dev.hyperion.exit.mixin.MinecraftServerAccessor;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Порт FastQuit (MIT, Copyright (c) 2022-2025 KingContaria / contaria):
 * при выходе из одиночного мира клиент возвращается на титульный экран
 * сразу, а сохранение мира продолжается в фоне. При закрытии игры и
 * краше — дожидается завершения сохранения, чтобы данные не потерялись.
 *
 * <p>Отключается, если установлен настоящий FastQuit (HyperionMixinPlugin),
 * а также опционально через fast_exit в config/hyperion-config.json.</p>
 */
public final class FastQuit {

    /**
     * Все currently saving {@link IntegratedServer}'ы с информацией о мире.
     */
    public static final Map<IntegratedServer, WorldInfo> savingWorlds = Collections.synchronizedMap(new HashMap<>());

    /**
     * Сессии {@link LevelStorageSource.LevelStorageAccess}, занятые FastQuit:
     * закрываются только если больше никем не используются.
     */
    public static final List<LevelStorageSource.LevelStorageAccess> occupiedSessions = Collections.synchronizedList(new ArrayList<>());

    private static final List<String> MODS_THAT_CONFLICT_WITH_MULTIPLE_SERVERS = Stream.of("quilt_biome", "fastback", "ixeris")
            .flatMap(id -> FabricLoader.getInstance().getModContainer(id).stream())
            .map(ModContainer::getMetadata)
            .map(ModMetadata::getId)
            .toList();

    private FastQuit() {
    }

    public static void log(String msg) {
        Hyperion.LOGGER.info("[FastExit] {}", msg);
    }

    public static void warn(String msg) {
        Hyperion.LOGGER.warn("[FastExit] {}", msg);
    }

    public static void error(String msg, Throwable throwable) {
        Hyperion.LOGGER.error("[FastExit] {}", msg, throwable);
    }

    /**
     * @return false, если конфликтующий мод загружен или опция выключена.
     */
    public static boolean allowMultipleServers() {
        if (!MODS_THAT_CONFLICT_WITH_MULTIPLE_SERVERS.isEmpty()) {
            return false;
        }
        return Hyperion.config.fast_exit_allow_multiple_worlds;
    }

    /**
     * Дожидается завершения всех сохраняющихся миров при закрытии игры.
     */
    public static void exit() {
        try {
            log("Закрытие игры — жду завершения сохранения...");
            wait(savingWorlds.keySet());
        } catch (Throwable throwable) {
            error("Что-то пошло не так при ожидании сохранения!", throwable);
            savingWorlds.forEach((server, info) -> {
                try {
                    server.getRunningThread().join();
                } catch (Throwable t) {
                    error("Не удалось дождаться \"" + server.getWorldData().getLevelName() + "\"", t);
                }
            });
        }
    }

    public static void wait(IntegratedServer server) {
        wait(Collections.singleton(server), null);
    }

    public static void wait(IntegratedServer server, @Nullable CallbackInfo cancellable) {
        wait(Collections.singleton(server), cancellable);
    }

    public static void wait(java.util.Collection<IntegratedServer> servers) {
        wait(servers, null);
    }

    /**
     * Ждёт завершения сохранения миров, рисуя WaitingScreen.
     * Если дан cancellable — пользователь может отменить ожидание.
     */
    public static void wait(java.util.Collection<IntegratedServer> servers, @Nullable CallbackInfo cancellable) {
        if (servers == null || servers.isEmpty()) {
            return;
        }

        Minecraft client = Minecraft.getInstance();

        if (!client.isSameThread()) {
            if (servers.stream().anyMatch(server -> Thread.currentThread() == server.getRunningThread())) {
                throw new IllegalStateException("FastQuit.wait() вызван из потока сервера, который должен завершиться!");
            }
            client.submit(() -> wait(servers)).join();
            return;
        }

        Screen oldScreen = client.screen;

        String names = String.join("\" & \"", servers.stream().map(server -> server.getWorldData().getLevelName()).toList());
        Component stillSaving = Component.literal("Сохранение мира: \"" + names + "\"...");
        log(stillSaving.getString());

        servers.forEach(server -> server.getRunningThread().setPriority(Thread.NORM_PRIORITY));

        try {
            client.setScreen(new WaitingScreen(stillSaving, cancellable));

            while (servers.stream().anyMatch(server -> !server.isShutdown())) {
                if (cancellable != null && cancellable.isCancelled()) {
                    int priority = Hyperion.config.fast_exit_background_priority;
                    if (priority != 0) {
                        servers.forEach(server -> server.getRunningThread().setPriority(priority));
                    }
                    log("Ожидание сохранения отменено пользователем.");
                    break;
                }
                ((MinecraftAccessor) client).fastquit$runTick(false);
            }
        } finally {
            client.setScreen(oldScreen);
        }
    }

    /**
     * @return currently saving сервер, чей мир лежит по данному пути
     */
    public static Optional<IntegratedServer> getSavingWorld(Path path) {
        // noinspection resource
        return savingWorlds.keySet().stream()
                .filter(server -> ((LevelStorageSessionAccessor) ((MinecraftServerAccessor) server).fastquit$getStorageSource())
                        .fastquit$getLevelDirectory().path().equals(path))
                .findFirst();
    }

    /**
     * @return currently saving сервер, использующий данную сессию
     */
    public static Optional<IntegratedServer> getSavingWorld(LevelStorageSource.LevelStorageAccess session) {
        // noinspection resource
        return savingWorlds.keySet().stream()
                .filter(server -> ((MinecraftServerAccessor) server).fastquit$getStorageSource() == session)
                .findFirst();
    }

    /**
     * @apiNote Не забудь {@link LevelStorageSource.LevelStorageAccess#close()} после использования!
     * @return сессия currently saving мира по пути (блокировка остаётся у сохраняющегося сервера)
     */
    public static Optional<LevelStorageSource.LevelStorageAccess> getSession(Path path) {
        return getSavingWorld(path).flatMap(server -> {
            LevelStorageSource.LevelStorageAccess session;
            synchronized (session = ((MinecraftServerAccessor) server).fastquit$getStorageSource()) {
                // noinspection resource
                if (((LevelStorageSessionAccessor) session).fastquit$getLock().isValid()) {
                    occupiedSessions.add(session);
                    return Optional.of(session);
                }
            }
            return Optional.empty();
        });
    }
}
