package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Approximation mode only: sample biomes on a 4x4x4 quart lattice
 * (8x8x8 in the experimental ultra tier).
 *
 * <p>Vanilla evaluates the six climate density functions and runs the
 * R-tree biome search at every quart (4x4x4 blocks). Rounding quart
 * coordinates down to multiples of four in approximation mode means
 * 64 neighbouring quarts share one climate sample (served by the
 * exact sampler cache) and one biome search (served by the exact
 * findValue cache), covering biome fills, structure biome checks and
 * any other getNoiseBiome callers uniformly. Biome borders can shift
 * by up to three quarts (12 blocks) within the already-approximate
 * generation mode; the ultra tier rounds to multiples of eight
 * (up to 28 blocks of border shift) for fewer unique climate samples.
 * Inactive whenever the approximation is disabled.</p>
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
            int mask = WorldgenApproximation.isUltraEnabled() ? ~7 : ~3;
            return sampler.sample(quartX & mask, quartY & mask, quartZ & mask);
        }
        return sampler.sample(quartX, quartY, quartZ);
    }
}
