package dev.hyperion.mixin.boost;

import dev.hyperion.Hyperion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boost: луч маяка дальше {@code beacon_beam_distance} не рисуется
 * (луч — вертикальный стенд-арт на десятки блоков, отдельный draw call
 * с блендингом). Сам блок маяка рисуется как обычно. 0 = ваниль.
 */
@Mixin(BeaconRenderer.class)
public class BeaconRendererMixin {

    @Inject(
            method = "render(Lnet/minecraft/world/level/block/entity/BeaconBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void hyperion$cullBeam(
            BeaconBlockEntity beacon, float partialTick,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,
            int packedLight, int packedOverlay,
            CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled || boost.beacon_beam_distance <= 0) {
            return;
        }
        Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double distSqr = Vec3.atCenterOf(beacon.getBlockPos()).distanceToSqr(camPos);
        double max = boost.beacon_beam_distance;
        if (distSqr > max * max) {
            ci.cancel();
        }
    }
}
