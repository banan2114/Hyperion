package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Avoids iterator allocation for the immutable lists built by NoiseChunk. */
@Mixin(MaterialRuleList.class)
public abstract class MaterialRuleListMixin {

    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    /**
     * NoiseChunk.forChunk supplies an ImmutableList. Other List implementations
     * keep the original iterator path because indexed access is not universally
     * semantics-preserving for arbitrary List implementations.
     */
    @Inject(method = "calculate", at = @At("HEAD"), cancellable = true)
    private void hyperion$calculateImmutableList(DensityFunction.FunctionContext context,
                                                  CallbackInfoReturnable<BlockState> cir) {
        if (!(this.materialRuleList instanceof ImmutableList<?> rules)) {
            return;
        }

        for (int i = 0; i < rules.size(); i++) {
            NoiseChunk.BlockStateFiller rule = (NoiseChunk.BlockStateFiller) rules.get(i);
            BlockState state = rule.calculate(context);
            if (state != null) {
                cir.setReturnValue(state);
                return;
            }
        }
        cir.setReturnValue(null);
    }
}
