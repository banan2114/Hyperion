package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Jigsaw placement re-tests the same block pairs many times while growing
 * a structure. canAttach is a pure function of the two states and their
 * NBT tags, and both sides come from cached template instances that
 * placement never mutates, so memoize it exactly by identity; misses
 * compute through vanilla and store on return. The probe performs no
 * NBT reads, which is where the vanilla cost sits.
 */
@Mixin(JigsawBlock.class)
public abstract class JigsawBlockCanAttachMixin {

    @Inject(method = "canAttach", at = @At("HEAD"), cancellable = true)
    private static void hyperion$cachedCanAttach(StructureTemplate.StructureBlockInfo first,
                                                 StructureTemplate.StructureBlockInfo second,
                                                 CallbackInfoReturnable<Boolean> cir) {
        Boolean cached = WorldgenExactCaches.getAttach(
                first.state(), first.nbt(), second.state(), second.nbt());
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "canAttach", at = @At("RETURN"))
    private static void hyperion$storeCanAttach(StructureTemplate.StructureBlockInfo first,
                                                StructureTemplate.StructureBlockInfo second,
                                                CallbackInfoReturnable<Boolean> cir) {
        WorldgenExactCaches.putAttach(
                first.state(), first.nbt(), second.state(), second.nbt(),
                cir.getReturnValue());
    }
}
