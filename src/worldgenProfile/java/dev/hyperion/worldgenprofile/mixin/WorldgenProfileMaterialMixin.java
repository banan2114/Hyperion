package dev.hyperion.worldgenprofile.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgenprofile.ProfileTimer;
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

@Mixin(MaterialRuleList.class)
public abstract class WorldgenProfileMaterialMixin {
    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    @Inject(method = "calculate", at = @At("HEAD"))
    private void hyperion$startMaterialCalculate(DensityFunction.FunctionContext context,
                                                  CallbackInfoReturnable<BlockState> cir) {
        // The immutable fast path is timed around WorldgenMaterialRuleCalculator.
        if (!(this.materialRuleList instanceof ImmutableList<?>)) {
            ProfileTimer.start(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
        }
    }

    @Inject(method = "calculate", at = @At("RETURN"))
    private void hyperion$endMaterialCalculate(DensityFunction.FunctionContext context,
                                                CallbackInfoReturnable<BlockState> cir) {
        if (!(this.materialRuleList instanceof ImmutableList<?>)) {
            ProfileTimer.end(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
        }
    }
}
