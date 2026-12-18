package dev.hyperion.mixin.boost;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.hyperion.Hyperion;
import dev.hyperion.boost.LosCache;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boost для блок-сущностей:
 * <ul>
 *   <li>дальность: сундуки/знаки/маяки дальше {@code block_entity_render_distance};</li>
 *   <li>LOS: закрытые стеной сундуки и пр. не рисуются (сундук в стене
 *       на складе — типичный выигрыш).</li>
 * </ul>
 * <p>Маяк и кондуит исключены из LOS: их рендер (луч/лучи) выходит за
 * пределы бокса блока.</p>
 */
@Mixin(BlockEntityRenderDispatcher.class)
public class BlockEntityRenderDispatcherMixin {

    @Inject(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void hyperion$cullFarBlockEntities(
            BlockEntity blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource,
            CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled) {
            return;
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vec3 camPos = camera.getPosition();
        BlockPos pos = blockEntity.getBlockPos();
        double dx = pos.getX() + 0.5 - camPos.x;
        double dy = pos.getY() + 0.5 - camPos.y;
        double dz = pos.getZ() + 0.5 - camPos.z;
        double distSqr = dx * dx + dy * dy + dz * dz;

        // 1) Дальность (0 = ваниль).
        if (boost.block_entity_render_distance > 0) {
            double max = boost.block_entity_render_distance;
            if (distSqr > max * max) {
                ci.cancel();
                return;
            }
        }

        // 2) LOS за стенами.
        if (boost.los_culling
                && !(blockEntity instanceof BeaconBlockEntity)
                && !(blockEntity instanceof ConduitBlockEntity)) {
            if (!LosCache.isBlockEntityVisible(blockEntity, camPos)) {
                ci.cancel();
            }
        }
    }
}
