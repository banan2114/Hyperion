package dev.hyperion.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hyperion Boost: асинхронный line-of-sight (LOS) куллинг сущностей и
 * блок-сущностей — то, что закрыто полной стеной, не рисуется.
 *
 * <p>Проверка — рейкаст по воксельной сетке шагом 0.5 блока на фоновом
 * потоке (daemon, min priority). Результат кэшируется по квантованным
 * (8 блоков) позициям камеры и цели и перепроверяется раз в
 * {@code los_refresh_ms}; пока нового решения нет — рисуем (старое или true),
 * поэтому поп-апов «сущность моргнула» не бывает.</p>
 *
 * <p>Безопасность: преградой считается только полный непрозрачный куб
 * ({@code isSolidRender}) — стекло, листва, ступени, растения НЕ считаются
 * преградами. Направление ошибки всегда «лишняя отрисовка», никогда —
 * «спрятать видимое». Игроки не куллятся никогда.</p>
 */
public final class LosCache {

    private record Result(boolean visible, long time,
                          int camQx, int camQy, int camQz,
                          int tgtQx, int tgtQy, int tgtQz) {}

    private static final Map<Long, Result> ENTITIES = new ConcurrentHashMap<>();
    private static final Map<Long, Result> BLOCK_ENTITIES = new ConcurrentHashMap<>();
    private static final Set<Long> PENDING_ENTITIES = ConcurrentHashMap.newKeySet();
    private static final Set<Long> PENDING_BLOCK_ENTITIES = ConcurrentHashMap.newKeySet();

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
        var boost = Hyperion.config.boost;
        if (entity instanceof Player) {
            return true; // игроков не куллим никогда
        }
        double distSqr = entity.position().distanceToSqr(camPos);
        double minSqr = (double) boost.los_min_distance * boost.los_min_distance;
        double maxSqr = (double) boost.los_max_distance * boost.los_max_distance;
        if (distSqr < minSqr || distSqr > maxSqr) {
            return true;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return true;
        }
        // Цель — середина корпуса: луч не задевает пол под ногами.
        Vec3 target = new Vec3(entity.getX(), entity.getY() + entity.getBbHeight() * 0.75, entity.getZ());
        return check(ENTITIES, PENDING_ENTITIES, entity.getId(), level, camPos, target, boost.los_refresh_ms);
    }

    /** Рисовать ли блок-сущность (сундуки, печи...). Вызывается на рендертреде. */
    public static boolean isBlockEntityVisible(BlockEntity blockEntity, Vec3 camPos) {
        var boost = Hyperion.config.boost;
        BlockPos pos = blockEntity.getBlockPos();
        Vec3 target = Vec3.atCenterOf(pos);
        double distSqr = target.distanceToSqr(camPos);
        double minSqr = (double) boost.los_be_min_distance * boost.los_be_min_distance;
        double maxSqr = (double) boost.los_max_distance * boost.los_max_distance;
        if (distSqr < minSqr || distSqr > maxSqr) {
            return true;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return true;
        }
        return check(BLOCK_ENTITIES, PENDING_BLOCK_ENTITIES, pos.asLong(),
                level, camPos, target, boost.los_refresh_ms);
    }

    private static boolean check(Map<Long, Result> cache, Set<Long> pending, long key,
                                ClientLevel level, Vec3 camPos, Vec3 target, int refreshMs) {
        Result result = cache.get(key);
        long now = System.currentTimeMillis();
        int cqx = quant(camPos.x), cqy = quant(camPos.y), cqz = quant(camPos.z);
        int tqx = quant(target.x), tqy = quant(target.y), tqz = quant(target.z);

        boolean fresh = result != null
                && now - result.time() < refreshMs
                && result.camQx() == cqx && result.camQy() == cqy && result.camQz() == cqz
                && result.tgtQx() == tqx && result.tgtQy() == tqy && result.tgtQz() == tqz;
        if (fresh) {
            return result.visible();
        }

        // Нет решения или оно устарело — ставим в очередь; пока показываем старое/true.
        if (pending.add(key)) {
            WORKER.submit(() -> {
                try {
                    boolean visible = hasLineOfSight(level, camPos, target);
                    // pending-дедупликация исключает параллельный расчёт того же
                    // ключа, поэтому свежий результат всегда можно перезаписать.
                    cache.put(key, new Result(visible, now, cqx, cqy, cqz, tqx, tqy, tqz));
                    if (cache.size() > MAX_ENTRIES) {
                        cache.clear();
                    }
                } catch (Exception e) {
                    Hyperion.LOGGER.debug("LOS check failed", e);
                } finally {
                    pending.remove(key);
                }
            });
        }
        return result == null || result.visible();
    }

    private static int quant(double v) {
        return Mth.floor(v / QUANT);
    }

    /**
     * Видна ли точка {@code to} из точки {@code from}: идём шагом 0.5 блока
     * и проверяем, не упёрлись ли в полный непрозрачный куб.
     */
    private static boolean hasLineOfSight(BlockGetter level, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        if (dist < 1.0) {
            return true;
        }
        Vec3 dir = to.subtract(from).scale(1.0 / dist);
        double maxT = dist - 0.5; // стартовый и конечный воксель не проверяем
        int steps = (int) ((maxT - 0.5) / STEP) + 1;
        if (steps > MAX_STEPS) {
            return true; // консервативно: дальше лимита — считаем видимым
        }
        for (double t = 0.5; t < maxT; t += STEP) {
            int x = Mth.floor(from.x + dir.x * t);
            int y = Mth.floor(from.y + dir.y * t);
            int z = Mth.floor(from.z + dir.z * t);
            BlockPos pos = new BlockPos(x, y, z);
            if (level.getBlockState(pos).isSolidRender(level, pos)) {
                return false;
            }
        }
        return true;
    }
}
