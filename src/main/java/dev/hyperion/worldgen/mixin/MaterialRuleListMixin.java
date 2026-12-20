package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

/** Avoids iterator allocation for the immutable lists built by NoiseChunk. */
@Mixin(MaterialRuleList.class)
public abstract class MaterialRuleListMixin {

    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    /**
     * @author Hyperion
     * @reason Avoid callback and iterator overhead for NoiseChunk's immutable lists.
     */
    @Overwrite
    public BlockState calculate(DensityFunction.FunctionContext context) {
        if (this.materialRuleList instanceof ImmutableList<?> rules) {
            return WorldgenMaterialRuleCalculator.calculateImmutableList(rules, context);
        }

        // Keep vanilla iteration and first-non-null semantics for arbitrary Lists.
        for (NoiseChunk.BlockStateFiller rule : this.materialRuleList) {
            BlockState state = rule.calculate(context);
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}
