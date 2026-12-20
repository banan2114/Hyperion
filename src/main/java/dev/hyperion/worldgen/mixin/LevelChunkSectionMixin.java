package dev.hyperion.worldgen.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMixin {

    @Unique
    private static final int hyperion$BIOME_SIZE = 4;

    @Shadow
    private PalettedContainerRO<Holder<Biome>> biomes;

    /**
     * Keep the target's X→Y→Z traversal. Biome resolvers are allowed to keep
     * state, so changing the resolver call order is not a semantics-preserving
     * optimization even when the final palette hashes happen to match.
     */
    @Overwrite
    public void fillBiomesFromNoise(BiomeResolver biomeResolver, Climate.Sampler sampler, int x, int y, int z) {
        PalettedContainer<Holder<Biome>> container = this.biomes.recreate();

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
}
