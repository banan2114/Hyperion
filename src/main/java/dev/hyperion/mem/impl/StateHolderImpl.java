package dev.hyperion.mem.impl;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableTable;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMaps;
import dev.hyperion.mem.ducks.FastMapStateHolder;
import dev.hyperion.mem.fastmap.FastMap;
import dev.hyperion.Hyperion;
import dev.hyperion.mem.fastmap.table.FastmapNeighborTable;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.Map;

public class StateHolderImpl {
    public static final ThreadLocal<Map<Map<Property<?>, Comparable<?>>, ?>> LAST_STATE_MAP = new ThreadLocal<>();
    public static final ThreadLocal<FastMap<?>> LAST_FAST_STATE_MAP = new ThreadLocal<>();

    public static <S>
    void populateNeighbors(Map<Map<Property<?>, Comparable<?>>, S> states, FastMapStateHolder<S> holder) {
        if (states.size() == 1) {
            holder.setNeighborTable(ImmutableTable.of());
            holder.replacePropertyMap(Reference2ObjectMaps.emptyMap());
            return;
        }
        if (holder.getNeighborTable() != null) {
            throw new IllegalStateException();
        } else if (states == LAST_STATE_MAP.get()) {
            // Use threadlocal state to use the same fast map for all states of one block
            holder.setStateMap((FastMap<S>) LAST_FAST_STATE_MAP.get());
        } else {
            LAST_STATE_MAP.set(states);
            FastMap<S> globalTable = new FastMap<>(
                    holder.getVanillaPropertyMap().keySet(), states, Hyperion.config.compact_fast_map
            );
            holder.setStateMap(globalTable);
            LAST_FAST_STATE_MAP.set(globalTable);
        }
        int index = holder.getStateMap().getIndexOf(holder.getVanillaPropertyMap());
        holder.setStateIndex(index);
        holder.replacePropertyMap(new FastMapEntryMap(holder));
        holder.setNeighborTable(new FastmapNeighborTable<>(holder));
    }
}
