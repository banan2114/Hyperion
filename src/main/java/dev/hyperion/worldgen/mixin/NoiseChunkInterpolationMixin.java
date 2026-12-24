package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenApproximation;
import dev.hyperion.worldgen.MaterialCacheAccess;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Consumer;

/**
 * Removes ArrayList modification checks from the interpolation hot loop.
 *
 * <p>Approximation mode additionally skips the per-block updateForZ
 * interpolator refresh at blocks whose material result is already cached
 * by the column reuse (see WorldgenMaterialRuleCalculator): their density
 * is never queried, so the lerped values would be discarded unread. The
 * prediction reads the same cache the material calculation is about to
 * read, with identical key computation, and no code between the check and
 * the calculation mutates it. updateForY/updateForX always run (they are
 * per-row/per-column, and miss blocks need their state current).</p>
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkInterpolationMixin {

    @Shadow
    @Final
    private NoiseChunk.BlockStateFiller blockStateRule;

    @Redirect(
            method = {"updateForY", "updateForX"},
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

    @Redirect(
            method = "updateForZ",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"
            )
    )
    private void hyperion$forEachInterpolatorZ(List<NoiseChunk.NoiseInterpolator> interpolators,
                                                Consumer<? super NoiseChunk.NoiseInterpolator> action) {
        if (WorldgenApproximation.isEnabled() && this.hyperion$materialReuseWouldHit()) {
            // Density at this block comes from the material cache; the
            // interpolator state is not read. Vanilla's interpolation
            // counter increment in updateForZ itself still happens.
            return;
        }
        for (int i = 0; i < interpolators.size(); i++) {
            action.accept(interpolators.get(i));
        }
    }

    private boolean hyperion$materialReuseWouldHit() {
        if (!(this instanceof MaterialCacheAccess access)) {
            return false;
        }
        if (!(this.blockStateRule instanceof MaterialRuleList ruleList)) {
            return false;
        }
        if (!(ruleList.materialRuleList() instanceof ImmutableList<?> rules)) {
            return false;
        }
        NoiseChunk chunk = (NoiseChunk) (Object) this;
        return WorldgenMaterialRuleCalculator.wouldReuseHit(
                access.hyperion$materialCache(), rules, chunk.blockX(), chunk.blockY(), chunk.blockZ());
    }
}
