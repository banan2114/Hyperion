package net.caffeinemc.mods.lithium.common.world.chunk;

import net.minecraft.world.level.chunk.Palette;

public interface CompactingPackedIntegerArray {
    <T> void lithium$compact(Palette<T> srcPalette, Palette<T> dstPalette, short[] out);
}
