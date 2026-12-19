package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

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
