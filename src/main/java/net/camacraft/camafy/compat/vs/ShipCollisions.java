package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.text.Fmt;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Valkyrien Skies ship collisions, ship against terrain and ship against ship, for every mod
 * through <b>one</b> source per server. Ships hitting entities are not among them: VS settles
 * those on the game thread without an event, so scan for them with {@link ShipRef#contacts}.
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
 * <h2>Where the collisions come from ({@link #source()})</h2>
 * VS 2.4.11 has three physics backends, chosen by {@code physicsBackend} in
 * {@code <world>/serverconfig/valkyrienskies/vs-core-server.toml}:
 * <ul>
 *   <li>{@code KRUNCH_PHYSX} and {@code KRUNCH_JOLT} fire VS's collision events:
 *   {@link Source#NATIVE}.</li>
 *   <li>{@code KRUNCH_CLASSIC}, VS's <b>default</b>, fires none at all (measured: 0 events while
 *   ships landed and bounced). Camafy then detects the collisions itself: {@link Source#FALLBACK}.</li>
 * </ul>
 * The backend is read from VS when the server starts (and every 10 s after;
 * {@code -Dcamafy.vsPhysicsBackend=KRUNCH_CLASSIC|KRUNCH_PHYSX|KRUNCH_JOLT|unknown} overrides it);
 * which source is used is logged once per server. If the backend can't be read, the fallback runs
 * until VS fires its first collision event, and from then on only VS's events are used on that
 * server (the same goes for any backend that turns out to fire events). The two never both
 * report, and VS's records of ships the fallback reported in the last 3 ticks before the handover
 * are dropped, so no crash is reported twice. {@code -Dcamafy.collisionFallback=}
 * {@code auto} (the default, as described), {@code off} (VS's events only), {@code force} (the
 * fallback only, even on PhysX or Jolt) or {@code shadow} (VS's events are published, and the
 * fallback runs beside them and logs what it would have reported, to compare the two).
 *
 * <h2>What a tick holds</h2>
 * One {@link ShipCollision} per ship and pair, {@code started} if any contact began, at most 8
 * contacts, fastest first (a point within 0.25 m of a faster one is left out). Gathered when each
 * server tick starts, so they cover the physics VS ran since the previous tick began, and they
 * last until the next server tick starts. A ship-to-ship hit comes twice, once from each side.
 *
 * <p><b>Native (PhysX, Jolt).</b> VS steps physics several times per game tick on its own thread
 * and fires an event per touching pair per step, with start/persist decided per contact point;
 * Camafy copies the numbers out at once and merges them per pair. Resting ships touch every step,
 * so contacts meeting slower than the lowest subscriber's threshold are dropped on the physics
 * thread; contacts that start a collision are always kept, at any speed. At most 4096 events are
 * queued per tick; more are dropped and that is logged once.
 *
 * <p><b>Fallback (KRUNCH_CLASSIC).</b> Runs only while someone subscribes. Every tick it compares
 * each loaded, non-static ship's motion with the previous physics frame; a ship that suddenly lost
 * speed beyond what gravity explains (at least 0.5 m/s, or half the lowest subscriber threshold if
 * that is more) has its surface hull blocks probed for solid terrain, or another loaded ship's
 * blocks, just ahead of each block along the way it was moving. Each hit is a contact: on the
 * struck face, normal from what was struck toward the ship, approach the hull's speed into the
 * face in the previous frame, always {@code started}. See {@code impl.CollisionFallback} for the
 * details and budgets.
 *
 * <h2>Measured conventions</h2>
 * From real VS 2.4.11 ships crashed into terrain in game tests (Full Stop's
 * {@code ShipCollisionTests}, run on every backend):
 * <table>
 *   <caption>Contacts by source</caption>
 *   <tr><th></th><th>PhysX</th><th>Jolt</th><th>Fallback (classic)</th></tr>
 *   <tr><td>points</td><td colspan="3">world space, 0 to 0.3 m outside the ship's world bounds</td></tr>
 *   <tr><td>normal (as published)</td><td colspan="3">from the terrain / other ship toward the ship:
 *   (0,1,0) under a ship that landed, (-1,0,0) for a ship rammed into a wall facing -x</td></tr>
 *   <tr><td>VS's raw normal</td><td>toward body A (the ship)</td><td>toward body A (the terrain)</td><td>-</td></tr>
 *   <tr><td>{@code approachMps} of a hard hit</td><td><b>after</b> the solver: a 11.8 m/s ram reads
 *   -3.4 (the rebound)</td><td>before the solver: 11.66</td><td>before: the hull's speed in the
 *   previous frame</td></tr>
 *   <tr><td>points per hit</td><td>about 5</td><td>1</td><td>up to 8, one per hull block</td></tr>
 *   <tr><td>resting / sliding ship</td><td colspan="2">persist contacts, filtered by threshold;
 *   occasional slow starts</td><td>nothing</td></tr>
 * </table>
 * So for a contact that just started, judge the hit by the larger of {@code approachMps} and the
 * ship's own speed into the contact the tick before; for a continuing one by {@code approachMps}
 * alone, so a resting or sliding hull can't grind itself away. Filter by your own threshold as
 * well: another mod may have subscribed with a lower one.
 *
 * <p><b>Fallback limits.</b> It sees a collision only as a change between two physics frames: a
 * hit that barely slows the ship (a glancing scrape, a heavy ship nudging a light obstacle) goes
 * unreported, and a hull pressed or resting against terrain reports nothing at all (no persist
 * contacts). One probe line per hull block: terrain touching only a block's edge beside the line
 * is missed. Leaves never collide (VS's own data makes them pass-through). VS physics entities
 * aren't seen. The approach is the previous frame's velocity; if VS took two frames to stop a ship,
 * the second frame gives a second, slower record. Contacts slower than the lowest subscriber
 * threshold are never reported (VS's own events report starts at any speed).
 *
 * <h2>Normals of VS's events</h2>
 * VS doesn't document which body the normal points toward; its native engine decides. Measured on
 * PhysX and Jolt: toward body A, for terrain and ship-to-ship contacts. Camafy assumes that, keeps
 * checking it against the bodies' centres of mass, and switches (logged) if 9 in 10 of the first
 * 200 clear contacts disagree. {@code -Dcamafy.vsCollisionNormal=towardA} or {@code towardB} fixes
 * it instead. An id in an event that isn't a ship of the event's dimension is taken as terrain
 * (VS physics entities and a ship deleted within the tick included); a ship that exists but isn't
 * loaded is left out.
 *
 * <p>{@code -Dcamafy.debugCollisions=true} logs every collision published (with its source), with
 * a check of its fastest point: how far it lies outside the ship's bounds, the normal, and the
 * ship's own speed into the contact now next to {@code approachMps}; plus each fallback probe and,
 * every 200 ticks, the fallback's counters and cost.
 *
 * <p>Server side only; {@link #thisTick} on the server thread. Without VS, or once failures have
 * switched both sources off (logged once each), subscribing does nothing and every list is empty.
 */
public final class ShipCollisions {
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugCollisions");
    private static final Mode MODE = Mode.read();
    /**
     * {@code -Dcamafy.vsPhysicsBackend=KRUNCH_CLASSIC|KRUNCH_PHYSX|KRUNCH_JOLT|unknown}: what
     * Camafy takes VS's backend to be, instead of reading it (should a VS update hide it).
     */
    private static final String BACKEND_OVERRIDE = System.getProperty("camafy.vsPhysicsBackend", "").trim();
    /** How often (ticks) VS's physics backend is read again. */
    private static final int BACKEND_CHECK_TICKS = 200;
    /** Debug: fallback counters are logged every this many ticks it ran. */
    private static final int STATS_TICKS = 200;
    /**
     * After the fallback hands over to VS's events, their records of ships the fallback reported
     * within this many ticks are dropped: the same crash, heard twice.
     */
    private static final int HANDOVER_TICKS = 3;

    /** Where a server's ship collisions come from. */
    public enum Source {
        /** VS's own collision events (its PhysX and Jolt backends). */
        NATIVE,
        /** Camafy's fallback, for VS's default KRUNCH_CLASSIC backend, which fires no events. */
        FALLBACK,
        /** None: VS is absent, both sources have failed, or no server is running. */
        NONE
    }

    /** {@code -Dcamafy.collisionFallback}. */
    private enum Mode {
        AUTO, OFF, FORCE, SHADOW;

        static Mode read() {
            String value = System.getProperty("camafy.collisionFallback", "").trim();
            if (value.isEmpty()) return AUTO;
            for (Mode mode : values()) {
                if (mode.name().equalsIgnoreCase(value)) return mode;
            }
            Camafy.LOGGER.warn("Camafy: ignoring -Dcamafy.collisionFallback={} (expected auto, off, force or shadow)", value);
            return AUTO;
        }
    }

    /** Subscribers and their thresholds; guarded by the class lock, like the two flags below. */
    private static final Map<ResourceLocation, Double> SUBSCRIBERS = new HashMap<>();
    /** VS is ready for listeners (common setup ran); subscriptions made earlier wait for it. */
    private static boolean setupDone;
    private static boolean listening;
    /** VS's events: the lowest threshold while there is something to drain, else NaN. */
    private static volatile double minApproach = Double.NaN;
    /** The lowest threshold while anyone subscribes (after setup), else NaN. */
    private static volatile double wantedMin = Double.NaN;
    /** The current tick's collisions per level; replaced, never changed, by the server thread. */
    private static volatile Map<ServerLevel, List<ShipCollision>> current = Map.of();
    private static volatile Source source = Source.NONE;

    // One server's choice of source; server thread only.
    @Nullable
    private static String backend;
    private static boolean backendRead;
    private static int nextBackendCheck;
    private static boolean nativeSeen;
    @Nullable
    private static Source announced;
    private static int handedOverAt = -1;
    /** Ship id to the tick the fallback last reported it (only until VS's events are seen). */
    private static final Long2IntOpenHashMap FALLBACK_REPORTED = new Long2IntOpenHashMap();
    private static int fallbackTicks;

    private ShipCollisions() {}

    /** Whether ship collisions work in this session (VS present, not every source has failed). */
    public static boolean available() {
        return VsSupport.loaded() && (nativeWorks() || VsSupport.ready(VsSupport.COLLISION_FALLBACK) != null);
    }

    /**
     * Where this server's collisions come from (see the class notes): decided at the start of
     * every server tick, {@link Source#NONE} before the first one and without a server.
     */
    public static Source source() {
        return source;
    }

    /**
     * Asks for collisions under {@code key}, reporting contacts that meet at
     * {@code minApproachMps} or faster (0 or less: every contact, resting ones included, which is
     * rarely wanted). Calling it again with the same key replaces the threshold. The first
     * subscription is what makes Camafy listen to VS (or run its fallback) at all.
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
        refresh();
    }

    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        MinecraftServer server = event.getServer();
        if (!net.camacraft.camafy.tick.TickRates.of(server).runsNormally()) return; // frozen (/tick): ships don't move
        int tick = server.getTickCount();
        Source src = choose(server, tick);
        Map<ServerLevel, List<ShipCollision>> next = Map.of();
        double min = wantedMin;
        if (!Double.isNaN(min)) {
            announce(src);
            // always drained, so nothing waits in the queue while another source is in use
            Map<ServerLevel, List<ShipCollision>> heard = drainNative(server);
            if (src == Source.FALLBACK && !heard.isEmpty() && handOver(tick)) {
                // VS's first events arrived after this tick's check: use them now rather than lose them
                src = source = Source.NATIVE;
            }
            if (src == Source.NATIVE) {
                next = handedOverAt >= 0 && tick - handedOverAt <= HANDOVER_TICKS ? withoutRecentFallback(heard, tick) : heard;
                if (MODE == Mode.SHADOW) {
                    Map<ServerLevel, List<ShipCollision>> shadow = fallback(server, min);
                    if (!shadow.isEmpty()) debugLog(tick, shadow, "fallback (shadow, not published)");
                }
            } else if (src == Source.FALLBACK) {
                next = fallback(server, min);
                if (!nativeSeen) remember(next, tick);
            }
        }
        if (next != current) current = next;
        if (DEBUG && !next.isEmpty()) debugLog(tick, next, src == Source.FALLBACK ? "fallback" : "native");
    }

    /** A new server (or none): nothing queued or remembered from the old one may leak into it. */
    static void onServerAboutToStart(ServerAboutToStartEvent event) {
        reset();
    }

    static void onServerStopped(ServerStoppedEvent event) {
        if (DEBUG && fallbackTicks > 0) {
            VsBackend b = VsSupport.ready(VsSupport.COLLISION_FALLBACK);
            if (b != null) {
                try {
                    Camafy.LOGGER.info("[camafy.debugCollisions] fallback over the last {} ticks: {}", fallbackTicks,
                            b.fallbackStats());
                } catch (Throwable ignored) {
                    // debug output only
                }
            }
        }
        reset();
    }

    // ---- choosing the source -------------------------------------------------------------------

    private static Source choose(MinecraftServer server, int tick) {
        VsBackend b = VsSupport.ready(VsSupport.COLLISION_FALLBACK);
        if (b == null) b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b == null) return source = Source.NONE;
        boolean nativeOk = nativeWorks();
        boolean fallbackOk = VsSupport.ready(VsSupport.COLLISION_FALLBACK) != null;

        if (tick >= nextBackendCheck || !backendRead) {
            nextBackendCheck = tick + BACKEND_CHECK_TICKS;
            String name;
            if (!BACKEND_OVERRIDE.isEmpty()) {
                name = BACKEND_OVERRIDE.equalsIgnoreCase("unknown") ? null : BACKEND_OVERRIDE.toUpperCase(Locale.ROOT);
            } else {
                try {
                    name = b.physicsBackend(server);
                } catch (Throwable t) {
                    name = null; // reflective and self-guarding; unknown is a valid answer
                }
            }
            if (backendRead && !Objects.equals(name, backend)) {
                Camafy.LOGGER.info("Camafy: Valkyrien Skies' physics backend is now {}", describe(name));
                announced = null;
            }
            backend = name;
            backendRead = true;
        }
        if (!nativeSeen && nativeOk && listening && b.collisionEventsSeen() > 0) handOver(tick);

        Source s = switch (MODE) {
            case OFF -> nativeOk ? Source.NATIVE : Source.NONE;
            case FORCE -> fallbackOk ? Source.FALLBACK : Source.NONE;
            default -> {
                if (nativeSeen || reportsNatively(backend)) {
                    yield nativeOk ? Source.NATIVE : fallbackOk ? Source.FALLBACK : Source.NONE;
                }
                // KRUNCH_CLASSIC, or a backend Camafy can't read or doesn't know
                yield fallbackOk ? Source.FALLBACK : Source.NONE;
            }
        };
        return source = s;
    }

    /**
     * VS reported a collision itself: from now on only its events are used on this server. True
     * when that ends the fallback's turn (automatic mode, where the fallback was the source).
     */
    private static boolean handOver(int tick) {
        if (nativeSeen) return false;
        nativeSeen = true;
        if (MODE != Mode.AUTO && MODE != Mode.SHADOW) return false;
        if (source != Source.FALLBACK) return false;
        handedOverAt = tick;
        Camafy.LOGGER.info("Camafy: Valkyrien Skies reported a ship collision itself (physics backend {}); "
                + "Camafy's collision fallback is off for the rest of this server", describe(backend));
        return true;
    }

    private static boolean reportsNatively(@Nullable String backend) {
        return "KRUNCH_PHYSX".equals(backend) || "KRUNCH_JOLT".equals(backend);
    }

    private static boolean nativeWorks() {
        VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b == null) return false;
        try {
            return b.collisionFailure() == null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.COLLISIONS, t);
            return false;
        }
    }

    /** Logs the source once per server (and again if it changes), while someone subscribes. */
    private static void announce(Source src) {
        if (src == announced) return;
        announced = src;
        switch (src) {
            case NATIVE -> Camafy.LOGGER.info("Camafy: ship collisions come from Valkyrien Skies' collision events "
                    + "(physics backend {})", describe(backend));
            case FALLBACK -> {
                if (MODE == Mode.FORCE) {
                    Camafy.LOGGER.info("Camafy: ship collisions come from Camafy's fallback (-Dcamafy.collisionFallback=force; "
                            + "physics backend {})", describe(backend));
                } else if (backend == null || !backend.startsWith("KRUNCH_CLASSIC")) {
                    Camafy.LOGGER.info("Camafy: Valkyrien Skies' physics backend is {}; Camafy's collision fallback reports "
                            + "ship collisions until VS reports one itself", describe(backend));
                } else {
                    Camafy.LOGGER.info("Camafy: Valkyrien Skies runs KRUNCH_CLASSIC, which reports no ship collisions; "
                            + "Camafy's collision fallback detects them instead (KRUNCH_PHYSX or KRUNCH_JOLT report them natively)");
                }
            }
            case NONE -> Camafy.LOGGER.warn("Camafy: ship collisions are unavailable on this server (physics backend {})",
                    describe(backend));
        }
    }

    private static String describe(@Nullable String backend) {
        return backend == null ? "unknown" : backend;
    }

    // ---- the sources ---------------------------------------------------------------------------

    private static Map<ServerLevel, List<ShipCollision>> drainNative(MinecraftServer server) {
        double min = minApproach;
        if (Double.isNaN(min)) return Map.of();
        VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b == null) return Map.of();
        try {
            Throwable failure = b.collisionFailure();
            if (failure != null) {
                disable(b, failure);
                return Map.of();
            }
            return b.drainCollisions(server, min);
        } catch (Throwable t) {
            disable(b, t);
            return Map.of();
        }
    }

    private static Map<ServerLevel, List<ShipCollision>> fallback(MinecraftServer server, double min) {
        VsBackend b = VsSupport.ready(VsSupport.COLLISION_FALLBACK);
        if (b == null) return Map.of();
        try {
            Map<ServerLevel, List<ShipCollision>> found = b.fallbackCollisions(server, min);
            if (DEBUG && ++fallbackTicks >= STATS_TICKS) {
                fallbackTicks = 0;
                Camafy.LOGGER.info("[camafy.debugCollisions] fallback over the last {} ticks: {}", STATS_TICKS, b.fallbackStats());
            }
            return found;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.COLLISION_FALLBACK, t);
            try {
                b.clearFallback();
            } catch (Throwable ignored) {
                // already failing; the guard reported the cause that matters
            }
            return Map.of();
        }
    }

    private static void remember(Map<ServerLevel, List<ShipCollision>> reported, int tick) {
        if (tick % 100 == 0) FALLBACK_REPORTED.values().removeIf(t -> t < tick - 20);
        reported.values().forEach(list -> list.forEach(hit -> FALLBACK_REPORTED.put(hit.ship().id(), tick)));
    }

    /** VS's records, less those of ships the fallback reported just before handing over. */
    private static Map<ServerLevel, List<ShipCollision>> withoutRecentFallback(Map<ServerLevel, List<ShipCollision>> heard,
                                                                              int tick) {
        if (heard.isEmpty() || FALLBACK_REPORTED.isEmpty()) return heard;
        Map<ServerLevel, List<ShipCollision>> out = new HashMap<>();
        heard.forEach((level, list) -> {
            List<ShipCollision> kept = new ArrayList<>(list.size());
            for (ShipCollision hit : list) {
                if (!recentlyByFallback(hit.ship(), tick) && !recentlyByFallback(hit.other(), tick)) kept.add(hit);
            }
            if (!kept.isEmpty()) out.put(level, List.copyOf(kept));
        });
        return Map.copyOf(out);
    }

    private static boolean recentlyByFallback(@Nullable ShipRef ship, int tick) {
        if (ship == null || !FALLBACK_REPORTED.containsKey(ship.id())) return false;
        return FALLBACK_REPORTED.get(ship.id()) >= handedOverAt - HANDOVER_TICKS;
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
        wantedMin = wanted && setupDone && VsSupport.loaded() ? min : Double.NaN;
    }

    /** Switches VS's events off after a failure: listeners idle, queue emptied, logged once. */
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
        source = Source.NONE;
        backend = null;
        backendRead = false;
        nextBackendCheck = 0;
        nativeSeen = false;
        announced = null;
        handedOverAt = -1;
        FALLBACK_REPORTED.clear();
        fallbackTicks = 0;
        VsBackend b = VsSupport.ready(VsSupport.COLLISIONS);
        if (b != null) {
            try {
                b.clearCollisions(true);
            } catch (Throwable t) {
                disable(b, t);
            }
        }
        VsBackend f = VsSupport.ready(VsSupport.COLLISION_FALLBACK);
        if (f != null) {
            try {
                f.clearFallback();
            } catch (Throwable t) {
                VsSupport.fail(VsSupport.COLLISION_FALLBACK, t);
            }
        }
    }

    private static void debugLog(int tick, Map<ServerLevel, List<ShipCollision>> byLevel, String from) {
        byLevel.forEach((level, hits) -> {
            for (ShipCollision hit : hits) {
                ShipCollision.Contact c = hit.contacts().get(0);
                Vec3 v = hit.ship().velocityAt(c.point());
                AABB bounds = hit.ship().worldAabb();
                ShipRef other = hit.other();
                Camafy.LOGGER.info("[camafy.debugCollisions] tick {} {} via {}: ship {} hit {}{}, {} contact(s); fastest at {} "
                                + "normal {} approach {} m/s separation {} m | ship's speed into it now {} m/s | "
                                + "point {} m outside the ship's bounds",
                        tick, level.dimension().location(), from, hit.ship().id(),
                        other == null ? "terrain" : "ship " + other.id(), hit.started() ? " (started)" : "",
                        hit.contacts().size(), Fmt.vec(c.point()), Fmt.vec(c.normal()), Fmt.num(c.approachMps(), 2),
                        Fmt.num(c.separation(), 3), v == null ? "?" : Fmt.num(-v.dot(c.normal()), 2),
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
