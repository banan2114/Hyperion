package dev.hyperion.worldgen;

/** Primitive counter updates shared by the chunk-generation mixin and tests. */
public final class BlockCounterUtils {
    private BlockCounterUtils() {
    }

    public static int update(int current, boolean oldPresent, boolean newPresent) {
        return current + (newPresent ? 1 : 0) - (oldPresent ? 1 : 0);
    }
}
