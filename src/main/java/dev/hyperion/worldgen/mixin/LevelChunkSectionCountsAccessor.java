package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Доступ к приватным счётчикам LevelChunkSection (порт Noisium):
 * direct-palette-запись в doFill должна поддерживать их в актуальном
 * состоянии, как это делала бы ванильная setBlockState.
 */
@Mixin(LevelChunkSection.class)
public interface LevelChunkSectionCountsAccessor {

    @Accessor("nonEmptyBlockCount")
    short hyperion$getNonEmptyBlockCount();

    @Accessor("nonEmptyBlockCount")
    void hyperion$setNonEmptyBlockCount(short value);

    @Accessor("tickingBlockCount")
    short hyperion$getTickingBlockCount();

    @Accessor("tickingBlockCount")
    void hyperion$setTickingBlockCount(short value);

    @Accessor("tickingFluidCount")
    short hyperion$getTickingFluidCount();

    @Accessor("tickingFluidCount")
    void hyperion$setTickingFluidCount(short value);
}
