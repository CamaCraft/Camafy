package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.text.Fmt;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Valkyrien Skies ship collisions as VS's physics engine reports them, ship against terrain and
 * ship against ship, for every mod through <b>one</b> set of VS listeners. Ships hitting
 * entities are not among them: VS settles those on the game thread without an event, so scan
 * for them with {@link ShipRef#contacts}.
 *
 * <pre>{@code
 * // setup, and again whenever the threshold changes (config reload)
 * ShipCollisions.subscribe(MyMod.id("ship_impacts"), 8.0);
 *
 * // server thread, while ticking a level
 * for (ShipCollision hit : ShipCollisions.thisTick(level)) {
 *     if (!hit.isTerrain() || hit.ship().isStatic()) continue;
 *     for (ShipCollision.Contact c : hit.contacts()) {
 *         if (c.approachMps() < 8.0) break;              // fastest first; others may subscribe lower
 *         BlockPos struck = BlockPos.containing(c.point().subtract(c.normal().scale(0.3)));
 *         ...
 *     }
 * }
 * }</pre>
 *
 * <p><b>What a tick holds.</b> VS steps physics several times per game tick on its own thread
 * and fires an event per touching pair per step. Camafy copies the numbers out at once, and when
 * each server tick starts merges them per pair: one {@link ShipCollision} per ship and pair,
 * {@code started} if any contact began, at most 8 contacts, fastest first (a point within 0.25 m
 * of a faster one, usually the same point one physics step later, is left out). The lists last
 * until the next server tick starts, so they cover the physics run since the previous one began.
 *
 * <p><b>Filtering.</b> Resting ships touch every physics step, so contacts meeting slower than
 * the lowest subscriber's threshold are dropped on the physics thread, before anything is
 * allocated. Contacts that start a collision are always kept, so a first touch is reported at any
 * speed (and even if VS's velocities turn out to be measured after the solver). Filter by your
 * own threshold as well: another mod may have subscribed with a lower one. At most 4096 events
 * are queued per tick; more are dropped and that is logged once.
 *
 * <p><b>What VS does and doesn't say</b> (VS 2.4.11, core api 1.1.0; the events are VS beta API).
 * <ul>
 *   <li><em>Checked in VS's bytecode:</em> the events fire on VS's physics thread straight after
 *   each step; start/persist/end is decided per contact point; the numbers pass from the native
 *   engine to the event untouched. <em>VS's documentation:</em> separation is negative when the
 *   surfaces overlap, and the velocity is body A's velocity at the point minus body B's, from
 *   which {@code approachMps} is taken along the normal.</li>
 *   <li><em>Terrain:</em> each dimension's terrain is one body with an id of its own, which the
 *   public API can't name. An id that isn't a ship of the event's dimension is therefore taken
 *   as terrain. That also covers VS physics entities (non-ship bodies) and a ship deleted within
 *   the tick; a ship that exists but isn't loaded is left out rather than called terrain.</li>
 *   <li><em>Inferred, verify in dev:</em> points are in world space. Physics runs in world
 *   coordinates (VS takes ship poses straight from its bodies) and nothing converts the points
 *   on the way out.</li>
 *   <li><em>Not knowable from VS's code:</em> which body the normal points toward. The native
 *   engine decides, and it has three backends (VS's own, PhysX, Jolt) whose own conventions
 *   differ. Camafy learns it from the collisions themselves (a normal points roughly from one
 *   body's centre of mass toward the other's) and logs the result once per server;
 *   {@code -Dcamafy.vsCollisionNormal=towardA} or {@code towardB} fixes it instead.</li>
 *   <li><em>Not knowable from VS's code, verify in dev:</em> whether the velocity is measured
 *   before or after the solver resolves the contact. If after, a hard hit shows a small
 *   {@code approachMps}; use the ship's velocity from the tick before as well.</li>
 * </ul>
 * {@code -Dcamafy.debugCollisions=true} logs every collision published, with a check for each of
 * the last three points: how far the point lies outside the ship's bounds (about 0 if points are
 * in world space; a shipyard point would be millions of blocks off), the normal (under a ship
 * that landed flat it should be about 0,1,0), and the ship's own speed into the contact now next
 * to {@code approachMps} (right after a ship slams into a wall: a large approach against a speed
 * near 0 means VS measures before its solver; both near 0, after).
 *
 * <p>Server side only; {@link #thisTick} on the server thread. Without VS, or once a failure has
 * switched collisions off (logged once), subscribing does nothing and every list is empty.
 */
public final class ShipCollisions {
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugCollisions");

    /** Subscribers and their thresholds; guarded by the class lock, like the two flags below. */
    private static final Map<ResourceLocation, Double> SUBSCRIBERS = new HashMap<>();
    /** VS is ready for listeners (common setup ran); subscriptions made earlier wait for it. */
    private static boolean setupDone;
    private static boolean listening;
    /** The lowest threshold while there is something to drain, else NaN. */
    private static volatile double minApproach = Double.NaN;
    /** The current tick's collisions per level; replaced, never changed, by the server thread. */
    private static volatile Map<ServerLevel, List<ShipCollision>> current = Map.of();

    private ShipCollisions() {}

    /** Whether ship collisions work in this session (VS present, nothing has failed). */
    public static boolean available() {
        VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b == null) return false;
        try {
            return b.collisionFailure() == null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.COLLISIONS, t);
            return false;
        }
    }

    /**
     * Asks for collisions under {@code key}, reporting contacts that meet at
     * {@code minApproachMps} or faster (0 or less: every contact, resting ones included, which is
     * rarely wanted). Calling it again with the same key replaces the threshold. The first
     * subscription is what makes Camafy listen to VS at all.
     *
     * @param key owner of the subscription, e.g. {@code fullstop:ship_collisions}
     */
    public static synchronized void subscribe(ResourceLocation key, double minApproachMps) {
        Objects.requireNonNull(key, "key");
        if (Double.isNaN(minApproachMps)) throw new IllegalArgumentException("minApproachMps is NaN");
        SUBSCRIBERS.put(key, Math.max(0.0, minApproachMps));
        refresh();
    }

    /** Withdraws {@code key}'s subscription. With none left, nothing is collected any more. */
    public static synchronized void unsubscribe(ResourceLocation key) {
        Objects.requireNonNull(key, "key");
        if (SUBSCRIBERS.remove(key) != null) refresh();
    }

    /**
     * This tick's collisions in {@code level} (see the class notes for what a tick holds), one
     * record per ship and pair. Unmodifiable; empty without VS or subscribers.
     */
    public static List<ShipCollision> thisTick(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        List<ShipCollision> list = current.get(level);
        return list != null ? list : List.of();
    }

    // ---- wiring (CamafyVs) ---------------------------------------------------------------------

    /** Common setup: VS's API is ready, so subscriptions made before now can start listening. */
    static synchronized void setup() {
        setupDone = true;
        if (!SUBSCRIBERS.isEmpty()) refresh();
    }

    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Map<ServerLevel, List<ShipCollision>> next = Map.of();
        double min = minApproach;
        if (!Double.isNaN(min)) {
            VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
            if (b != null) {
                try {
                    Throwable failure = b.collisionFailure();
                    if (failure != null) {
                        disable(b, failure);
                    } else {
                        next = b.drainCollisions(event.getServer(), min);
                    }
                } catch (Throwable t) {
                    disable(b, t);
                }
            }
        }
        if (next != current) current = next;
        if (DEBUG && !next.isEmpty()) debugLog(event.getServer().getTickCount(), next);
    }

    /** A new server (or none): nothing queued by the old one may leak into it. */
    static void onServerAboutToStart(ServerAboutToStartEvent event) {
        reset();
    }

    static void onServerStopped(ServerStoppedEvent event) {
        reset();
    }

    // ---- internals -----------------------------------------------------------------------------

    /** Applies the subscriber set: listens on first need, moves the filter. Holds the class lock. */
    private static void refresh() {
        boolean wanted = !SUBSCRIBERS.isEmpty();
        double min = Double.POSITIVE_INFINITY;
        for (double m : SUBSCRIBERS.values()) min = Math.min(min, m);
        VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b != null) {
            try {
                if (wanted && setupDone && !listening) {
                    b.listenForCollisions();
                    listening = true;
                    Camafy.LOGGER.info("Camafy: listening to Valkyrien Skies ship collisions");
                }
                b.setCollisionFilter(wanted && listening ? min : Double.NaN);
                if (!wanted) b.clearCollisions(false);
            } catch (Throwable t) {
                VsSupport.fail(VsSupport.COLLISIONS, t);
            }
        }
        boolean live = wanted && listening && VsSupport.ready(VsSupport.COLLISIONS) != null;
        minApproach = live ? min : Double.NaN;
    }

    /** Switches collisions off after a failure: listeners idle, queue emptied, logged once. */
    private static void disable(VsBackend b, Throwable cause) {
        minApproach = Double.NaN;
        try {
            b.setCollisionFilter(Double.NaN);
            b.clearCollisions(false);
        } catch (Throwable ignored) {
            // already failing; the guard below reports the cause that matters
        }
        VsSupport.fail(VsSupport.COLLISIONS, cause);
    }

    private static void reset() {
        current = Map.of();
        VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b == null) return;
        try {
            b.clearCollisions(true);
        } catch (Throwable t) {
            disable(b, t);
        }
    }

    private static void debugLog(int tick, Map<ServerLevel, List<ShipCollision>> byLevel) {
        byLevel.forEach((level, hits) -> {
            for (ShipCollision hit : hits) {
                ShipCollision.Contact c = hit.contacts().get(0);
                Vec3 v = hit.ship().velocityAt(c.point());
                AABB bounds = hit.ship().worldAabb();
                ShipRef other = hit.other();
                Camafy.LOGGER.info("[camafy.debugCollisions] tick {} {}: ship {} hit {}{}, {} contact(s); fastest at {} "
                                + "normal {} approach {} m/s separation {} m | ship's speed into it now {} m/s | "
                                + "point {} m outside the ship's bounds",
                        tick, level.dimension().location(), hit.ship().id(), other == null ? "terrain" : "ship " + other.id(),
                        hit.started() ? " (started)" : "", hit.contacts().size(), Fmt.vec(c.point()), Fmt.vec(c.normal()),
                        Fmt.num(c.approachMps(), 2), Fmt.num(c.separation(), 3),
                        v == null ? "?" : Fmt.num(-v.dot(c.normal()), 2),
                        bounds == null ? "?" : Fmt.num(outside(bounds, c.point()), 2));
            }
        });
    }

    private static double outside(AABB box, Vec3 p) {
        double dx = Math.max(0.0, Math.max(box.minX - p.x, p.x - box.maxX));
        double dy = Math.max(0.0, Math.max(box.minY - p.y, p.y - box.maxY));
        double dz = Math.max(0.0, Math.max(box.minZ - p.z, p.z - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
