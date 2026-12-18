package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boost: никнеймы (над мобами/игроками) дальше {@code nametag_distance}
 * не рисуются. Текст — один из самых дорогих элементов кадра (батчинг,
 * бэкграунд-квад, рендер через font). 0 = ваниль.
 *
 * <p>Цепочка: EntityRenderer.render → shouldShowName → renderNameTag
 * (protected, есть на базовом EntityRenderer — сюда приходят все сущности,
 * чей рендерер не переопределил метод).</p>
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {

    @Inject(
            method = "renderNameTag(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void hyperion$cullNametag(
            Entity entity, Component displayName,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,
            int packedLight, float partialTick,
            CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled || boost.nametag_distance <= 0) {
            return;
        }
        Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double distSqr = entity.position().distanceToSqr(camPos);
        double max = boost.nametag_distance;
        if (distSqr > max * max) {
            ci.cancel();
        }
    }
}
