package dev.hyperion.worldgen;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Entry point for the generation-only section write. */
public final class WorldgenBlockStateWriter {
    private WorldgenBlockStateWriter() {
    }

    public static BlockState setBlockState(LevelChunkSection section, int x, int y, int z, BlockState newState,
                                           boolean useLocked) {
        return ((SectionWriter) section).hyperion$setBlockState(x, y, z, newState, useLocked);
    }

    /** Generation-only entry point for the target's unchecked doFill write. */
    public static BlockState setBlockStateUnchecked(LevelChunkSection section, int x, int y, int z,
                                                     BlockState newState) {
        return ((SectionWriter) section).hyperion$setBlockStateUnchecked(x, y, z, newState);
    }

    /** Implemented by the LevelChunkSection mixin with direct field access. */
    public interface SectionWriter {
        BlockState hyperion$setBlockState(int x, int y, int z, BlockState newState, boolean useLocked);

        BlockState hyperion$setBlockStateUnchecked(int x, int y, int z, BlockState newState);
    }
}
