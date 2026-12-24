package dev.hyperion.worldgen;

/**
 * Exact-parity memoization for pure vanilla worldgen functions that the
 * 1.21.1 generation loops re-evaluate at identical inputs many times:
 *
 * <ul>
 *   <li>ShiftA/ShiftB offset noise depends only on (x, z) (resp. (z, x)),
 *       yet vanilla recomputes it for every block/quart in the column.</li>
 *   <li>Climate.Sampler.sample is a pure function of the sampler instance
 *       and the quart coordinates, but the surface system re-samples the
 *       same quart for every block in its 4x4x4 volume.</li>
 *   <li>Climate.ParameterList.findValue is a pure function of the list
 *       instance and the six TargetPoint values; the same TargetPoint is
 *       searched again for every block of a quart.</li>
 *   <li>MultiNoiseBiomeSource.getNoiseBiome is a pure function of the
 *       source, the sampler, the quart coordinates and the runtime
 *       approximation flag (the approx mixin folds the flag into the
 *       sampled coordinates, so both modes key separately).</li>
 *   <li>JigsawBlock.rotate/mirror and the NBT reads in
 *       JigsawBlockEntity.loadAdditional are pure functions of the
 *       interned state / shared template tag; placement re-evaluates
 *       them for every block of every placed piece.</li>
 * </ul>
 *
 * <p>Every cache is thread-local, direct-mapped and keyed by reference
 * identity of the owning vanilla object plus the full input, so a hit
 * returns exactly what the vanilla call would have returned for that
 * invocation; a collision only evicts. Null/NaN results are never trusted
 * as hits (they simply recompute), so degenerate vanilla outputs stay
 * correct. Entries keep their owning object reachable only until the slot
 * is overwritten, bounding retained memory per generation thread.</p>
 */
public final class WorldgenExactCaches {
    private WorldgenExactCaches() {
    }

    // ------------------------------------------------------------------
    // ShiftA / ShiftB two-dimensional offset noise.
    // Kind 0 = ShiftA (keyed by blockX/blockZ), 1 = ShiftB (same keying,
    // distinguished by kind so the two noises never share an entry).
    // ------------------------------------------------------------------

    private static final int SHIFT_CACHE_SIZE = 16384;
    private static final int SHIFT_CACHE_MASK = SHIFT_CACHE_SIZE - 1;
    private static final ThreadLocal<ShiftCache> SHIFT_CACHE = ThreadLocal.withInitial(ShiftCache::new);

    private static final class ShiftCache {
        final Object[] owners = new Object[SHIFT_CACHE_SIZE];
        final int[] xs = new int[SHIFT_CACHE_SIZE];
        final int[] zs = new int[SHIFT_CACHE_SIZE];
        final byte[] kinds = new byte[SHIFT_CACHE_SIZE];
        final double[] values = new double[SHIFT_CACHE_SIZE];
        final boolean[] present = new boolean[SHIFT_CACHE_SIZE];
    }

    /** Returns the cached shift value, or NaN on a miss. */
    public static double getShift(Object owner, int kind, int x, int z) {
        ShiftCache cache = SHIFT_CACHE.get();
        int slot = shiftSlot(owner, kind, x, z);
        if (cache.present[slot] && cache.kinds[slot] == kind && cache.owners[slot] == owner
                && cache.xs[slot] == x && cache.zs[slot] == z) {
            return cache.values[slot];
        }
        return Double.NaN;
    }

    public static void putShift(Object owner, int kind, int x, int z, double value) {
        if (Double.isNaN(value)) {
            return;
        }
        ShiftCache cache = SHIFT_CACHE.get();
        int slot = shiftSlot(owner, kind, x, z);
        cache.present[slot] = true;
        cache.kinds[slot] = (byte) kind;
        cache.owners[slot] = owner;
        cache.xs[slot] = x;
        cache.zs[slot] = z;
        cache.values[slot] = value;
    }

