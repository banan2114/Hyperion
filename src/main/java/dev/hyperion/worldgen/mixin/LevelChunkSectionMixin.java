package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import dev.hyperion.worldgen.WorldgenBlockStateWriter;
import net.caffeinemc.mods.lithium.common.block.BlockCountingSection;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMixin implements WorldgenBlockStateWriter.SectionWriter {

    @Unique
    private static final int hyperion$BIOME_SIZE = 4;

    @Shadow
    @Final
    private PalettedContainer<BlockState> states;

    @Shadow
    private short nonEmptyBlockCount;

    @Shadow
    private short tickingBlockCount;

    @Shadow
    private short tickingFluidCount;

    @Shadow
    @Final
    @Mutable
    private PalettedContainerRO<Holder<Biome>> biomes;

    /**
     * Keep the target's X→Y→Z traversal. Biome resolvers are allowed to keep
     * state, so changing the resolver call order is not a semantics-preserving
     * optimization even when the final palette hashes happen to match.
     */
    @Overwrite
    public void fillBiomesFromNoise(BiomeResolver biomeResolver, Climate.Sampler sampler, int x, int y, int z) {
        PalettedContainer<Holder<Biome>> container = this.biomes.recreate();

        if (WorldgenApproximation.isEnabled()) {
            // Approximation mode only: sample the climate once per 2x2x2 biome
            // cells (8 sampler calls instead of 64 per section; Climate RTree
            // search was ~9% of generation samples). Biome boundaries can
            // shift by up to one biome cell (4 blocks). The exact path below
            // is untouched and remains the production path whenever the
            // approximation is disabled, including all probe reference arms.
            for (int posX = 0; posX < hyperion$BIOME_SIZE; posX += 2) {
                for (int posY = 0; posY < hyperion$BIOME_SIZE; posY += 2) {
                    for (int posZ = 0; posZ < hyperion$BIOME_SIZE; posZ += 2) {
                        Holder<Biome> biome = biomeResolver.getNoiseBiome(
                                x + posX, y + posY, z + posZ, sampler);
                        for (int dx = 0; dx < 2; ++dx) {
                            for (int dy = 0; dy < 2; ++dy) {
                                for (int dz = 0; dz < 2; ++dz) {
                                    container.getAndSetUnchecked(posX + dx, posY + dy, posZ + dz, biome);
                                }
                            }
                        }
                    }
                }
            }
            this.biomes = container;
            return;
        }

        for (int posX = 0; posX < hyperion$BIOME_SIZE; ++posX) {
            for (int posY = 0; posY < hyperion$BIOME_SIZE; ++posY) {
                for (int posZ = 0; posZ < hyperion$BIOME_SIZE; ++posZ) {
                    container.getAndSetUnchecked(posX, posY, posZ,
                            biomeResolver.getNoiseBiome(x + posX, y + posY, z + posZ, sampler));
                }
            }
        }

        this.biomes = container;
    }

    /**
     * This is the vanilla write operation with direct field access. Lithium's
     * injection runs after the container write and before the first fluid read.
     */
    @Override
    public BlockState hyperion$setBlockState(int x, int y, int z, BlockState newState, boolean useLocked) {
        BlockState oldState;
        if (useLocked) {
            oldState = this.states.getAndSet(x, y, z, newState);
        } else {
            oldState = this.states.getAndSetUnchecked(x, y, z, newState);
        }
        return hyperion$finishBlockStateWrite(oldState, newState);
    }

    @Override
    public BlockState hyperion$setBlockStateUnchecked(int x, int y, int z, BlockState newState) {
        BlockState oldState = this.states.getAndSetUnchecked(x, y, z, newState);
        return hyperion$finishBlockStateWrite(oldState, newState);
    }

    @Unique
    private BlockState hyperion$finishBlockStateWrite(BlockState oldState, BlockState newState) {
        if ((Object) this instanceof BlockCountingSection tracking) {
            tracking.lithium$trackBlockStateChange(newState, oldState);
        }

        FluidState oldFluid = oldState.getFluidState();
        FluidState newFluid = newState.getFluidState();
        if (!oldState.isAir()) {
            this.nonEmptyBlockCount--;
            if (oldState.isRandomlyTicking()) {
                this.tickingBlockCount--;
            }
        }
        if (!oldFluid.isEmpty()) {
            this.tickingFluidCount--;
        }
        if (!newState.isAir()) {
            this.nonEmptyBlockCount++;
            if (newState.isRandomlyTicking()) {
                this.tickingBlockCount++;
            }
        }
        if (!newFluid.isEmpty()) {
            this.tickingFluidCount++;
        }
        return oldState;
    }
}
