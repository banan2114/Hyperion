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

public final class FastQuit {

    /**
     * Все currently saving {@link IntegratedServer}'ы с информацией о мире.
     */
    public static final Map<IntegratedServer, WorldInfo> savingWorlds = Collections.synchronizedMap(new HashMap<>());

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
            List<IntegratedServer> servers = savingWorldSnapshot();
            log("Закрытие игры — жду завершения сохранения...");
            wait(servers);
        } catch (Throwable throwable) {
            error("Что-то пошло не так при ожидании сохранения!", throwable);
            // A synchronizedMap does not synchronize iteration of its views.
            // Use another snapshot here as background saves may remove entries.
            for (IntegratedServer server : savingWorldSnapshot()) {
                try {
                    server.getRunningThread().join();
                } catch (Throwable t) {
                    error("Не удалось дождаться \"" + server.getWorldData().getLevelName() + "\"", t);
                }
            }
        }
    }

    /**
     * Returns a stable iteration snapshot. The lock must be the map itself,
     * not the map's keySet view.
     */
    private static List<IntegratedServer> savingWorldSnapshot() {
        synchronized (savingWorlds) {
            return List.copyOf(savingWorlds.keySet());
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

    public static void wait(java.util.Collection<IntegratedServer> servers, @Nullable CallbackInfo cancellable) {
        if (servers == null) {
            return;
        }
        // Callers can pass a synchronized map's live keySet. Use the map's
        // mutex explicitly: a synchronizedMap's view does not make arbitrary
        // iteration safe, and its mutex is the map itself rather than the view.
        // The copy also keeps the wait stable while background saves add or
        // remove worlds.
        List<IntegratedServer> snapshot;
        synchronized (savingWorlds) {
            snapshot = List.copyOf(servers);
        }
        if (snapshot.isEmpty()) {
            return;
        }

        Minecraft client = Minecraft.getInstance();

        if (!client.isSameThread()) {
            if (snapshot.stream().anyMatch(server -> Thread.currentThread() == server.getRunningThread())) {
                throw new IllegalStateException("FastQuit.wait() вызван из потока сервера, который должен завершиться!");
            }
            client.submit(() -> wait(snapshot, cancellable)).join();
            return;
        }

        Screen oldScreen = client.screen;

        String names = String.join("\" & \"", snapshot.stream().map(server -> server.getWorldData().getLevelName()).toList());
        Component stillSaving = Component.literal("Сохранение мира: \"" + names + "\"...");
        log(stillSaving.getString());

        snapshot.forEach(server -> server.getRunningThread().setPriority(Thread.NORM_PRIORITY));

        try {
            client.setScreen(new WaitingScreen(stillSaving, cancellable));

            while (snapshot.stream().anyMatch(server -> !server.isShutdown())) {
                if (cancellable != null && cancellable.isCancelled()) {
                    int priority = Hyperion.config.fast_exit_background_priority;
                    if (priority != 0) {
                        snapshot.forEach(server -> server.getRunningThread().setPriority(priority));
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
        return savingWorldSnapshot().stream()
                .filter(server -> ((LevelStorageSessionAccessor) ((MinecraftServerAccessor) server).fastquit$getStorageSource())
                        .fastquit$getLevelDirectory().path().equals(path))
                .findFirst();
    }

    /**
     * @return currently saving сервер, использующий данную сессию
     */
    public static Optional<IntegratedServer> getSavingWorld(LevelStorageSource.LevelStorageAccess session) {
        // noinspection resource
        return savingWorldSnapshot().stream()
                .filter(server -> ((MinecraftServerAccessor) server).fastquit$getStorageSource() == session)
                .findFirst();
    }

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
