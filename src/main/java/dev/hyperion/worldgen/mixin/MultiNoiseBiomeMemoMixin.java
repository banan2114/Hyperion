package dev.hyperion.worldgen.mixin;

import dev.hyperion.worldgen.WorldgenApproximation;
import dev.hyperion.worldgen.WorldgenExactCaches;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Memoizes MultiNoiseBiomeSource.getNoiseBiome(quartX, quartY, quartZ,
 * sampler). The biome zoom resolves neighbouring block positions to
 * the same corner quart, and every biome-reading surface condition
 * re-enters here, so vanilla repeats the climate sample and the
 * R-tree search for identical inputs throughout a chunk. The exact
 * sampler/findValue caches already collapse those two steps to
 * probes; this memo sits above them and replaces both probes with a
 * single one on a hit. Keyed by (source instance, sampler instance,
 * quart coordinates, approximation flag) -- the flag matters because
 * the approximation mixin folds it into the sampled coordinates, and
 * the begin/end bracket in WorldgenExactCaches drops the store when
 * the in-game toggle flips during the vanilla call, so an entry is
 * only ever served in the mode it was computed in.
 */
@Mixin(MultiNoiseBiomeSource.class)
public abstract class MultiNoiseBiomeMemoMixin {

    @Inject(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
            at = @At("HEAD"), cancellable = true)
    private void hyperion$memoizedNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler,
                                             CallbackInfoReturnable<Holder<Biome>> cir) {
        boolean approximated = WorldgenApproximation.isEnabled();
        Object cached = WorldgenExactCaches.getNoiseBiome(this, sampler, approximated, quartX, quartY, quartZ);
        if (cached != null) {
            cir.setReturnValue((Holder<Biome>) cached);
            return;
        }
        WorldgenExactCaches.beginNoiseBiomeCall(approximated);
    }

    @Inject(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
            at = @At("RETURN"))
    private void hyperion$storeNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler,
                                          CallbackInfoReturnable<Holder<Biome>> cir) {
        WorldgenExactCaches.endNoiseBiomeCall(this, sampler, quartX, quartY, quartZ, cir.getReturnValue());
    }
}
