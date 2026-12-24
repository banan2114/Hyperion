package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.InterpolatedStateAccess;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Delegates to NoiseChunk's protected interpolated-state query for the
 * turbo-max doFill replica (TurboMaxDoFillMixin), which lives in a
 * different package and cannot call it directly.
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkStateAccessMixin implements InterpolatedStateAccess {

    @Shadow
    protected abstract BlockState getInterpolatedState();

    @Override
    public BlockState hyperion$interpolatedState() {
        return this.getInterpolatedState();
    }
}
