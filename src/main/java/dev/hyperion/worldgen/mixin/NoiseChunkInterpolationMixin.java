package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Consumer;

/** Removes ArrayList modification checks from the interpolation hot loop. */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkInterpolationMixin {

    @Redirect(
            method = {"updateForY", "updateForX", "updateForZ"},
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"
            )
    )
    private void hyperion$forEachInterpolator(List<NoiseChunk.NoiseInterpolator> interpolators,
                                               Consumer<? super NoiseChunk.NoiseInterpolator> action) {
        // These callbacks only update interpolation values; they do not modify
        // the list. Keep the same order and callback count without forEach's
        // per-element modCount checks.
        for (int i = 0; i < interpolators.size(); i++) {
            action.accept(interpolators.get(i));
        }
    }
}
