package dev.hyperion.mixin.boost;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.hyperion.Hyperion;
import dev.hyperion.boost.LosCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boost на точке рендера сущности:
 * <ul>
 *   <li>отключение теней (полный пропуск прохода теней);</li>
 *   <li>LOS-куллинг: вызывается ПОСЛЕ проверок дистанции и фрустума,
 *       то есть только для сущностей, которые реально собрались рисовать —
 *       лишних рейкастов за спиной или вне экрана нет.</li>
 * </ul>
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @Inject(method = "renderShadow", at = @At("HEAD"), cancellable = true)
    private static void hyperion$disableShadows(
            PoseStack poseStack, MultiBufferSource bufferSource, Entity entity,
            float opacity, float partialTick, LevelReader level, float radius,
            CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (boost.enabled && boost.disable_entity_shadows) {
            ci.cancel();
        }
    }

    @Inject(
            method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void hyperion$losCull(
            Entity entity, double x, double y, double z, float partialTick, float yaw,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled || !boost.los_culling) {
            return;
        }
        Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (!LosCache.isEntityVisible(entity, camPos)) {
            ci.cancel();
        }
    }
}
