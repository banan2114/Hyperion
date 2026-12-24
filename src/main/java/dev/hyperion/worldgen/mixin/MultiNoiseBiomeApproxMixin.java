package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Approximation mode only: sample biomes on a 2x2x2 quart lattice.
 *
 * <p>Vanilla evaluates the six climate density functions and runs the
 * R-tree biome search at every quart (4x4x4 blocks). Rounding quart
 * coordinates down to even values in approximation mode means eight
 * neighbouring quarts share one climate sample (served by the exact
 * sampler cache) and one biome search (served by the exact findValue
 * cache), covering biome fills, structure biome checks and any other
 * getNoiseBiome callers uniformly. Biome borders can shift by up to a
 * quart within the already-approximate generation mode. Inactive
 * whenever the approximation is disabled.</p>
 */
@Mixin(MultiNoiseBiomeSource.class)
public abstract class MultiNoiseBiomeApproxMixin {

    @Redirect(
            method = "getNoiseBiome",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/biome/Climate$Sampler;sample(III)Lnet/minecraft/world/level/biome/Climate$TargetPoint;"
            )
    )
    private Climate.TargetPoint hyperion$roundedSample(Climate.Sampler sampler, int quartX, int quartY, int quartZ) {
        if (WorldgenApproximation.isEnabled()) {
            return sampler.sample(quartX & ~1, quartY & ~1, quartZ & ~1);
        }
        return sampler.sample(quartX, quartY, quartZ);
    }
}
