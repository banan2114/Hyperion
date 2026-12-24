package dev.hyperion.worldgen.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Vanilla {@code SurfaceRules.Context.updateY} allocates a fresh Guava
 * {@code Suppliers.memoize} wrapper (plus its capture lambda) on every
 * call — once per block on the surface scan path, roughly 98k
 * allocations per chunk, most never evaluated. Replace it with one
 * reusable supplier per Context instance that memoizes by the
 * {@code lastUpdateY} stamp and resolves through the same
 * {@code biomeGetter} + {@code pos} coordinates vanilla captures.
 *
 * <p>Result-identical: the supplier is only ever read
 * ({@code context.biome.get()}) inside the current updateY window, and
 * every updateY/updateXZ bumps the stamp, forcing recomputation with
 * the new coordinates exactly like a fresh vanilla supplier.</p>
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public abstract class SurfaceRulesContextBiomeMixin {

    @Shadow
    private Function<BlockPos, Holder<Biome>> biomeGetter;

    @Shadow
    private BlockPos.MutableBlockPos pos;

    @Shadow
    private Supplier<Holder<Biome>> biome;

    @Shadow
    private long lastUpdateY;

    @Shadow
    private int blockY;

    @Shadow
    private int waterHeight;

    @Shadow
    private int stoneDepthBelow;

    @Shadow
    private int stoneDepthAbove;

    @Unique
    private Holder<Biome> hyperion$biomeValue;

    @Unique
    private long hyperion$biomeStamp = Long.MIN_VALUE;

    @Unique
    private int hyperion$biomeX;

    @Unique
    private int hyperion$biomeY;

    @Unique
    private int hyperion$biomeZ;

    @Unique
    private final Supplier<Holder<Biome>> hyperion$sharedBiomeSupplier = () -> {
        if (this.hyperion$biomeStamp != this.lastUpdateY) {
            this.hyperion$biomeStamp = this.lastUpdateY;
            this.hyperion$biomeValue = this.biomeGetter.apply(
                    this.pos.set(this.hyperion$biomeX, this.hyperion$biomeY, this.hyperion$biomeZ));
        }
        return this.hyperion$biomeValue;
    };

    /**
     * @author Hyperion
     * @reason Reusable lazy biome supplier instead of a per-call memoize
     *         allocation; the remaining assignments are vanilla's verbatim.
     */
    @Overwrite
    protected void updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z) {
        this.lastUpdateY++;
        this.biome = this.hyperion$sharedBiomeSupplier;
        this.hyperion$biomeX = x;
        this.hyperion$biomeY = y;
        this.hyperion$biomeZ = z;
        this.blockY = y;
        this.waterHeight = waterHeight;
        this.stoneDepthBelow = stoneDepthBelow;
        this.stoneDepthAbove = stoneDepthAbove;
    }
}
