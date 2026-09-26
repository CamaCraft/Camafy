package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.PhysicsHook;
import net.minecraft.resources.ResourceLocation;
import org.valkyrienskies.core.api.ships.PhysShip;
import org.valkyrienskies.core.api.world.PhysLevel;

import java.util.Arrays;
import java.util.Objects;

/**
 * The registered physics hooks, as an array the physics thread reads without locking. Writes
 * (rare: registration at setup) copy the array.
 */
final class ForceHooks {
    /** One registered hook; exactly one of {@code facade} / {@code typed} is set. */
    record Entry(ResourceLocation key, PhysicsHook facade, TypedPhysicsHook typed) {
        void run(PhysBodyImpl body, PhysShip ship, PhysLevel level, double dt) {
            if (typed != null) typed.onPhysicsTick(ship, level, dt);
            else facade.onPhysicsTick(body, dt);
        }
    }

    private static final Entry[] NONE = new Entry[0];
    private static volatile Entry[] entries = NONE;

    private ForceHooks() {}

    static Entry[] snapshot() {
        return entries;
    }

    static void register(ResourceLocation key, PhysicsHook hook) {
        put(new Entry(Objects.requireNonNull(key), Objects.requireNonNull(hook), null));
    }

    static void register(ResourceLocation key, TypedPhysicsHook hook) {
        put(new Entry(Objects.requireNonNull(key), null, Objects.requireNonNull(hook)));
    }

    static synchronized void unregister(ResourceLocation key) {
        Entry[] current = entries;
        for (int i = 0; i < current.length; i++) {
            if (current[i].key().equals(key)) {
                Entry[] next = new Entry[current.length - 1];
                System.arraycopy(current, 0, next, 0, i);
                System.arraycopy(current, i + 1, next, i, current.length - i - 1);
                entries = next;
                return;
            }
        }
    }

    /** Removes a hook that threw (it stays removed for the session) and logs why, once. */
    static void failed(Entry entry, Throwable t) {
        synchronized (ForceHooks.class) {
            Entry[] current = entries;
            int at = Arrays.asList(current).indexOf(entry);
            if (at < 0) return; // already removed (logged then)
            Entry[] next = new Entry[current.length - 1];
            System.arraycopy(current, 0, next, 0, at);
            System.arraycopy(current, at + 1, next, at, current.length - at - 1);
            entries = next;
        }
        Camafy.LOGGER.error("Camafy: ship physics hook '{}' threw on the physics thread and has been removed", entry.key(), t);
    }

    private static synchronized void put(Entry entry) {
        Entry[] current = entries;
        for (int i = 0; i < current.length; i++) {
            if (current[i].key().equals(entry.key())) {
                Entry[] next = current.clone();
                next[i] = entry;
                entries = next;
                return;
            }
        }
        Entry[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = entry;
        entries = next;
    }
}
