package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turbo tier only: deep cave air stays dry.
 *
 * <p>The density value arrives as a parameter (the material rule
 * already computed it), so on deep misses whose density is
 * non-positive this answers AIR at HEAD and skips the aquifer fluid
 * search (neighbouring fluid pockets below the surface band are not
 * generated). Solid blocks are untouched: vanilla returns null here
 * and the ore rules run as usual, so deep cave shapes and ore veins
 * are preserved. The preliminary surface level is quart-cached by
 * NoiseChunk, so the per-call probe stays cheap. Inactive whenever
 * the turbo tier is off.</p>
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.Aquifer$NoiseBasedAquifer")
public abstract class AquiferTurboDeepMixin {

    private static final int TURBO_DEEP_MARGIN = 48;

    @Inject(method = "computeSubstance", at = @At("HEAD"), cancellable = true)
    private void hyperion$turboDeepDryCave(DensityFunction.FunctionContext context, double density,
                                           CallbackInfoReturnable<BlockState> cir) {
        if (density <= 0.0 && WorldgenApproximation.isTurboEnabled()
                && context instanceof NoiseChunk chunk
                && context.blockY() < chunk.preliminarySurfaceLevel(context.blockX(), context.blockZ())
                        - TURBO_DEEP_MARGIN) {
            cir.setReturnValue(Blocks.AIR.defaultBlockState());
        }
    }
}
