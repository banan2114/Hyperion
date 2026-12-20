package dev.hyperion.worldgenprofile.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import dev.hyperion.worldgenprofile.ProfileTimer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WorldgenMaterialRuleCalculator.class, remap = false)
public abstract class WorldgenProfileMaterialCalculatorMixin {
    @Inject(method = "calculateImmutableList", at = @At("HEAD"))
    private static void hyperion$startMaterialCalculate(ImmutableList<?> rules,
                                                         DensityFunction.FunctionContext context,
                                                         CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.start(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
    }

    @Inject(method = "calculateImmutableList", at = @At("RETURN"))
    private static void hyperion$endMaterialCalculate(ImmutableList<?> rules,
                                                       DensityFunction.FunctionContext context,
                                                       CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.end(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
    }

    @Inject(method = "calculateArray", at = @At("HEAD"))
    private static void hyperion$startArrayMaterialCalculate(NoiseChunk.BlockStateFiller[] rules,
                                                              DensityFunction.FunctionContext context,
                                                              CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.start(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
    }

    @Inject(method = "calculateArray", at = @At("RETURN"))
    private static void hyperion$endArrayMaterialCalculate(NoiseChunk.BlockStateFiller[] rules,
                                                            DensityFunction.FunctionContext context,
                                                            CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.end(ProfileTimer.Phase.MATERIAL_RULE_CALCULATE);
    }
}
