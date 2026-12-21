package dev.hyperion.worldgen.mixin;

import com.google.common.collect.Sets;
import dev.hyperion.worldgen.WorldgenBlockStateWriter;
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

import java.util.Set;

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
        // The recovered 1.21.1 doFill bytecode passes false at its only matching call.
        return WorldgenBlockStateWriter.setBlockStateUnchecked(section, x, y, z, state);
    }

    // Intermediary name for Mojang's lambda$fillFromNoise$11 in 1.21.1.
    // Fabric's runtime namespace requires this name when no refMap is loaded.
    @Overwrite
    private ChunkAccess method_38332(ChunkAccess chunk, int heightFloorDiv, NoiseSettings settings, int minY,
                                     Blender blender, StructureManager structureManager, RandomState randomState, int minYFloorDiv) {
        int startingChunkSectionIndex = chunk.getSectionIndex(heightFloorDiv * settings.getCellHeight() - 1 + minY);
        int minimumChunkSectionIndex = chunk.getSectionIndex(minY);
        Set<LevelChunkSection> sections = Sets.newHashSet();
        for (int i = startingChunkSectionIndex; i >= minimumChunkSectionIndex; --i) {
            LevelChunkSection section = chunk.getSection(i);
            section.acquire();
            sections.add(section);
        }

        ChunkAccess chunkWithNoise;
        try {
            chunkWithNoise = this.doFill(blender, structureManager, randomState, chunk, minYFloorDiv, heightFloorDiv);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        return chunkWithNoise;
    }
}
