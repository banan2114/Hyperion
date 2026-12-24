package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Memoizes JigsawBlock.rotate/mirror. Vanilla recomputes property
 * lookup, Direction rotation and interned setValue for every jigsaw
 * block of every placed template piece; both are pure functions of
 * the (interned) BlockState instance and the rotation/mirror enum,
 * and a hit returns the identical interned state vanilla computed.
 */
@Mixin(JigsawBlock.class)
public abstract class JigsawBlockRotateMemoMixin {

    @Inject(method = "rotate(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/Rotation;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"), cancellable = true)
    private void hyperion$memoizedRotate(BlockState state, Rotation rotation,
                                         CallbackInfoReturnable<BlockState> cir) {
        Object cached = WorldgenExactCaches.getRotatedState(state, false, rotation.ordinal());
        if (cached != null) {
            cir.setReturnValue((BlockState) cached);
        }
    }

    @Inject(method = "rotate(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/Rotation;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"))
    private void hyperion$storeRotated(BlockState state, Rotation rotation,
                                       CallbackInfoReturnable<BlockState> cir) {
        WorldgenExactCaches.putRotatedState(state, false, rotation.ordinal(), cir.getReturnValue());
    }

    @Inject(method = "mirror(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/Mirror;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"), cancellable = true)
    private void hyperion$memoizedMirror(BlockState state, Mirror mirror,
                                         CallbackInfoReturnable<BlockState> cir) {
        Object cached = WorldgenExactCaches.getRotatedState(state, true, mirror.ordinal());
        if (cached != null) {
            cir.setReturnValue((BlockState) cached);
        }
    }

    @Inject(method = "mirror(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/Mirror;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"))
    private void hyperion$storeMirrored(BlockState state, Mirror mirror,
                                        CallbackInfoReturnable<BlockState> cir) {
        WorldgenExactCaches.putRotatedState(state, true, mirror.ordinal(), cir.getReturnValue());
    }
}