    private static int shiftSlot(Object owner, int kind, int x, int z) {
        int hash = System.identityHashCode(owner) * 1442695041;
        hash ^= x * 374761393;
        hash ^= z * 668265263;
        hash ^= kind * 1274126177;
        return hash & SHIFT_CACHE_MASK;
    }

    // ------------------------------------------------------------------
    // Climate.Sampler.sample(quartX, quartY, quartZ) -> TargetPoint.
    // The value type is kept as Object so this helper stays free of
    // Minecraft types; the mixin casts back.
    // ------------------------------------------------------------------

    private static final int SAMPLE_CACHE_SIZE = 8192;
    private static final int SAMPLE_CACHE_MASK = SAMPLE_CACHE_SIZE - 1;
    private static final ThreadLocal<SampleCache> SAMPLE_CACHE = ThreadLocal.withInitial(SampleCache::new);

    private static final class SampleCache {
        final Object[] owners = new Object[SAMPLE_CACHE_SIZE];
        final int[] xs = new int[SAMPLE_CACHE_SIZE];
        final int[] ys = new int[SAMPLE_CACHE_SIZE];
        final int[] zs = new int[SAMPLE_CACHE_SIZE];
        final Object[] values = new Object[SAMPLE_CACHE_SIZE];
        final boolean[] present = new boolean[SAMPLE_CACHE_SIZE];
    }

    /** Returns the cached TargetPoint, or null on a miss. */
    public static Object getSample(Object owner, int x, int y, int z) {
        SampleCache cache = SAMPLE_CACHE.get();
        int slot = sampleSlot(owner, x, y, z);
        if (cache.present[slot] && cache.owners[slot] == owner
                && cache.xs[slot] == x && cache.ys[slot] == y && cache.zs[slot] == z) {
            return cache.values[slot];
        }
        return null;
    }

    public static void putSample(Object owner, int x, int y, int z, Object value) {
        if (value == null) {
            return;
        }
        SampleCache cache = SAMPLE_CACHE.get();
        int slot = sampleSlot(owner, x, y, z);
        cache.present[slot] = true;
        cache.owners[slot] = owner;
        cache.xs[slot] = x;
        cache.ys[slot] = y;
        cache.zs[slot] = z;
        cache.values[slot] = value;
    }

    private static int sampleSlot(Object owner, int x, int y, int z) {
        int hash = System.identityHashCode(owner) * 1442695041;
        hash ^= x * 374761393;
        hash ^= y * 668265263;
        hash ^= z * 1274126177;
        return hash & SAMPLE_CACHE_MASK;
    }

    // ------------------------------------------------------------------
    // Climate.ParameterList.findValue(TargetPoint) -> biome holder.
    // Keyed by the list instance plus all six quantized TargetPoint
    // values, so a hit is the identical nearest-biome answer vanilla
    // computes for that exact point and list.
    // ------------------------------------------------------------------

    private static final int BIOME_CACHE_SIZE = 8192;
    private static final int BIOME_CACHE_MASK = BIOME_CACHE_SIZE - 1;
    private static final ThreadLocal<BiomeCache> BIOME_CACHE = ThreadLocal.withInitial(BiomeCache::new);

    private static final class BiomeCache {
        final Object[] owners = new Object[BIOME_CACHE_SIZE];
        final long[] temperature = new long[BIOME_CACHE_SIZE];
        final long[] humidity = new long[BIOME_CACHE_SIZE];
        final long[] continentalness = new long[BIOME_CACHE_SIZE];
        final long[] erosion = new long[BIOME_CACHE_SIZE];
        final long[] depth = new long[BIOME_CACHE_SIZE];
        final long[] weirdness = new long[BIOME_CACHE_SIZE];
        final Object[] values = new Object[BIOME_CACHE_SIZE];
        final boolean[] present = new boolean[BIOME_CACHE_SIZE];
    }

