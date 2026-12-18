package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.LevelChunkSectionCountsAccessor;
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
 * Порт Noisium (LGPL-3.0, Copyright (c) Steveplays28): ускорение
 * генерации чанков.
 *
 * <ul>
 *   <li>прямая запись блок-состояний в палитру при doFill (populateNoise)
 *       минуя детектор потоков — главный вклад в скорость генерации;</li>
 *   <li>method_38332 (захват секций вокруг doFill): вместо HashSet с
 *       итератором — индексный цикл по массиву секций + try/finally.</li>
 * </ul>
 *
 * <p>Отключается при установленном Noisium (HyperionMixinPlugin).
 * С Lithium используется {@link LithiumNoiseBasedChunkGeneratorMixin}.</p>
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {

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
        // Запись напрямую в палитру (без детектора потоков) + те же
        // счётчики, что обновляла бы ванильная setBlockState (см. Noisium)
        BlockState old = section.getStates().getAndSetUnchecked(x, y, z, state);

        LevelChunkSectionCountsAccessor counts = (LevelChunkSectionCountsAccessor) section;
        if (!old.isAir()) {
            counts.hyperion$setNonEmptyBlockCount((short) (counts.hyperion$getNonEmptyBlockCount() - 1));
            if (old.isRandomlyTicking()) {
                counts.hyperion$setTickingBlockCount((short) (counts.hyperion$getTickingBlockCount() - 1));
            }
        }
        if (!old.getFluidState().isEmpty()) {
            counts.hyperion$setTickingFluidCount((short) (counts.hyperion$getTickingFluidCount() - 1));
        }
        if (!state.isAir()) {
            counts.hyperion$setNonEmptyBlockCount((short) (counts.hyperion$getNonEmptyBlockCount() + 1));
            if (state.isRandomlyTicking()) {
                counts.hyperion$setTickingBlockCount((short) (counts.hyperion$getTickingBlockCount() + 1));
            }
        }
        if (!state.getFluidState().isEmpty()) {
            counts.hyperion$setTickingFluidCount((short) (counts.hyperion$getTickingFluidCount() + 1));
        }

        return old;
    }

    /**
     * @author Steveplays28 (порт: Hyperion)
     * @reason Индексный цикл по массиву секций вместо HashSet/итераторов
     *         и гарантированный release через try/finally.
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
                sections[i].release();
            }
        }
        return chunkWithNoise;
    }
}
