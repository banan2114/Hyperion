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
 * a structure. canAttach is a pure function of the two states and the
 * joint/target/name tag strings, so memoize it exactly; misses compute
 * through vanilla and store on return.
 */
@Mixin(JigsawBlock.class)
public abstract class JigsawBlockCanAttachMixin {

    @Inject(method = "canAttach", at = @At("HEAD"), cancellable = true)
    private static void hyperion$cachedCanAttach(StructureTemplate.StructureBlockInfo first,
                                                 StructureTemplate.StructureBlockInfo second,
                                                 CallbackInfoReturnable<Boolean> cir) {
        Boolean cached = WorldgenExactCaches.getAttach(
                first.state(), second.state(),
                first.nbt().getString("joint"),
                first.nbt().getString("target"),
                second.nbt().getString("name"));
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "canAttach", at = @At("RETURN"))
    private static void hyperion$storeCanAttach(StructureTemplate.StructureBlockInfo first,
                                                StructureTemplate.StructureBlockInfo second,
                                                CallbackInfoReturnable<Boolean> cir) {
        WorldgenExactCaches.putAttach(
                first.state(), second.state(),
                first.nbt().getString("joint"),
                first.nbt().getString("target"),
                second.nbt().getString("name"),
                cir.getReturnValue());
    }
}
