package dev.hyperion.worldgen;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Duck interface exposing NoiseChunk's interpolated block-state query
 * (see NoiseChunkStateAccessMixin). The turbo-max doFill replica sits
 * in a generator mixin in another package, where the protected
 * vanilla method is inaccessible; the material calculation itself is
 * unchanged (the owning mixin delegates to it verbatim).
 */
public interface InterpolatedStateAccess {
    BlockState hyperion$interpolatedState();
}
