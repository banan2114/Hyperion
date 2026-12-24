package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.RandomAccess;

/**
 * Vanilla SequenceRule.tryApply iterates with an enhanced for loop,
 * allocating an Iterator on every call -- and surface generation calls
 * it for every default block through several nested sequences. The
 * lists vanilla builds (ImmutableList from the codec builder,
 * Arrays.asList from code-built rule sources) are indexed-access
 * lists where get(i) follows iteration order exactly, so an indexed
 * loop returns the identical first match without the allocation.
 * Any other list implementation keeps the vanilla iterator path.
 */
@Mixin(SurfaceRules.SequenceRule.class)
public abstract class SequenceRuleMixin {

    @Shadow
    @Final
    private List<SurfaceRules.SurfaceRule> rules;

    @Inject(method = "tryApply", at = @At("HEAD"), cancellable = true)
    private void hyperion$indexedTryApply(int x, int y, int z,
                                          CallbackInfoReturnable<BlockState> cir) {
        List<SurfaceRules.SurfaceRule> rules = this.rules;
        if (!(rules instanceof RandomAccess || rules instanceof ImmutableList)) {
            return;
        }
        for (int i = 0, size = rules.size(); i < size; i++) {
            BlockState state = rules.get(i).tryApply(x, y, z);
            if (state != null) {
                cir.setReturnValue(state);
                return;
            }
        }
        cir.setReturnValue(null);
    }
}
