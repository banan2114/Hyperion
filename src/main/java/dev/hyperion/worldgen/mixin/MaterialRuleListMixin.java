package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import org.jetbrains.annotations.Nullable;
import java.util.List;

/** Indexed iteration avoids creating an iterator for every interpolated block. */
@Mixin(MaterialRuleList.class)
public abstract class MaterialRuleListMixin {

    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    /**
     * @author Steveplays28 (port: Hyperion)
     * @reason Preserve first-non-null order while avoiding List iterator allocation.
     */
    @Overwrite
    @Nullable
    public BlockState calculate(DensityFunction.FunctionContext functionContext) {
        for (int i = 0; i < this.materialRuleList.size(); i++) {
            BlockState blockState = this.materialRuleList.get(i).calculate(functionContext);
            if (blockState != null) {
                return blockState;
            }
        }
        return null;
    }
}
