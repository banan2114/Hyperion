package net.caffeinemc.mods.lithium.common.ai;

import java.util.Iterator;
import net.minecraft.world.entity.ai.behavior.ShufflingList;

public interface WeightedListIterable<U> extends Iterable<U> {
    /**
     * {@inheritDoc}
     */
    Iterator<U> iterator();

    @SuppressWarnings("unchecked")
    static <T> Iterable<? extends T> cast(ShufflingList<T> list) {
        return ((WeightedListIterable<T>) list);
    }

    class ListIterator<U> implements Iterator<U> {
        private final Iterator<ShufflingList.WeightedEntry<? extends U>> inner;

        public ListIterator(Iterator<ShufflingList.WeightedEntry<? extends U>> inner) {
            this.inner = inner;
        }

        @Override
        public boolean hasNext() {
            return this.inner.hasNext();
        }

        @Override
        public U next() {
            return this.inner.next().getData();
        }
    }
}
