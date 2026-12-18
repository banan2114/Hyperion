package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Boost: жёсткий потолок дальности отрисовки сущностей — по категориям.
 *
 * <p>Ванильная формула даёт крупным сущностям (лодки, слаймы) и viewScale на
 * больших render distance дальность в сотни блоков. Категории:</p>
 * <ul>
 *   <li>предметы (дроп) → {@code item_entity_distance} (по умолчанию 48)</li>
 *   <li>снаряды (стрелы, жемчуг) → {@code projectile_distance} (64)</li>
 *   <li>прочее → {@code entity_render_distance} (96)</li>
 * </ul>
 * <p>0 = ванильное поведение. Игроки (Player/RemotePlayer) не обрезаются
 * никогда — мультиплеер не затрагивается.</p>
 *
 * <p>Цепочка вызовов 1.21.1: LevelRenderer → EntityRenderDispatcher.shouldRender
 * → EntityRenderer.shouldRender → Entity.shouldRender(ddd) →
 * shouldRenderAtSqrDistance(distSqr) — вызывается каждый кадр для каждой
 * сущности.</p>
 */
@Mixin(Entity.class)
public abstract class EntityMixin {

    @Inject(method = "shouldRenderAtSqrDistance", at = @At("RETURN"), cancellable = true)
    private void hyperion$cullFarEntities(double distance, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            return; // ваниль уже решила не рисовать
        }
        var boost = Hyperion.config.boost;
        if (!boost.enabled) {
            return;
        }
        Entity self = (Entity) (Object) this;
        if (self instanceof Player) {
            return; // игроков не трогаем
        }

        double max = boost.entity_render_distance;
        if (self instanceof ItemEntity) {
            max = boost.item_entity_distance;
        } else if (self instanceof Projectile) {
            max = boost.projectile_distance;
        }
        if (max > 0 && distance > max * max) {
            cir.setReturnValue(false);
        }
    }
}
