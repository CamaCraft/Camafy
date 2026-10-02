package net.camacraft.camafy.physics;

import com.google.common.collect.MapMaker;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Map;

/**
 * Who owns which part of an entity's physics — the contract that keeps Camawama's movement mods
 * from fighting each other in one pack.
 *
 * <p>Two kinds of claim:
 * <ul>
 *   <li><b>Standing claims</b> ({@link #register}): a function a mod registers once, e.g. MKW
 *   Mobility claims every kart, its hazards and its seated drivers.</li>
 *   <li><b>Timed claims</b> ({@link #claim}): "I own this entity's MOTION for the next 3 ticks",
 *   e.g. WallJump while a player clings, Grapple Unbound while a player is on a rope, Space Events on
 *   the entities a meteor just threw. Re-claim each tick while it applies; it lapses on its own.</li>
 * </ul>
 * Consumers (Full Stop, and movement mods deciding whether to yield) ask {@link #claims},
 * {@link #claimed} or {@link #claimedByOther}. Everything fails open: with nothing registered every
 * query is a cheap "no claims", and a claim function that throws is switched off and logged once.
 *
 * <p>{@link #markDiscontinuity} is for mods that move an entity in a way that must not read as
 * real velocity (a gravity flip that repositions a mob, a snap onto a rail): physics consumers
 * reset their velocity history for it instead of billing an impact.
 *
 * <p>Entities are keyed by identity (never {@code equals}, which compares network ids and would mix
 * the client and server copies of an entity in singleplayer). Thread-safe.
 */
public final class PhysicsOwnership {
    private static final Entry[] NONE = new Entry[0];
    private static volatile Entry[] entries = NONE;
    private static final Map<Entity, Timed[]> TIMED = new MapMaker().weakKeys().makeMap();
    private static final Map<Entity, Long> DISCONTINUITIES = new MapMaker().weakKeys().makeMap();

    private PhysicsOwnership() {}

    // ------------------------------------------------------------------ registration

