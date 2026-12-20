package dev.hyperion.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Array traversal for NoiseChunk's immutable material-rule lists. */
@Mixin(MaterialRuleList.class)
public abstract class MaterialRuleArrayListMixin {

    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    /*
     * The list is immutable, so its rule references can be cached safely. A
     * volatile publication also makes the snapshot safe for parallel chunk
     * generation; duplicate initialization only creates equivalent arrays.
     */
    @Unique
    private volatile NoiseChunk.BlockStateFiller[] hyperion$materialRuleArray;

    @Inject(method = "calculate", at = @At("HEAD"), cancellable = true)
    private void hyperion$calculateImmutableArray(DensityFunction.FunctionContext context,
                                                   CallbackInfoReturnable<BlockState> cir) {
        if (!(this.materialRuleList instanceof ImmutableList<?> rules)) {
            return;
        }

        NoiseChunk.BlockStateFiller[] array = this.hyperion$materialRuleArray;
        if (array == null) {
            array = new NoiseChunk.BlockStateFiller[rules.size()];
            for (int i = 0; i < array.length; i++) {
                array[i] = (NoiseChunk.BlockStateFiller) rules.get(i);
            }
            this.hyperion$materialRuleArray = array;
        }
        cir.setReturnValue(WorldgenMaterialRuleCalculator.calculateArray(array, context));
    }
}
