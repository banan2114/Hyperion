package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Memoizes the CompoundTag.getString/getInt reads inside
 * JigsawBlockEntity.loadAdditional. Placing a template piece creates
 * a block entity per jigsaw block, and every load re-reads the same
 * shared template tag (immutable during placement -- the same fact
 * the canAttach identity cache relies on): five string keys and two
 * int keys per block entity, each a HashMap probe via contains().
 * Results are cached verbatim including defaults, so hits return
 * exactly what vanilla read.
 */
@Mixin(JigsawBlockEntity.class)
public abstract class JigsawBlockEntityLoadMemoMixin {

    @Redirect(
            method = "loadAdditional",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/nbt/CompoundTag;getString(Ljava/lang/String;)Ljava/lang/String;"
            )
    )
    private String hyperion$memoizedGetString(CompoundTag tag, String key) {
        String cached = WorldgenExactCaches.getNbtString(tag, key);
        if (cached != null) {
            return cached;
        }
        String value = tag.getString(key);
        WorldgenExactCaches.putNbtString(tag, key, value);
        return value;
    }

    @Redirect(
            method = "loadAdditional",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/nbt/CompoundTag;getInt(Ljava/lang/String;)I"
            )
    )
    private int hyperion$memoizedGetInt(CompoundTag tag, String key) {
        Integer cached = WorldgenExactCaches.getNbtInt(tag, key);
        if (cached != null) {
            return cached;
        }
        int value = tag.getInt(key);
        WorldgenExactCaches.putNbtInt(tag, key, value);
        return value;
    }
}