    /** Registers (or replaces, for the same id) a standing claim. */
    public static synchronized void register(ResourceLocation owner, PhysicsClaim claim) {
        Entry[] current = entries;
        for (int i = 0; i < current.length; i++) {
            if (current[i].owner.equals(owner)) {
                Entry[] next = current.clone();
                next[i] = new Entry(owner, claim);
                entries = next;
                return;
            }
        }
        Entry[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = new Entry(owner, claim);
        entries = next;
    }

    public static synchronized void unregister(ResourceLocation owner) {
        entries = Arrays.stream(entries).filter(e -> !e.owner.equals(owner)).toArray(Entry[]::new);
    }

    /**
     * Claims {@code aspectBits} of {@code entity} for {@code ticks} game ticks (of the entity's own
     * level), replacing this owner's previous timed claim on it.
     */
    public static void claim(Entity entity, ResourceLocation owner, int aspectBits, int ticks) {
        if (entity == null || aspectBits == 0 || ticks <= 0) return;
        long until = entity.level().getGameTime() + ticks;
        TIMED.compute(entity, (e, old) -> {
            if (old == null) return new Timed[]{new Timed(owner, aspectBits, until)};
            for (int i = 0; i < old.length; i++) {
                if (old[i].owner.equals(owner)) {
                    Timed[] next = old.clone();
                    next[i] = new Timed(owner, aspectBits, until);
                    return next;
                }
            }
            Timed[] next = Arrays.copyOf(old, old.length + 1);
            next[old.length] = new Timed(owner, aspectBits, until);
            return next;
        });
    }

    /** Drops {@code owner}'s timed claim on {@code entity}, if any. */
    public static void release(Entity entity, ResourceLocation owner) {
        if (entity == null) return;
        TIMED.computeIfPresent(entity, (e, old) -> {
            Timed[] next = Arrays.stream(old).filter(t -> !t.owner.equals(owner)).toArray(Timed[]::new);
            return next.length == 0 ? null : next;
        });
    }

    // ------------------------------------------------------------------ queries

    /** True if anything could claim anything (a fast path for per-entity loops). */
    public static boolean any() {
        return entries.length > 0 || !TIMED.isEmpty();
    }

    /** Every aspect some mod owns for {@code entity} right now, as a bit mask. */
    public static int claims(Entity entity) {
        return claims(entity, null);
    }

    /** The aspects owned by any mod other than {@code self} (to decide whether to yield). */
    public static int claimsExcept(Entity entity, ResourceLocation self) {
        return claims(entity, self);
    }

    public static boolean claimed(Entity entity, PhysicsAspect aspect) {
        return aspect.in(claims(entity, null));
    }

    /** Whether a mod other than {@code self} owns {@code aspect} of {@code entity}. */
    public static boolean claimedByOther(Entity entity, PhysicsAspect aspect, ResourceLocation self) {
        return aspect.in(claims(entity, self));
    }

    /**
     * Whether ONE mod other than {@code self} claims every aspect of {@code entity} by itself, standing or timed: it
     * holds the body outright (Physgun Unbound's beam, an MKW race, a timed all-aspect claim). Claims of several owners
     * that only add up to every aspect are not a hold: MKW drives a free-roam kart (six aspects) and excuses its launch
     * arcs from Full Stop's impacts under a second owner, and the kart must go on riding the ship it is on (0.1.23).
     */
    public static boolean heldOutrightByOther(Entity entity, @Nullable ResourceLocation self) {
        if (entity == null) return false;
        for (Entry entry : entries) {
            if (self != null && entry.owner.equals(self)) continue;
            if ((entry.ask(entity) & PhysicsAspect.ALL) == PhysicsAspect.ALL) return true;
        }
        if (!TIMED.isEmpty()) {
            Timed[] timed = TIMED.get(entity);
            if (timed != null) {
                long now = entity.level().getGameTime();
                for (Timed t : timed) {
                    if (t.until <= now || (self != null && t.owner.equals(self))) continue;
                    if ((t.bits & PhysicsAspect.ALL) == PhysicsAspect.ALL) return true;
                }
            }
        }
        return false;
    }

    /** Whether either entity is claimed for {@code aspect} (e.g. CONTACT between two bodies). */
    public static boolean claimedEither(Entity a, Entity b, PhysicsAspect aspect) {
        return claimed(a, aspect) || claimed(b, aspect);
    }

    /** The first owner of {@code aspect} for {@code entity}, for logs and debugging only. */
    public static @Nullable ResourceLocation ownerOf(Entity entity, PhysicsAspect aspect) {
        if (entity == null) return null;
        for (Entry entry : entries) {
            if (aspect.in(entry.ask(entity))) return entry.owner;
        }
        Timed[] timed = TIMED.get(entity);
        if (timed != null) {
            long now = entity.level().getGameTime();
            for (Timed t : timed) {
                if (t.until > now && aspect.in(t.bits)) return t.owner;
            }
        }
        return null;
    }

    private static int claims(Entity entity, @Nullable ResourceLocation except) {
        if (entity == null) return 0;
        int mask = 0;
        for (Entry entry : entries) {
            if (except != null && entry.owner.equals(except)) continue;
            mask |= entry.ask(entity);
        }
        if (!TIMED.isEmpty()) {
            Timed[] timed = TIMED.get(entity);
            if (timed != null) {
                long now = entity.level().getGameTime();
                boolean expired = false;
                for (Timed t : timed) {
                    if (t.until <= now) {
                        expired = true;
                        continue;
                    }
                    if (except != null && t.owner.equals(except)) continue;
                    mask |= t.bits;
                }
                if (expired) prune(entity, now);
            }
        }
        return mask & PhysicsAspect.ALL;
    }

    private static void prune(Entity entity, long now) {
        TIMED.computeIfPresent(entity, (e, old) -> {
            Timed[] next = Arrays.stream(old).filter(t -> t.until > now).toArray(Timed[]::new);
            return next.length == 0 ? null : next;
        });
    }

    // ------------------------------------------------------------------ discontinuities

    /**
     * Says {@code entity} was just moved in a way that isn't real velocity. Physics consumers
     * compare {@link #lastDiscontinuity} with the last tick they processed and reset their history.
     */
    public static void markDiscontinuity(Entity entity) {
        if (entity != null) DISCONTINUITIES.put(entity, entity.level().getGameTime());
    }

    /** The game time of the last {@link #markDiscontinuity} for {@code entity}, or {@link Long#MIN_VALUE}. */
    public static long lastDiscontinuity(Entity entity) {
        if (entity == null) return Long.MIN_VALUE;
        Long at = DISCONTINUITIES.get(entity);
        return at == null ? Long.MIN_VALUE : at;
    }

    // ------------------------------------------------------------------ internals

    private record Timed(ResourceLocation owner, int bits, long until) {}

    private static final class Entry {
        final ResourceLocation owner;
        final PhysicsClaim claim;
        volatile boolean broken;

        Entry(ResourceLocation owner, PhysicsClaim claim) {
            this.owner = owner;
            this.claim = claim;
        }

        int ask(Entity entity) {
            if (broken) return 0;
            try {
                return claim.claims(entity);
            } catch (Throwable t) {
                broken = true;
                LogOnce.error(Camafy.LOGGER, "camafy-physics-claim-" + owner,
                        "Physics claim '{}' threw and is disabled for this session", owner, t);
                return 0;
            }
        }
    }
}
