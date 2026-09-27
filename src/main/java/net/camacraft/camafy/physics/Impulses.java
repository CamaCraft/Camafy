package net.camacraft.camafy.physics;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.gravity.Gravity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Velocity changes one mod gives an entity whose motion another mod scripts.
 *
 * <p>Some entities rewrite their own velocity every tick: an Automobility kart keeps its speed in
 * its own fields and sets {@code deltaMovement} from them, so a plain {@code setDeltaMovement}
 * from Full Stop (a ship launching the kart, a crash bounce) is gone a tick later. The mod that
 * scripts such an entity registers a {@link Handler} that turns the change into its own state (MKW
 * Mobility feeds a kart's boost and vertical speed); everyone else calls {@link #add} instead of
 * writing {@code deltaMovement} themselves.
 *
 * <p>With no handler taking the entity, {@link #add} adds the change to {@code deltaMovement} in
 * world axes (Gravity Unbound frames included) and marks the entity as pushed, which is what a
 * direct write would have done. Call it on the side that simulates the entity's movement: the
 * server for mobs and unridden vehicles, the driving client for a vehicle a player controls. A
 * handler that throws is dropped and logged; the change then falls back to the default.
 */
public final class Impulses {
    /** Takes velocity changes for the entities whose motion one mod scripts. */
    public interface Handler {
        /** Whether this mod scripts the entity's motion, so its velocity changes must come here. */
        boolean handles(Entity entity);

        /**
         * Applies a velocity change to an entity {@link #handles} accepted.
         *
         * @param worldDelta the change, world axes, blocks per tick
         */
        void apply(Entity entity, Vec3 worldDelta);
    }

    private record Entry(ResourceLocation owner, Handler handler) {}

    private static final Entry[] NONE = new Entry[0];
    private static volatile Entry[] entries = NONE;

    private Impulses() {}

    /** Registers (or replaces, for the same id) a handler. */
    public static synchronized void register(ResourceLocation owner, Handler handler) {
        Entry[] current = entries;
        for (int i = 0; i < current.length; i++) {
            if (current[i].owner.equals(owner)) {
                Entry[] next = current.clone();
                next[i] = new Entry(owner, handler);
                entries = next;
                return;
            }
        }
        Entry[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = new Entry(owner, handler);
        entries = next;
    }

    /** Removes a handler (e.g. when its mod's feature is switched off). */
    public static synchronized void unregister(ResourceLocation owner) {
        Entry[] current = entries;
        for (int i = 0; i < current.length; i++) {
            if (current[i].owner.equals(owner)) {
                Entry[] next = new Entry[current.length - 1];
                System.arraycopy(current, 0, next, 0, i);
                System.arraycopy(current, i + 1, next, i, current.length - i - 1);
                entries = next;
                return;
            }
        }
    }

    /**
     * Gives {@code entity} a velocity change of {@code worldDelta} (world axes, blocks per tick).
     *
     * @return true when a registered handler took it, false when it went into
     *         {@code deltaMovement} the default way
     */
    public static boolean add(Entity entity, Vec3 worldDelta) {
        if (worldDelta.lengthSqr() == 0.0) return false;
        Entry entry = handlerFor(entity);
        if (entry != null) {
            try {
                entry.handler.apply(entity, worldDelta);
                return true;
            } catch (RuntimeException e) {
                drop(entry, e);
            }
        }
        Gravity.setWorldVelocity(entity, Gravity.getWorldVelocity(entity).add(worldDelta));
        entity.hasImpulse = true;
        return false;
    }

    /** Whether another mod scripts this entity's motion (its velocity changes must go through {@link #add}). */
    public static boolean scripted(Entity entity) {
        return handlerFor(entity) != null;
    }

    @Nullable
    private static Entry handlerFor(Entity entity) {
        for (Entry entry : entries) {
            try {
                if (entry.handler.handles(entity)) return entry;
            } catch (RuntimeException e) {
                drop(entry, e);
            }
        }
        return null;
    }

    private static void drop(Entry entry, RuntimeException e) {
        Camafy.LOGGER.error("Impulse handler {} failed and was removed", entry.owner, e);
        unregister(entry.owner);
    }
}
