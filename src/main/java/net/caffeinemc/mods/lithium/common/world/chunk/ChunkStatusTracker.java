package net.caffeinemc.mods.lithium.common.world.chunk;

import net.caffeinemc.mods.lithium.common.tracking.block.ChunkSectionChangeCallback;
import net.caffeinemc.mods.lithium.mixin.util.accessors.LevelAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.function.BiConsumer;

public class ChunkStatusTracker {

    //Add other callback types in the future when needed
    private static final ArrayList<BiConsumer<ServerLevel, ChunkPos>> UNLOAD_CALLBACKS;
    private static final ArrayList<BiConsumer<ServerLevel, LevelChunk>> LOAD_CALLBACKS;

    static {
        UNLOAD_CALLBACKS = new ArrayList<>();
        LOAD_CALLBACKS = new ArrayList<>();
        ChunkSectionChangeCallback.init();
    }

    public static void registerLoadCallback(BiConsumer<ServerLevel, LevelChunk> callback) {
        synchronized (LOAD_CALLBACKS) {
            LOAD_CALLBACKS.add(callback);
        }
    }

    public static void registerUnloadCallback(BiConsumer<ServerLevel, ChunkPos> callback) {
        synchronized (UNLOAD_CALLBACKS) {
            UNLOAD_CALLBACKS.add(callback);
        }
    }

    public static void onChunkAccessible(ServerLevel serverLevel, LevelChunk levelChunk) {
        if (((LevelAccessor) serverLevel).getThread() != Thread.currentThread()) {
            throw new IllegalStateException("ChunkStatusTracker.onChunkAccessible called on wrong thread!");
        }

        for (int i = 0; i < LOAD_CALLBACKS.size(); i++) {
            LOAD_CALLBACKS.get(i).accept(serverLevel, levelChunk);
        }
    }

    public static void onChunkInaccessible(ServerLevel serverLevel, ChunkPos pos) {
        if (((LevelAccessor) serverLevel).getThread() != Thread.currentThread()) {
            throw new IllegalStateException("ChunkStatusTracker.onChunkInaccessible called on wrong thread!");
        }

        for (int i = 0; i < UNLOAD_CALLBACKS.size(); i++) {
            UNLOAD_CALLBACKS.get(i).accept(serverLevel, pos);
        }
    }
}