    /** Returns the cached biome value, or null on a miss. */
    public static Object getBiome(Object owner, long temperature, long humidity, long continentalness,
                                  long erosion, long depth, long weirdness) {
        BiomeCache cache = BIOME_CACHE.get();
        int slot = biomeSlot(owner, temperature, humidity, continentalness, erosion, depth, weirdness);
        if (cache.present[slot] && cache.owners[slot] == owner
                && cache.temperature[slot] == temperature && cache.humidity[slot] == humidity
                && cache.continentalness[slot] == continentalness && cache.erosion[slot] == erosion
                && cache.depth[slot] == depth && cache.weirdness[slot] == weirdness) {
            return cache.values[slot];
        }
        return null;
    }

    public static void putBiome(Object owner, long temperature, long humidity, long continentalness,
                                long erosion, long depth, long weirdness, Object value) {
        if (value == null) {
            return;
        }
        BiomeCache cache = BIOME_CACHE.get();
        int slot = biomeSlot(owner, temperature, humidity, continentalness, erosion, depth, weirdness);
        cache.present[slot] = true;
        cache.owners[slot] = owner;
        cache.temperature[slot] = temperature;
        cache.humidity[slot] = humidity;
        cache.continentalness[slot] = continentalness;
        cache.erosion[slot] = erosion;
        cache.depth[slot] = depth;
        cache.weirdness[slot] = weirdness;
        cache.values[slot] = value;
    }

    private static int biomeSlot(Object owner, long temperature, long humidity, long continentalness,
                                 long erosion, long depth, long weirdness) {
        long hash = System.identityHashCode(owner) * 1442695041L;
        hash ^= temperature * 374761393L;
        hash ^= humidity * 668265263L;
        hash ^= continentalness * 1274126177L;
        hash ^= erosion * 2246822519L;
        hash ^= depth * 3266489917L;
        hash ^= weirdness * 668265263L * 31L;
        hash ^= hash >>> 32;
        return (int) hash & BIOME_CACHE_MASK;
    }

    // ------------------------------------------------------------------
    // MultiNoiseBiomeSource.getNoiseBiome(quartX, quartY, quartZ,
    // sampler). The biome zoom picks corner quarts for neighbouring
    // block positions and every biome-reading surface condition
    // re-enters here, so vanilla repeats the climate sample and the
    // R-tree search for the same quart throughout a chunk. The result
    // is a pure function of (source instance, sampler instance, quart
    // coordinates) -- except that the approximation mixin folds the
    // runtime approximation flag into the sampled coordinates, so the
    // flag is part of the key too: an entry is only ever served in the
    // mode it was computed in, including across in-game toggles. The
    // begin/end call bracket additionally refuses to store when the
    // flag flipped during the vanilla call.
    // ------------------------------------------------------------------

    private static final int NOISE_BIOME_CACHE_SIZE = 8192;
    private static final int NOISE_BIOME_CACHE_MASK = NOISE_BIOME_CACHE_SIZE - 1;
    private static final ThreadLocal<NoiseBiomeCache> NOISE_BIOME_CACHE = ThreadLocal.withInitial(NoiseBiomeCache::new);
    private static final ThreadLocal<Boolean> NOISE_BIOME_CALL_APPROXIMATED = new ThreadLocal<>();

    private static final class NoiseBiomeCache {
        final Object[] owners = new Object[NOISE_BIOME_CACHE_SIZE];
        final Object[] samplers = new Object[NOISE_BIOME_CACHE_SIZE];
        final int[] xs = new int[NOISE_BIOME_CACHE_SIZE];
        final int[] ys = new int[NOISE_BIOME_CACHE_SIZE];
        final int[] zs = new int[NOISE_BIOME_CACHE_SIZE];
        final boolean[] approximated = new boolean[NOISE_BIOME_CACHE_SIZE];
        final Object[] values = new Object[NOISE_BIOME_CACHE_SIZE];
        final boolean[] present = new boolean[NOISE_BIOME_CACHE_SIZE];
    }

