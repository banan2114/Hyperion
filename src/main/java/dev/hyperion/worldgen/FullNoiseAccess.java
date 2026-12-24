package dev.hyperion.worldgen;

import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Duck interface exposing NoiseChunk's cached full-noise density
 * (final terrain density plus beardifier, wrapped for interpolation;
 * see NoiseChunkDensityAccessMixin). Turbo's deep material shortcut
 * reads only its sign: positive means solid (ore rules still run),
 * non-positive means cave air (returned dry, without the aquifer
 * fluid search vanilla would run).
 */
public interface FullNoiseAccess {
    DensityFunction hyperion$fullNoiseDensity();
}
