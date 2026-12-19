package dev.hyperion.mem.fastmap;

import net.minecraft.world.level.block.state.properties.Property;

/**
 * Defines the indexing strategy for a single property in a FastMap
 */
public abstract class FastMapKey<T extends Comparable<T>> {
    /**
     * Maps values of the property to indices in [0, numValues()) and vice versa
     */
    private final PropertyIndexer<T> indexer;

    protected FastMapKey(Property<T> property) {
        this.indexer = PropertyIndexer.makeIndexer(property);
    }

    public abstract T getValue(int mapIndex);

    abstract int replaceIn(int mapIndex, Comparable<?> newValue);

    abstract int toPartialMapIndex(Comparable<?> value);

    /**
     * @return An integer such that adding multiples of this value does not change the result of getValue
     */
    abstract int getFactorToNext();

    public final int numValues() {
        return indexer.numValues();
    }

    public final Property<T> getProperty() {
        return indexer.getProperty();
    }

    protected final int getInternalIndex(Comparable<?> value) {
        return indexer.toIndex((T) value);
    }

    protected final T byInternalIndex(int internalIndex) {
        return indexer.byIndex(internalIndex);
    }
}
