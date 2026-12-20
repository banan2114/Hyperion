package dev.hyperion.worldgenprofile.mixin;

import dev.hyperion.worldgenprofile.ProfileTimer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MaterialRuleList.class)
public abstract class WorldgenProfileMaterialMixin {
    @Inject(method = "calculate", at = @At("HEAD"))
    private void hyperion$startMaterialCalculate(DensityFunction.FunctionContext context,
                                                  CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.start(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
    }

    @Inject(method = "calculate", at = @At("RETURN"))
    private void hyperion$endMaterialCalculate(DensityFunction.FunctionContext context,
                                                CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.end(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
    }
}
