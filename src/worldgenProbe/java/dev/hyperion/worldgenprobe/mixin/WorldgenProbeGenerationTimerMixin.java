package dev.hyperion.worldgenprobe.mixin;

import dev.hyperion.worldgenprobe.GenerationTimer;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Measures only generation cores; chunk lookup and executor scheduling stay outside. */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class WorldgenProbeGenerationTimerMixin {
    @Inject(method = "doCreateBiomes", at = @At("HEAD"))
    private void hyperion$startBiomeGeneration(Blender blender, RandomState randomState,
                                                StructureManager structureManager, ChunkAccess chunk,
                                                CallbackInfo ci) {
        GenerationTimer.start(chunk, GenerationTimer.Phase.BIOMES);
    }

    @Inject(method = "doCreateBiomes", at = @At("RETURN"))
    private void hyperion$endBiomeGeneration(Blender blender, RandomState randomState,
                                              StructureManager structureManager, ChunkAccess chunk,
                                              CallbackInfo ci) {
        GenerationTimer.end(chunk, GenerationTimer.Phase.BIOMES);
    }

    @Inject(method = "doFill", at = @At("HEAD"))
    private void hyperion$startNoiseGeneration(Blender blender, StructureManager structureManager,
                                                RandomState randomState, ChunkAccess chunk,
                                                int minYFloorDiv, int heightFloorDiv,
                                                CallbackInfoReturnable<ChunkAccess> cir) {
        GenerationTimer.start(chunk, GenerationTimer.Phase.NOISE);
    }

    @Inject(method = "doFill", at = @At("RETURN"))
    private void hyperion$endNoiseGeneration(Blender blender, StructureManager structureManager,
                                              RandomState randomState, ChunkAccess chunk,
                                              int minYFloorDiv, int heightFloorDiv,
                                              CallbackInfoReturnable<ChunkAccess> cir) {
        GenerationTimer.end(chunk, GenerationTimer.Phase.NOISE);
    }
}
