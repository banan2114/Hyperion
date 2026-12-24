package dev.hyperion.worldgen.mixin;

import net.minecraft.core.Holder;
import dev.hyperion.worldgen.InterpolatedStateAccess;
import dev.hyperion.worldgen.WorldgenApproximation;
import dev.hyperion.worldgen.WorldgenBlockStateWriter;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turbo-max tier only: replica of vanilla doFill that skips whole
 * noise cells lying far above the terrain instead of evaluating them
 * block by block.
 *
 * <p>The loop body is vanilla's (same NoiseChunk construction through
 * the shadowed createNoiseChunk, same interpolator updates, same
 * direct palette write, heightmap updates and fluid-update scheduling,
 * same slice swaps), with one difference: before selectCellYZ, a cell
 * whose bottom is more than {@code SKY_MARGIN} above every quart
 * column's preliminary surface level is skipped entirely - those
 * blocks are air in vanilla too (the margin covers the preliminary
 * scan step, the jaggedness gap and beardifier lift near structures).
 * Skipped cells set no blocks, so heightmaps and fluid scheduling are
 * unaffected; interpolator corner state is fully overwritten by the
 * next non-skipped cell's selectCellYZ. Underground generation is
 * byte-for-byte the turbo path. Inactive whenever turbo-max is off.</p>
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class TurboMaxDoFillMixin {

    // Blocks above (max preliminary surface over the cell + margin) are
    // air. Preliminary levels are per quart column, scanned in
    // cell-height steps over the no-jaggedness density, so the margin
    // absorbs scan step + jaggedness + beardifier differences.
    private static final int SKY_MARGIN = 48;

    @Shadow
    @Final
    private Holder<NoiseGeneratorSettings> settings;

    @Shadow
    private NoiseChunk createNoiseChunk(ChunkAccess chunk, StructureManager structureManager,
                                        Blender blender, RandomState randomState) {
        throw new AssertionError();
    }

    @Shadow
    private BlockState debugPreliminarySurfaceLevel(NoiseChunk chunk, int x, int y, int z, BlockState state) {
        throw new AssertionError();
    }

    @Inject(method = "doFill", at = @At("HEAD"), cancellable = true)
    private void hyperion$turboMaxDoFill(Blender blender, StructureManager structureManager,
                                         RandomState randomState, ChunkAccess chunk,
                                         int minYFloorDiv, int heightFloorDiv,
                                         CallbackInfoReturnable<ChunkAccess> cir) {
        if (!WorldgenApproximation.isTurboMaxEnabled()) {
            return;
        }
        cir.setReturnValue(this.hyperion$doFillSkippingSky(
                blender, structureManager, randomState, chunk, minYFloorDiv, heightFloorDiv));
    }

    private boolean hyperion$cellAboveTerrain(NoiseChunk noisechunk, int cellStartX, int cellStartZ,
                                              int cellWidth, int cellBottomY) {
        int maxSurface = Integer.MIN_VALUE;
        for (int x = cellStartX; x < cellStartX + cellWidth; x += 4) {
            for (int z = cellStartZ; z < cellStartZ + cellWidth; z += 4) {
                int surface = noisechunk.preliminarySurfaceLevel(x, z);
                if (surface > maxSurface) {
                    maxSurface = surface;
                }
            }
        }
        return cellBottomY > maxSurface + SKY_MARGIN;
    }

    private ChunkAccess hyperion$doFillSkippingSky(Blender blender, StructureManager structureManager,
                                                    RandomState randomState, ChunkAccess chunk,
                                                    int minYFloorDiv, int heightFloorDiv) {
        NoiseChunk noisechunk = chunk.getOrCreateNoiseChunk(
                c -> this.createNoiseChunk(c, structureManager, blender, randomState));
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        ChunkPos chunkPos = chunk.getPos();
        int minBlockX = chunkPos.getMinBlockX();
        int minBlockZ = chunkPos.getMinBlockZ();
        Aquifer aquifer = noisechunk.aquifer();
        noisechunk.initializeForFirstCellX();
        net.minecraft.core.BlockPos.MutableBlockPos mutable = new net.minecraft.core.BlockPos.MutableBlockPos();
        NoiseSettings settings = this.settings.value().noiseSettings()
                .clampToHeightAccessor(chunk.getHeightAccessorForGeneration());
        int cellWidth = settings.getCellWidth();
        int cellHeight = settings.getCellHeight();
        int cellsX = 16 / cellWidth;
        int cellsZ = 16 / cellWidth;

        for (int cellX = 0; cellX < cellsX; cellX++) {
            noisechunk.advanceCellX(cellX);

            for (int cellZ = 0; cellZ < cellsZ; cellZ++) {
                int sectionIndex = chunk.getSectionsCount() - 1;
                LevelChunkSection section = chunk.getSection(sectionIndex);

                for (int cellY = heightFloorDiv - 1; cellY >= 0; cellY--) {
                    int cellBottomY = (minYFloorDiv + cellY) * cellHeight;
                    if (this.hyperion$cellAboveTerrain(noisechunk,
                            minBlockX + cellX * cellWidth, minBlockZ + cellZ * cellWidth,
                            cellWidth, cellBottomY)) {
                        continue;
                    }
                    noisechunk.selectCellYZ(cellY, cellZ);

                    for (int yInCell = cellHeight - 1; yInCell >= 0; yInCell--) {
                        int blockY = (minYFloorDiv + cellY) * cellHeight + yInCell;
                        int yInSection = blockY & 15;
                        int sectionIdx = chunk.getSectionIndex(blockY);

                        if (sectionIndex != sectionIdx) {
                            sectionIndex = sectionIdx;
                            section = chunk.getSection(sectionIdx);
                        }

                        double factorY = (double) yInCell / (double) cellHeight;
                        noisechunk.updateForY(blockY, factorY);

                        for (int xInCell = 0; xInCell < cellWidth; xInCell++) {
                            int blockX = minBlockX + cellX * cellWidth + xInCell;
                            int xInSection = blockX & 15;
                            double factorX = (double) xInCell / (double) cellWidth;
                            noisechunk.updateForX(blockX, factorX);

                            for (int zInCell = 0; zInCell < cellWidth; zInCell++) {
                                int blockZ = minBlockZ + cellZ * cellWidth + zInCell;
                                int zInSection = blockZ & 15;
                                double factorZ = (double) zInCell / (double) cellWidth;
                                noisechunk.updateForZ(blockZ, factorZ);
                                BlockState state = ((InterpolatedStateAccess) noisechunk).hyperion$interpolatedState();

                                if (state == null) {
                                    state = this.settings.value().defaultBlock();
                                }

                                state = this.debugPreliminarySurfaceLevel(noisechunk, blockX, blockY, blockZ, state);

                                if (!state.is(Blocks.AIR) && !SharedConstants.debugVoidTerrain(chunkPos)) {
                                    WorldgenBlockStateWriter.setBlockStateUnchecked(
                                            section, xInSection, yInSection, zInSection, state);
                                    oceanFloor.update(xInSection, blockY, zInSection, state);
                                    worldSurface.update(xInSection, blockY, zInSection, state);

                                    if (aquifer.shouldScheduleFluidUpdate() && !state.getFluidState().isEmpty()) {
                                        mutable.set(blockX, blockY, blockZ);
                                        chunk.markPosForPostprocessing(mutable);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            noisechunk.swapSlices();
        }

        noisechunk.stopInterpolation();
        return chunk;
    }
}
