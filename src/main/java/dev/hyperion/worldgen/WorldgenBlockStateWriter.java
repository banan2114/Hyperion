package dev.hyperion.worldgen;

import dev.hyperion.worldgen.mixin.LevelChunkSectionCountsAccessor;
import net.caffeinemc.mods.lithium.common.block.BlockCountingSection;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;

/**
 * Writes a generated block without going through LevelChunkSection's public
 * method, while preserving the state, counter, and Lithium tracking updates.
 */
public final class WorldgenBlockStateWriter {
    private WorldgenBlockStateWriter() {
    }

    public static BlockState setBlockState(LevelChunkSection section, int x, int y, int z, BlockState newState,
                                           boolean useLocked) {
        BlockState oldState;
        if (useLocked) {
            oldState = section.getStates().getAndSet(x, y, z, newState);
        } else {
            oldState = section.getStates().getAndSetUnchecked(x, y, z, newState);
        }

        // Lithium injects this call immediately after the container write and
        // before the first fluid-state read in LevelChunkSection.setBlockState.
        if (section instanceof BlockCountingSection tracking) {
            tracking.lithium$trackBlockStateChange(newState, oldState);
        }

        FluidState oldFluid = oldState.getFluidState();
        FluidState newFluid = newState.getFluidState();
        LevelChunkSectionCountsAccessor counts = (LevelChunkSectionCountsAccessor) section;

        // Keep the vanilla operation order, including its raw random-ticking
        // checks and short counter updates, rather than a combined delta model.
        if (!oldState.isAir()) {
            counts.hyperion$setNonEmptyBlockCount((short) (counts.hyperion$getNonEmptyBlockCount() - 1));
            if (oldState.isRandomlyTicking()) {
                counts.hyperion$setTickingBlockCount((short) (counts.hyperion$getTickingBlockCount() - 1));
            }
        }
        if (!oldFluid.isEmpty()) {
            counts.hyperion$setTickingFluidCount((short) (counts.hyperion$getTickingFluidCount() - 1));
        }
        if (!newState.isAir()) {
            counts.hyperion$setNonEmptyBlockCount((short) (counts.hyperion$getNonEmptyBlockCount() + 1));
            if (newState.isRandomlyTicking()) {
                counts.hyperion$setTickingBlockCount((short) (counts.hyperion$getTickingBlockCount() + 1));
            }
        }
        if (!newFluid.isEmpty()) {
            counts.hyperion$setTickingFluidCount((short) (counts.hyperion$getTickingFluidCount() + 1));
        }
        return oldState;
    }
}
