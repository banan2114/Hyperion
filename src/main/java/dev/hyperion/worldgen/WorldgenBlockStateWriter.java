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

    public static BlockState setBlockState(LevelChunkSection section, int x, int y, int z, BlockState newState) {
        BlockState oldState = section.getStates().getAndSetUnchecked(x, y, z, newState);

        // Lithium injects this call into setBlockState immediately after the
        // container write. Keep that ordering for its listeners and flag counts.
        if (section instanceof BlockCountingSection tracking) {
            tracking.lithium$trackBlockStateChange(newState, oldState);
        }

        FluidState oldFluid = oldState.getFluidState();
        FluidState newFluid = newState.getFluidState();
        boolean oldNonEmpty = !oldState.isAir();
        boolean newNonEmpty = !newState.isAir();
        boolean oldTicking = oldNonEmpty && oldState.isRandomlyTicking();
        boolean newTicking = newNonEmpty && newState.isRandomlyTicking();
        boolean oldFluidPresent = !oldFluid.isEmpty();
        boolean newFluidPresent = !newFluid.isEmpty();

        // LevelChunkSection.setBlockState uses fluid presence for this delta;
        // do not substitute FluidState.isRandomlyTicking() here.
        LevelChunkSectionCountsAccessor counts = (LevelChunkSectionCountsAccessor) section;
        int nonEmpty = counts.hyperion$getNonEmptyBlockCount();
        int ticking = counts.hyperion$getTickingBlockCount();
        int fluid = counts.hyperion$getTickingFluidCount();
        int newNonEmptyCount = BlockCounterUtils.update(nonEmpty, oldNonEmpty, newNonEmpty);
        int newTickingCount = BlockCounterUtils.update(ticking, oldTicking, newTicking);
        int newFluidCount = BlockCounterUtils.update(fluid, oldFluidPresent, newFluidPresent);

        if (newNonEmptyCount != nonEmpty) {
            counts.hyperion$setNonEmptyBlockCount((short) newNonEmptyCount);
        }
        if (newTickingCount != ticking) {
            counts.hyperion$setTickingBlockCount((short) newTickingCount);
        }
        if (newFluidCount != fluid) {
            counts.hyperion$setTickingFluidCount((short) newFluidCount);
        }
        return oldState;
    }
}
