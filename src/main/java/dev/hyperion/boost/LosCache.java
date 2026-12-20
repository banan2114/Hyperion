package dev.hyperion.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class LosCache {

    private record Result(boolean visible, long time, long generation,
                          ResourceKey<Level> dimension,
                          int camQx, int camQy, int camQz,
                          int tgtQx, int tgtQy, int tgtQz,
                          long[] chunkKeys) {}

    private record PendingKey(long generation, long key) {}

    /**
     * An immutable ray snapshot. In particular, this contains no level, chunk,
     * or block-entity reference which could belong to a later world generation.
     */
    private record LosSnapshot(ResourceKey<Level> dimension, boolean[] opaque,
                               long[] chunkKeys, boolean immediateVisible) {}

    private static final Map<Long, Result> ENTITIES = new ConcurrentHashMap<>();
    private static final Map<Long, Result> BLOCK_ENTITIES = new ConcurrentHashMap<>();
    private static final Set<PendingKey> PENDING_ENTITIES = ConcurrentHashMap.newKeySet();
    private static final Set<PendingKey> PENDING_BLOCK_ENTITIES = ConcurrentHashMap.newKeySet();

    private static final AtomicLong WORLD_GENERATION = new AtomicLong();
    // These two fields are render-thread state. The worker only reads the
    // atomic generation, never the level or its chunk source.
    private static ClientLevel observedLevel;
    private static ResourceKey<Level> observedDimension;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "hyperion-los");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    /** Размер ячейки кэша, блоков. */
    private static final int QUANT = 8;
    /** Потолок записей на карту — защита от роста при смене мира. */
    private static final int MAX_ENTRIES = 4096;
    /** Шаг рейкаста, блоки (0.5 = не пропускаем воксель). */
    private static final double STEP = 0.5;
    /** Жёсткий потолок числа шагов (при los_max_distance=128 их ~255). */
    private static final int MAX_STEPS = 512;

    private LosCache() {
    }

    /** Рисовать ли сущность. true, пока нет решения. Вызывается на рендертреде. */
    public static boolean isEntityVisible(Entity entity, Vec3 camPos) {
        ClientLevel level = Minecraft.getInstance().level;
        long generation = updateWorld(level);
        if (entity instanceof Player || level == null) {
            return true; // игроков не куллим никогда
        }
        var boost = Hyperion.config.boost;
        double distSqr = entity.position().distanceToSqr(camPos);
        double minSqr = (double) boost.los_min_distance * boost.los_min_distance;
        double maxSqr = (double) boost.los_max_distance * boost.los_max_distance;
        if (distSqr < minSqr || distSqr > maxSqr) {
            return true;
        }
        // Цель — середина корпуса: луч не задевает пол под ногами.
        Vec3 target = new Vec3(entity.getX(), entity.getY() + entity.getBbHeight() * 0.75, entity.getZ());
        return check(ENTITIES, PENDING_ENTITIES, entity.getId(), level, generation,
                camPos, target, boost.los_refresh_ms);
    }

    /** Рисовать ли блок-сущность (сундуки, печи...). Вызывается на рендертреде. */
    public static boolean isBlockEntityVisible(BlockEntity blockEntity, Vec3 camPos) {
        ClientLevel level = Minecraft.getInstance().level;
        long generation = updateWorld(level);
        if (level == null) {
            return true;
        }
        var boost = Hyperion.config.boost;
        BlockPos pos = blockEntity.getBlockPos();
        Vec3 target = Vec3.atCenterOf(pos);
        double distSqr = target.distanceToSqr(camPos);
        double minSqr = (double) boost.los_be_min_distance * boost.los_be_min_distance;
        double maxSqr = (double) boost.los_max_distance * boost.los_max_distance;
        if (distSqr < minSqr || distSqr > maxSqr) {
            return true;
        }
        return check(BLOCK_ENTITIES, PENDING_BLOCK_ENTITIES, pos.asLong(), level, generation,
                camPos, target, boost.los_refresh_ms);
    }

    /**
     * Advances the generation on the render thread whenever the level identity
     * or dimension changes. Old pending entries have their own generation key,
     * so a late worker cannot remove a newer request for the same entity.
     */
    private static long updateWorld(ClientLevel level) {
        ResourceKey<Level> dimension = level == null ? null : level.dimension();
        if (observedLevel == level && Objects.equals(observedDimension, dimension)) {
            return WORLD_GENERATION.get();
        }
        observedLevel = level;
        observedDimension = dimension;
        long generation = WORLD_GENERATION.incrementAndGet();
        ENTITIES.clear();
        BLOCK_ENTITIES.clear();
        return generation;
    }

    private static boolean check(Map<Long, Result> cache, Set<PendingKey> pending, long key,
                                ClientLevel level, long generation, Vec3 camPos, Vec3 target, int refreshMs) {
        Result result = cache.get(key);
        if (result != null && (result.generation() != generation
                || !Objects.equals(result.dimension(), level.dimension()))) {
            cache.remove(key);
            result = null;
        }
        long now = System.currentTimeMillis();
        int cqx = quant(camPos.x), cqy = quant(camPos.y), cqz = quant(camPos.z);
        int tqx = quant(target.x), tqy = quant(target.y), tqz = quant(target.z);

        boolean fresh = result != null
                && now - result.time() < refreshMs
                && result.camQx() == cqx && result.camQy() == cqy && result.camQz() == cqz
                && result.tgtQx() == tqx && result.tgtQy() == tqy && result.tgtQz() == tqz;
        if (fresh) {
            // A cached ray is valid only while every chunk it crossed is still
            // loaded. This check, like publication, runs on the render thread.
            if (chunksLoaded(level, result.chunkKeys())) {
                return result.visible();
            }
            cache.remove(key);
            result = null;
        }

        PendingKey pendingKey = new PendingKey(generation, key);
        if (pending.add(pendingKey)) {
            boolean handedOff = false;
            try {
                LosSnapshot snapshot = createSnapshot(level, camPos, target);
                if (snapshot == null) {
                    // Do not turn unloaded chunks into air and cache a false LOS
                    // result. Conservatively keep the entity visible for now.
                    return true;
                }
                WORKER.submit(() -> {
                    boolean submitted = false;
                    try {
                        boolean visible = hasLineOfSight(snapshot);
                        if (WORLD_GENERATION.get() != generation) {
                            return;
                        }
                        Result published = new Result(visible, now, generation, snapshot.dimension(),
                                cqx, cqy, cqz, tqx, tqy, tqz, snapshot.chunkKeys());
                        // Publication is marshalled back to the render thread. It
                        // re-checks world/dimension and chunk unload before touching
                        // the cache; the worker itself has no ClientLevel reference.
                        Minecraft.getInstance().submit(() -> publish(cache, pending, pendingKey, published));
                        submitted = true;
                    } catch (Throwable e) {
                        Hyperion.LOGGER.debug("LOS check failed", e);
                    } finally {
                        if (!submitted) {
                            pending.remove(pendingKey);
                        }
                    }
                });
                handedOff = true;
            } catch (Throwable e) {
                // LOS is an optimization, not a reason to break rendering. The
                // finally block also releases a key when snapshot creation or
                // executor submission fails before the worker takes ownership.
                Hyperion.LOGGER.debug("LOS snapshot failed", e);
                return true;
            } finally {
                if (!handedOff) {
                    pending.remove(pendingKey);
                }
            }
        }
        return result == null || result.visible();
    }

    private static void publish(Map<Long, Result> cache, Set<PendingKey> pending,
                                PendingKey pendingKey, Result result) {
        try {
            ClientLevel level = Minecraft.getInstance().level;
            long generation = updateWorld(level);
            if (level == null || generation != result.generation()
                    || !Objects.equals(level.dimension(), result.dimension())
                    || !chunksLoaded(level, result.chunkKeys())) {
                return;
            }
            cache.put(pendingKey.key(), result);
            if (cache.size() > MAX_ENTRIES) {
                cache.clear();
            }
        } catch (Throwable e) {
            // publish() runs on the render thread; a failed optional LOS
            // update must not escape into Minecraft's frame loop.
            Hyperion.LOGGER.debug("LOS publish failed", e);
        } finally {
            pending.remove(pendingKey);
        }
    }

    /** Creates the ray snapshot on the render thread, before submitting work. */
    private static LosSnapshot createSnapshot(ClientLevel level, Vec3 from, Vec3 to) {
        ResourceKey<Level> dimension = level.dimension();
        double dist = from.distanceTo(to);
        if (dist < 1.0) {
            return new LosSnapshot(dimension, new boolean[0], new long[0], true);
        }
        Vec3 dir = to.subtract(from).scale(1.0 / dist);
        double maxT = dist - 0.5; // стартовый и конечный воксель не проверяем
        int steps = (int) ((maxT - 0.5) / STEP) + 1;
        if (steps > MAX_STEPS) {
            return new LosSnapshot(dimension, new boolean[0], new long[0], true);
        }

        BlockPos[] positions = new BlockPos[MAX_STEPS];
        HashSet<Long> chunkKeys = new HashSet<>();
        int count = 0;
        for (double t = 0.5; t < maxT && count < MAX_STEPS; t += STEP) {
            int x = Mth.floor(from.x + dir.x * t);
            int y = Mth.floor(from.y + dir.y * t);
            int z = Mth.floor(from.z + dir.z * t);
            BlockPos pos = new BlockPos(x, y, z);
            positions[count++] = pos;
            chunkKeys.add(ChunkPos.asLong(pos));
        }
        long[] chunks = new long[chunkKeys.size()];
        int chunkIndex = 0;
        for (long chunkKey : chunkKeys) {
            chunks[chunkIndex++] = chunkKey;
        }
        if (!chunksLoaded(level, chunks)) {
            return null;
        }

        // Evaluate context-sensitive block implementations while the level is
        // still confined to the render thread. The worker only sees the resulting
        // immutable booleans, never a captured ClientLevel or mutable BlockGetter.
        boolean[] opaque = new boolean[count];
        for (int i = 0; i < count; i++) {
            BlockPos pos = positions[i];
            opaque[i] = level.getBlockState(pos).isSolidRender(level, pos);
        }
        return new LosSnapshot(dimension, opaque, chunks, false);
    }

    private static boolean chunksLoaded(ClientLevel level, long[] chunkKeys) {
        for (long chunkKey : chunkKeys) {
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey)) == null) {
                return false;
            }
        }
        return true;
    }

    private static int quant(double v) {
        return Mth.floor(v / QUANT);
    }

    private static boolean hasLineOfSight(LosSnapshot snapshot) {
        if (snapshot.immediateVisible()) {
            return true;
        }
        for (boolean opaque : snapshot.opaque()) {
            if (opaque) {
                return false;
            }
        }
        return true;
    }
}
