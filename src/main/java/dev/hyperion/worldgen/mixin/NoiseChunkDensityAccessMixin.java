package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.FullNoiseAccess;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Exposes NoiseChunk's full-noise density field through
 * {@link FullNoiseAccess} so the material calculator can cheaply ask
 * "solid or cave air?" on deep turbo misses (see
 * WorldgenMaterialRuleCalculator.calculateTurboDeep). Read-only; the
 * density function itself is the instance vanilla evaluates through
 * the aquifer rule.
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkDensityAccessMixin implements FullNoiseAccess {

    @Shadow
    private DensityFunction fullNoiseDensity;

    @Override
    public DensityFunction hyperion$fullNoiseDensity() {
        return this.fullNoiseDensity;
    }
}