    /** Returns the cached biome holder, or null on a miss. */
    public static Object getNoiseBiome(Object owner, Object sampler, boolean approximated, int x, int y, int z) {
        NoiseBiomeCache cache = NOISE_BIOME_CACHE.get();
        int slot = noiseBiomeSlot(owner, sampler, approximated, x, y, z);
        if (cache.present[slot] && cache.owners[slot] == owner && cache.samplers[slot] == sampler
                && cache.approximated[slot] == approximated
                && cache.xs[slot] == x && cache.ys[slot] == y && cache.zs[slot] == z) {
            return cache.values[slot];
        }
        return null;
    }

    public static void putNoiseBiome(Object owner, Object sampler, boolean approximated, int x, int y, int z, Object value) {
        if (value == null) {
            return;
        }
        NoiseBiomeCache cache = NOISE_BIOME_CACHE.get();
        int slot = noiseBiomeSlot(owner, sampler, approximated, x, y, z);
        cache.present[slot] = true;
        cache.owners[slot] = owner;
        cache.samplers[slot] = sampler;
        cache.approximated[slot] = approximated;
        cache.xs[slot] = x;
        cache.ys[slot] = y;
        cache.zs[slot] = z;
        cache.values[slot] = value;
    }

    /** Records the approximation mode of an in-flight getNoiseBiome memo miss. */
    public static void beginNoiseBiomeCall(boolean approximated) {
        NOISE_BIOME_CALL_APPROXIMATED.set(approximated);
    }

    /**
     * Closes a call begun with {@link #beginNoiseBiomeCall}: stores the
     * computed value under the mode captured at call start, but only if
     * that mode is still current now. The value was produced by vanilla
     * under the mode active for its sample call; if the in-game toggle
     * flipped mid-call the modes disagree and the entry is dropped
     * rather than cached under the wrong mode. Always clears the
     * capture, and is a no-op (returns false) without a matching begin.
     */
    public static boolean endNoiseBiomeCall(Object owner, Object sampler, int x, int y, int z, Object value) {
        Boolean approximated = NOISE_BIOME_CALL_APPROXIMATED.get();
        NOISE_BIOME_CALL_APPROXIMATED.remove();
        if (approximated != null && approximated == WorldgenApproximation.isEnabled()) {
            putNoiseBiome(owner, sampler, approximated, x, y, z, value);
            return true;
        }
        return false;
    }

    private static int noiseBiomeSlot(Object owner, Object sampler, boolean approximated, int x, int y, int z) {
        int hash = System.identityHashCode(owner) * 1442695041;
        hash ^= System.identityHashCode(sampler) * 374761393;
        hash ^= x * 668265263;
        hash ^= y * 1274126177;
        hash ^= z * 0x85EBCA77;
        hash ^= approximated ? 0x9E3779B9 : 0;
        return hash & NOISE_BIOME_CACHE_MASK;
    }

    // ------------------------------------------------------------------
    // JigsawBlock.canAttach(first, second): pure function of the two
    // block states and their NBT tags (joint/target/name reads). Jigsaw
    // placement retries the same block pairs many times while growing
    // a structure, and both sides come from cached template instances:
    // states are interned singletons and template tags are never
    // mutated during placement (StructureTemplate only embeds the
    // reference when writing). Identity-keying on (state, tag) pairs
    // is therefore exact and the probe needs no NBT reads at all; any
    // mismatch is a miss and recomputes through vanilla.
    // ------------------------------------------------------------------

    private static final int ATTACH_CACHE_SIZE = 8192;
    private static final int ATTACH_CACHE_MASK = ATTACH_CACHE_SIZE - 1;
    private static final ThreadLocal<AttachCache> ATTACH_CACHE = ThreadLocal.withInitial(AttachCache::new);

    private static final class AttachCache {
        final Object[] firstStates = new Object[ATTACH_CACHE_SIZE];
        final Object[] firstTags = new Object[ATTACH_CACHE_SIZE];
        final Object[] secondStates = new Object[ATTACH_CACHE_SIZE];
        final Object[] secondTags = new Object[ATTACH_CACHE_SIZE];
        final boolean[] results = new boolean[ATTACH_CACHE_SIZE];
        final boolean[] present = new boolean[ATTACH_CACHE_SIZE];
    }

