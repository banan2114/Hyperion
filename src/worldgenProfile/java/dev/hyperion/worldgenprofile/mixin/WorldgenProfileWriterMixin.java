package dev.hyperion.worldgenprofile.mixin;

import dev.hyperion.worldgen.WorldgenBlockStateWriter;
import dev.hyperion.worldgenprofile.ProfileTimer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WorldgenBlockStateWriter.class, remap = false)
public abstract class WorldgenProfileWriterMixin {
    @Inject(method = "setBlockStateUnchecked", at = @At("HEAD"))
    private static void hyperion$startWorldgenWrite(LevelChunkSection section, int x, int y, int z,
                                                     BlockState newState, CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.start(ProfileTimer.Phase.WORLDGEN_WRITE);
    }

    @Inject(method = "setBlockStateUnchecked", at = @At("RETURN"))
    private static void hyperion$endWorldgenWrite(LevelChunkSection section, int x, int y, int z,
                                                   BlockState newState, CallbackInfoReturnable<BlockState> cir) {
        ProfileTimer.end(ProfileTimer.Phase.WORLDGEN_WRITE);
    }
}
