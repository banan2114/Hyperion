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

    /** Implemented by the LevelChunkSection mixin with direct field access. */
    public interface SectionWriter {
        BlockState hyperion$setBlockState(int x, int y, int z, BlockState newState, boolean useLocked);
    }
}