    /** Returns the cached attach result, or null on a miss. */
    public static Boolean getAttach(Object firstState, Object firstTag, Object secondState, Object secondTag) {
        AttachCache cache = ATTACH_CACHE.get();
        int slot = attachSlot(firstState, firstTag, secondState, secondTag);
        if (cache.present[slot] && cache.firstStates[slot] == firstState && cache.firstTags[slot] == firstTag
                && cache.secondStates[slot] == secondState && cache.secondTags[slot] == secondTag) {
            return cache.results[slot];
        }
        return null;
    }

    public static void putAttach(Object firstState, Object firstTag, Object secondState, Object secondTag,
                                 boolean result) {
        AttachCache cache = ATTACH_CACHE.get();
        int slot = attachSlot(firstState, firstTag, secondState, secondTag);
        cache.present[slot] = true;
        cache.firstStates[slot] = firstState;
        cache.firstTags[slot] = firstTag;
        cache.secondStates[slot] = secondState;
        cache.secondTags[slot] = secondTag;
        cache.results[slot] = result;
    }

    private static int attachSlot(Object firstState, Object firstTag, Object secondState, Object secondTag) {
        int hash = System.identityHashCode(firstState) * 1442695041;
        hash ^= System.identityHashCode(firstTag) * 374761393;
        hash ^= System.identityHashCode(secondState) * 668265263;
        hash ^= System.identityHashCode(secondTag) * 1274126177;
        return hash & ATTACH_CACHE_MASK;
    }

    // ------------------------------------------------------------------
    // JigsawBlock.rotate/mirror(state, rotation): pure function of the
    // interned state instance and the rotation/mirror enum (property
    // lookup, Direction rotation, interned setValue). Template
    // transforms recompute it for every jigsaw block of every placed
    // piece; a hit returns the identical interned BlockState vanilla
    // computed.
    // ------------------------------------------------------------------

    private static final int ROTATED_STATE_CACHE_SIZE = 1024;
    private static final int ROTATED_STATE_CACHE_MASK = ROTATED_STATE_CACHE_SIZE - 1;
    private static final ThreadLocal<RotatedStateCache> ROTATED_STATE_CACHE = ThreadLocal.withInitial(RotatedStateCache::new);

    private static final class RotatedStateCache {
        final Object[] owners = new Object[ROTATED_STATE_CACHE_SIZE];
        final byte[] kinds = new byte[ROTATED_STATE_CACHE_SIZE];
        final byte[] ordinals = new byte[ROTATED_STATE_CACHE_SIZE];
        final Object[] values = new Object[ROTATED_STATE_CACHE_SIZE];
        final boolean[] present = new boolean[ROTATED_STATE_CACHE_SIZE];
    }

    /** Returns the cached rotated/mirrored state, or null on a miss. */
    public static Object getRotatedState(Object state, boolean mirror, int ordinal) {
        RotatedStateCache cache = ROTATED_STATE_CACHE.get();
        int slot = rotatedStateSlot(state, mirror, ordinal);
        if (cache.present[slot] && cache.owners[slot] == state
                && cache.kinds[slot] == (mirror ? 1 : 0) && cache.ordinals[slot] == ordinal) {
            return cache.values[slot];
        }
        return null;
    }

    public static void putRotatedState(Object state, boolean mirror, int ordinal, Object value) {
        if (value == null) {
            return;
        }
        RotatedStateCache cache = ROTATED_STATE_CACHE.get();
        int slot = rotatedStateSlot(state, mirror, ordinal);
        cache.present[slot] = true;
        cache.owners[slot] = state;
        cache.kinds[slot] = (byte) (mirror ? 1 : 0);
        cache.ordinals[slot] = (byte) ordinal;
        cache.values[slot] = value;
    }

