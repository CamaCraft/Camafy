package net.camacraft.camafy.compat.worldedit;

import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.world.block.BlockState;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * Every state of one block as WorldEdit 7.2 sees it, without a map of its own per state (0.1.160, patch
 * {@code worldedit_block_states}).
 *
 * <p>WorldEdit builds all states of every registered block as the server starts. Each got a hash map of its values, an
 * immutable copy of it as its key, and a table naming the state one property away in every direction, each of those
 * found by looking its values up in a hash map whose keys collide by the hundred (the hash of a map is the sum of its
 * entries' hashes). With this pack's blocks (900 of them over 1000 states, one over 42,000) that filled the heap, or
 * ran past the server watchdog's minute.
 *
 * <p>The states stand in the order WorldEdit made them in: the product of the properties' values, the last property
 * changing fastest. A state's place in that order says its values and where its neighbours stand, so a state keeps
 * only the grid and its place ({@link Values}), and "this state with that value" is one addition.
 *
 * <p>Names WorldEdit's classes: touched only from {@code mixin.worldedit}, which applies with WorldEdit alone.
 */
public final class BlockStateGrid extends AbstractMap<Map<Property<?>, Object>, BlockState> {
    private final Property<?>[] properties;
    /** The values of each property, in the property's own order. */
    private final Object[][] values;
    /** How far apart two states stand that differ by one step of a property. */
    private final int[] strides;
    private final BlockState[] states;
    private final Values[] views;

    /** An empty grid over a block's properties, in WorldEdit's order of them; {@link #fill} makes its states. */
    public BlockStateGrid(List<? extends Property<?>> properties) {
        this.properties = properties.toArray(new Property<?>[0]);
        int n = this.properties.length;
        this.values = new Object[n][];
        this.strides = new int[n];
        long count = 1;
        for (int i = n - 1; i >= 0; i--) {
            this.values[i] = this.properties[i].getValues().toArray();
            this.strides[i] = (int) count;
            count *= this.values[i].length;
            if (count > Integer.MAX_VALUE) throw new IllegalArgumentException("too many block states: " + properties);
        }
        this.states = new BlockState[(int) count];
        this.views = new Values[(int) count];
        for (int i = 0; i < views.length; i++) views[i] = new Values(this, i);
    }

    /** Makes the states, each to answer with {@link #view(int)} for its values. Called once, before anyone else sees the grid. */
    public BlockStateGrid fill(IntFunction<BlockState> make) {
        for (int i = 0; i < states.length; i++) states[i] = make.apply(i);
        return this;
    }

    /** The values of the state at a place, as the read-only map WorldEdit's state hands out. */
    public Map<Property<?>, Object> view(int index) {
        return views[index];
    }

    private int slot(Object property) {
        for (int i = 0; i < properties.length; i++) {
            if (properties[i] == property) return i;
        }
        for (int i = 0; i < properties.length; i++) {
            if (properties[i].equals(property)) return i;
        }
        return -1;
    }

    private int step(int slot, Object value) {
        Object[] of = values[slot];
        for (int i = 0; i < of.length; i++) {
            if (of[i] == value) return i;
        }
        for (int i = 0; i < of.length; i++) {
            if (of[i].equals(value)) return i;
        }
        return -1;
    }

    private Object valueAt(int index, int slot) {
        Object[] of = values[slot];
        return of[index / strides[slot] % of.length];
    }

    /** The place of the state with exactly these values, or -1. */
    private int indexOf(Map<?, ?> wanted) {
        if (wanted instanceof Values view && view.grid == this) return view.index;
        if (wanted.size() != properties.length) return -1;
        int index = 0;
        for (Map.Entry<?, ?> e : wanted.entrySet()) {
            int slot = slot(e.getKey());
            int step = slot < 0 ? -1 : step(slot, e.getValue());
            if (step < 0) return -1;
            index += step * strides[slot];
        }
        return index;
    }

    @Override
    public BlockState get(Object key) {
        int index = key instanceof Map<?, ?> map ? indexOf(map) : -1;
        return index < 0 ? null : states[index];
    }

    @Override
    public boolean containsKey(Object key) {
        return get(key) != null;
    }

    @Override
    public int size() {
        return states.length;
    }

    @Override
    public Collection<BlockState> values() {
        return Arrays.asList(states);
    }

    @Override
    public Set<Entry<Map<Property<?>, Object>, BlockState>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public Iterator<Entry<Map<Property<?>, Object>, BlockState>> iterator() {
                return new Iterator<>() {
                    private int next;

                    @Override
                    public boolean hasNext() {
                        return next < states.length;
                    }

                    @Override
                    public Entry<Map<Property<?>, Object>, BlockState> next() {
                        if (next >= states.length) throw new NoSuchElementException();
                        int at = next++;
                        return new SimpleImmutableEntry<>(views[at], states[at]);
                    }
                };
            }

            @Override
            public int size() {
                return states.length;
            }
        };
    }

    /** One state's values. Read-only, as nothing changes a state once the grid is made. */
    public static final class Values extends AbstractMap<Property<?>, Object> {
        private final BlockStateGrid grid;
        private final int index;

        private Values(BlockStateGrid grid, int index) {
            this.grid = grid;
            this.index = index;
        }

        /** This state with another value for one property; null when it has no such property or value, as WorldEdit's table answered. */
        public BlockState with(Object property, Object value) {
            int slot = grid.slot(property);
            int step = slot < 0 ? -1 : grid.step(slot, value);
            if (step < 0) return null;
            int stride = grid.strides[slot];
            int now = index / stride % grid.values[slot].length;
            return grid.states[index + (step - now) * stride];
        }

        @Override
        public Object get(Object property) {
            int slot = grid.slot(property);
            return slot < 0 ? null : grid.valueAt(index, slot);
        }

        @Override
        public boolean containsKey(Object property) {
            return grid.slot(property) >= 0;
        }

        @Override
        public int size() {
            return grid.properties.length;
        }

        @Override
        public Set<Entry<Property<?>, Object>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public Iterator<Entry<Property<?>, Object>> iterator() {
                    return new Iterator<>() {
                        private int slot;

                        @Override
                        public boolean hasNext() {
                            return slot < grid.properties.length;
                        }

                        @Override
                        public Entry<Property<?>, Object> next() {
                            if (slot >= grid.properties.length) throw new NoSuchElementException();
                            int at = slot++;
                            return new SimpleImmutableEntry<>(grid.properties[at], grid.valueAt(index, at));
                        }
                    };
                }

                @Override
                public int size() {
                    return grid.properties.length;
                }
            };
        }
    }
}
