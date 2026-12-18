package dev.hyperion.worldgen.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Порт Noisium (LGPL-3.0, Copyright (c) Steveplays28): порядок обхода
 * осей при заполнении биомов — X самый внутренний (палитра хранит
 * индексы с непрерывным X, доступ к storage кэше-дружелюбнее).
 */
@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMixin {

    @Unique
    private static final int hyperion$BIOME_SIZE = 4;

    @Shadow
    @Final
    private PalettedContainerRO<Holder<Biome>> biomes;

    /**
     * @author Steveplays28 (порт: Hyperion)
     * @reason Порядок циклов Y→Z→X вместо ванильного X→Y→Z.
     */
    @Overwrite
    public void fillBiomesFromNoise(BiomeResolver biomeResolver, Climate.Sampler sampler, int x, int y, int z) {
        PalettedContainer<Holder<Biome>> container = this.biomes.recreate();

        for (int posY = 0; posY < hyperion$BIOME_SIZE; ++posY) {
            for (int posZ = 0; posZ < hyperion$BIOME_SIZE; ++posZ) {
                for (int posX = 0; posX < hyperion$BIOME_SIZE; ++posX) {
                    container.getAndSetUnchecked(posX, posY, posZ,
                            biomeResolver.getNoiseBiome(x + posX, y + posY, z + posZ, sampler));
                }
            }
        }

        this.biomes = container;
    }
}
