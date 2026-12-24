package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Fast identity path in front of NoiseChunk.wrap's equality HashMap.
 *
 * <p>Vanilla wrap() deduplicates wrapped density functions through a
 * HashMap keyed by the (record) density functions themselves, so every
 * lookup pays a deep recursive hashCode over the whole subtree (about
 * 6% of generation CPU in the production profile, including hash-bin
 * treeification from equal subtrees). Instances that wrap() has already
 * seen - shared registry subtrees, singletons, holder values - are
 * answered from an IdentityHashMap first and skip the deep hash. Misses
 * fall through to the untouched vanilla computeIfAbsent, so equality
 * deduplication for fresh-but-equal instances behaves exactly as
 * vanilla; results are identical either way.</p>
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkWrapIdentityMixin {

    // Presized: a NoiseChunk wraps on the order of a thousand functions, and
    // growth from the default capacity dominated the saved hash cost.
    @Unique
    private final Map<DensityFunction, DensityFunction> hyperion$wrappedByIdentity = new IdentityHashMap<>(16384);

    @Redirect(
            method = "wrap",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"
            )
    )
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Object hyperion$wrapIdentityFirst(
            Map map, Object key, Function mappingFunction) {
        DensityFunction functionKey = (DensityFunction) key;
        DensityFunction cached = this.hyperion$wrappedByIdentity.get(functionKey);
        if (cached != null) {
            return cached;
        }
        Object result = map.computeIfAbsent(key, mappingFunction);
        this.hyperion$wrappedByIdentity.put(functionKey, (DensityFunction) result);
        return result;
    }
}
