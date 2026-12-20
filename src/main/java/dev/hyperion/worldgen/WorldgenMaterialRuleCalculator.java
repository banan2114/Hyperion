package dev.hyperion.worldgen;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;

/** Generation-only material-rule evaluation for NoiseChunk's immutable lists. */
public final class WorldgenMaterialRuleCalculator {
    private WorldgenMaterialRuleCalculator() {
    }

    public static BlockState calculateImmutableList(ImmutableList<?> rules,
                                                     DensityFunction.FunctionContext context) {
        // ImmutableList cannot change size while a rule is being evaluated.
        final int size = rules.size();
        for (int i = 0; i < size; i++) {
            NoiseChunk.BlockStateFiller rule = (NoiseChunk.BlockStateFiller) rules.get(i);
            BlockState state = rule.calculate(context);
            if (state != null) {
                return state;
            }
        }
        return null;
    }

    /** Evaluate a stable array snapshot of an immutable rule list. */
    public static BlockState calculateArray(NoiseChunk.BlockStateFiller[] rules,
                                             DensityFunction.FunctionContext context) {
        final int size = rules.length;
        for (int i = 0; i < size; i++) {
            BlockState state = rules[i].calculate(context);
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}
