package dev.hyperion.worldgenprofile.mixin;

import dev.hyperion.worldgenprofile.ProfileTimer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NoiseChunk.class)
public abstract class WorldgenProfileNoiseMixin {
    @Inject(method = "getInterpolatedState", at = @At("HEAD"))
    private void hyperion$startInterpolatedState(CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.start(ProfileTimer.Phase.INTERPOLATED_STATE);
    }

    @Inject(method = "getInterpolatedState", at = @At("RETURN"))
    private void hyperion$endInterpolatedState(CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.end(ProfileTimer.Phase.INTERPOLATED_STATE);
    }
}
