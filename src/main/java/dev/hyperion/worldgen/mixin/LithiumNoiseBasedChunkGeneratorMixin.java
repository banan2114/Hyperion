package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Вариант {@link NoiseBasedChunkGeneratorMixin} для Lithium (порт Noisium,
 * LGPL-3.0): Lithium переработал подсчёт блоков в LevelChunkSection,
 * поэтому счётчики не ведутся вручную, а пересчитываются через
 * recalcBlockCounts() после генерации.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class LithiumNoiseBasedChunkGeneratorMixin {

    @Shadow
    private ChunkAccess doFill(Blender blender, StructureManager structureManager, RandomState randomState, ChunkAccess chunk, int minYFloorDiv, int heightFloorDiv) {
        throw new AssertionError();
    }

    @Redirect(
            method = "doFill",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"
            )
    )
    private BlockState hyperion$directPaletteWrite(LevelChunkSection section, int x, int y, int z, BlockState state, boolean useLocked) {
        return section.getStates().getAndSetUnchecked(x, y, z, state);
    }

    /**
     * @author Steveplays28 (порт: Hyperion)
     * @reason Индексный цикл по массиву секций + recalcBlockCounts()
     *         для совместимости с Lithium.
     */
    @Overwrite
    private ChunkAccess method_38332(ChunkAccess chunk, int heightFloorDiv, NoiseSettings settings, int minY,
                                     Blender blender, StructureManager structureManager, RandomState randomState, int minYFloorDiv) {
        int startingChunkSectionIndex = chunk.getSectionIndex(heightFloorDiv * settings.getCellHeight() - 1 + minY);
        int minimumChunkSectionIndex = chunk.getSectionIndex(minY);
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = startingChunkSectionIndex; i >= minimumChunkSectionIndex; --i) {
            sections[i].acquire();
        }

        ChunkAccess chunkWithNoise;
        try {
            chunkWithNoise = this.doFill(blender, structureManager, randomState, chunk, minYFloorDiv, heightFloorDiv);
        } finally {
            for (int i = startingChunkSectionIndex; i >= minimumChunkSectionIndex; --i) {
                LevelChunkSection section = sections[i];
                section.recalcBlockCounts();
                section.release();
            }
        }
        return chunkWithNoise;
    }
}