    private static int rotatedStateSlot(Object state, boolean mirror, int ordinal) {
        int hash = System.identityHashCode(state) * 1442695041;
        hash ^= mirror ? 374761393 : 0;
        hash ^= ordinal * 668265263;
        return hash & ROTATED_STATE_CACHE_MASK;
    }

    // ------------------------------------------------------------------
    // CompoundTag.getString/getInt reads inside
    // JigsawBlockEntity.loadAdditional. Every placed template piece
    // re-reads the same shared template tags (immutable during
    // placement -- the same fact the canAttach identity cache relies
    // on), paying HashMap probes per key per block entity. Results
    // are cached verbatim, including the "" / 0 defaults for absent
    // keys; a hit returns exactly what vanilla read.
    // ------------------------------------------------------------------

    private static final int NBT_STRING_CACHE_SIZE = 8192;
    private static final int NBT_STRING_CACHE_MASK = NBT_STRING_CACHE_SIZE - 1;
    private static final ThreadLocal<NbtStringCache> NBT_STRING_CACHE = ThreadLocal.withInitial(NbtStringCache::new);

    private static final class NbtStringCache {
        final Object[] owners = new Object[NBT_STRING_CACHE_SIZE];
        final String[] keys = new String[NBT_STRING_CACHE_SIZE];
        final Object[] values = new Object[NBT_STRING_CACHE_SIZE];
        final boolean[] present = new boolean[NBT_STRING_CACHE_SIZE];
    }

    /** Returns the cached string read, or null on a miss. */
    public static String getNbtString(Object tag, String key) {
        NbtStringCache cache = NBT_STRING_CACHE.get();
        int slot = nbtStringSlot(tag, key);
        if (cache.present[slot] && cache.owners[slot] == tag && key.equals(cache.keys[slot])) {
            return (String) cache.values[slot];
        }
        return null;
    }

    public static void putNbtString(Object tag, String key, String value) {
        if (value == null) {
            return;
        }
        NbtStringCache cache = NBT_STRING_CACHE.get();
        int slot = nbtStringSlot(tag, key);
        cache.present[slot] = true;
        cache.owners[slot] = tag;
        cache.keys[slot] = key;
        cache.values[slot] = value;
    }

    private static int nbtStringSlot(Object tag, String key) {
        int hash = System.identityHashCode(tag) * 1442695041;
        hash ^= key.hashCode() * 374761393;
        return hash & NBT_STRING_CACHE_MASK;
    }

    private static final int NBT_INT_CACHE_SIZE = 4096;
    private static final int NBT_INT_CACHE_MASK = NBT_INT_CACHE_SIZE - 1;
    private static final ThreadLocal<NbtIntCache> NBT_INT_CACHE = ThreadLocal.withInitial(NbtIntCache::new);

    private static final class NbtIntCache {
        final Object[] owners = new Object[NBT_INT_CACHE_SIZE];
        final String[] keys = new String[NBT_INT_CACHE_SIZE];
        final int[] values = new int[NBT_INT_CACHE_SIZE];
        final boolean[] present = new boolean[NBT_INT_CACHE_SIZE];
    }

    /** Returns the cached int read, or null on a miss. */
    public static Integer getNbtInt(Object tag, String key) {
        NbtIntCache cache = NBT_INT_CACHE.get();
        int slot = nbtIntSlot(tag, key);
        if (cache.present[slot] && cache.owners[slot] == tag && key.equals(cache.keys[slot])) {
            return cache.values[slot];
        }
        return null;
    }

    public static void putNbtInt(Object tag, String key, int value) {
        NbtIntCache cache = NBT_INT_CACHE.get();
        int slot = nbtIntSlot(tag, key);
        cache.present[slot] = true;
        cache.owners[slot] = tag;
        cache.keys[slot] = key;
        cache.values[slot] = value;
    }

    private static int nbtIntSlot(Object tag, String key) {
        int hash = System.identityHashCode(tag) * 1442695041;
        hash ^= key.hashCode() * 374761393;
        return hash & NBT_INT_CACHE_MASK;
    }
}
