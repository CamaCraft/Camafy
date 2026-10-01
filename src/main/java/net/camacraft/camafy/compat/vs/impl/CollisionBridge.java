package net.camacraft.camafy.compat.vs.impl;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipCollision;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.event.RegisteredListener;
import org.valkyrienskies.core.api.events.CollisionEvent;
import org.valkyrienskies.core.api.physics.ContactPoint;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.mod.api.ValkyrienSkies;
import org.valkyrienskies.mod.api.VsApi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * VS's collision events (core api 1.1.0, {@code @VsBeta}), carried from the physics thread to
 * the server thread for the facade's {@code ShipCollisions}, which documents what they mean.
 * Only start and persist events are heard: an ending contact has nothing left to report.
 *
 * <p><b>Physics thread.</b> VS emits the events straight after each physics step and doesn't
 * catch its listeners' exceptions, so nothing may escape here: the first failure is kept for
 * the server thread, which reports it and switches collisions off. Each event's numbers are
 * copied into a flat array at once (VS's objects are never kept). A contact whose speed along
 * the normal is under the subscribers' threshold is skipped before anything is allocated
 * (resting ships touch every step); which way it moves is only known later, so both meeting and
 * parting contacts pass here. Contacts of a start event always pass. The queue holds at most
 * {@link #MAX_QUEUED} events; more are counted and dropped. Every event heard is counted
 * before any filtering ({@link #eventsSeen}): the facade's proof that the backend reports
 * collisions itself.
 *
 * <p><b>Server thread</b> ({@link #drain}). Ids become ships of the event's dimension (an id that
 * isn't one is the dimension's terrain body, see the facade), each normal is turned to point
 * from B toward A ({@link NormalConvention}), the approach speed is taken along it, and
 * contacts are merged per unordered pair, stored with normals toward the pair's lower id.
 */
final class CollisionBridge {
    /**
     * Values per queued contact: point, raw normal, velocity (A's minus B's), separation, speed
     * along the normal, then A's and B's material velocity at the point at the start of the step
     * and of the step before ({@link StepMotion}; NaN where unknown).
     */
    private static final int STRIDE = 23;
    /** Server-thread drains between two prunes of {@link StepMotion}'s records. */
    private static final int PRUNE_DRAINS = 200;
    /** Contacts kept per event, fastest along the normal; voxel hulls can touch in dozens of points. */
    private static final int PER_EVENT = 16;
    /** Events waiting beyond this when the server thread drains are dropped. */
    static final int MAX_QUEUED = 4096;
    /** Contacts per published collision. */
    private static final int PER_COLLISION = 8;
    /** A contact this close (squared m) to a faster one is left out: usually the same point a step later. */
    private static final double MERGE_DISTANCE_SQR = 0.25 * 0.25;

    private static final ConcurrentLinkedQueue<Raw> QUEUE = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger QUEUED = new AtomicInteger();
    private static final AtomicInteger DROPPED = new AtomicInteger();
    /** Every event heard this session, before any filtering: proof that the backend reports collisions. */
    private static final AtomicLong SEEN = new AtomicLong();
    private static final AtomicReference<Throwable> FAILURE = new AtomicReference<>();
    /** The physics-thread filter; NaN while nobody subscribes or after a failure. */
    private static volatile double minApproach = Double.NaN;
    /** Guarded by the class lock. */
    private static boolean listening;
    /** Server thread only. */
    private static int drainsSincePrune;
    /** Server thread only. */
    private static final NormalConvention CONVENTION = new NormalConvention();

    private CollisionBridge() {}

    /** One VS event, copied: {@code count} contacts of {@link #STRIDE} values each. */
    private record Raw(String dimension, long idA, long idB, boolean start, double[] data, int count) {}

    // ---- any thread ------------------------------------------------------------------------------

    /** Registers the listeners once; throws (registering nothing) if VS refuses. */
    static synchronized void listen() {
        if (listening) return;
        VsApi api = ValkyrienSkies.api();
        RegisteredListener start = api.getCollisionStartEvent().on((Consumer<CollisionEvent>) e -> onEvent(e, true));
        try {
            api.getCollisionPersistEvent().on((Consumer<CollisionEvent>) e -> onEvent(e, false));
        } catch (Throwable t) {
            start.unregister();
            throw t;
        }
        listening = true;
    }

    static void filter(double min) {
        minApproach = FAILURE.get() == null ? min : Double.NaN;
        StepMotion.wanted = !Double.isNaN(minApproach);
    }

    @Nullable
    static Throwable failure() {
        return FAILURE.get();
    }

    static void clear(boolean newSession) {
        while (QUEUE.poll() != null) QUEUED.decrementAndGet();
        DROPPED.set(0);
        if (newSession) {
            CONVENTION.reset(); // server lifecycle events: the server thread
            SEEN.set(0);
            StepMotion.clear();
        }
    }

    static long eventsSeen() {
        return SEEN.get();
    }

    // ---- physics thread --------------------------------------------------------------------------

    private static void onEvent(CollisionEvent event, boolean start) {
        SEEN.incrementAndGet();
        try {
            ContactGovernor.mark(event.getShipIdA(), event.getShipIdB());
        } catch (Throwable ignored) {
            // never into VS's physics loop
        }
        double min = minApproach;
        if (Double.isNaN(min)) return;
        try {
            capture(event, start, min);
        } catch (Throwable t) {
            FAILURE.compareAndSet(null, t);
            minApproach = Double.NaN;
            StepMotion.wanted = false;
        }
    }

    private static void capture(CollisionEvent event, boolean start, double min) {
        Collection<ContactPoint> points = event.getContactPoints();
        double[] data = null;
        int count = 0;
        for (ContactPoint point : points) {
            Vector3dc n = point.getNormal();
            Vector3dc v = point.getVelocity();
            double length = Math.sqrt(n.x() * n.x() + n.y() * n.y() + n.z() * n.z());
            if (!(length > 1.0e-6)) continue; // degenerate or NaN
            double speed = Math.abs(v.x() * n.x() + v.y() * n.y() + v.z() * n.z()) / length;
            if (!Double.isFinite(speed) || (!start && speed < min)) continue;
            Vector3dc p = point.getPosition();
            double separation = point.getSeparation();
            if (!Double.isFinite(p.x() + p.y() + p.z() + separation)) continue;
            if (data == null) {
                if (QUEUED.get() >= MAX_QUEUED) { // full: don't allocate for nothing
                    DROPPED.incrementAndGet();
                    return;
                }
                data = new double[Math.max(1, Math.min(PER_EVENT, points.size())) * STRIDE];
            }
            int slot;
            if (count * STRIDE < data.length) {
                slot = count++;
            } else {
                slot = slowest(data, count);
                if (speed <= data[slot * STRIDE + 10]) continue;
            }
            int o = slot * STRIDE;
            data[o] = p.x();
            data[o + 1] = p.y();
            data[o + 2] = p.z();
            data[o + 3] = n.x();
            data[o + 4] = n.y();
            data[o + 5] = n.z();
            data[o + 6] = v.x();
            data[o + 7] = v.y();
            data[o + 8] = v.z();
            data[o + 9] = separation;
            data[o + 10] = speed;
            // what met: both bodies' motion at the start of this step (VS reports after its solver)
            StepMotion.pointVelocities(event.getShipIdA(), p.x(), p.y(), p.z(), data, o + 11);
            StepMotion.pointVelocities(event.getShipIdB(), p.x(), p.y(), p.z(), data, o + 17);
        }
        if (count == 0) return;
        if (QUEUED.incrementAndGet() > MAX_QUEUED) {
            QUEUED.decrementAndGet();
            DROPPED.incrementAndGet();
            return;
        }
        QUEUE.add(new Raw(event.getDimensionId(), event.getShipIdA(), event.getShipIdB(), start, data, count));
    }

    private static int slowest(double[] data, int count) {
        int slowest = 0;
        for (int i = 1; i < count; i++) {
            if (data[i * STRIDE + 10] < data[slowest * STRIDE + 10]) slowest = i;
        }
        return slowest;
    }

    // ---- server thread ---------------------------------------------------------------------------

    /** An event body as the server sees it this tick. */
    private record Body(@Nullable ShipRef ship, double x, double y, double z, boolean gone) {
        /** The dimension's terrain body, or another body that is no ship. */
        static final Body TERRAIN = new Body(null, Double.NaN, Double.NaN, Double.NaN, false);
        /** A ship of this dimension that isn't loaded (any more): its contacts are dropped. */
        static final Body GONE = new Body(null, Double.NaN, Double.NaN, Double.NaN, true);
    }

    private record PairKey(ServerLevel level, long low, long high) {}

    static Map<ServerLevel, List<ShipCollision>> drain(MinecraftServer server, double min) {
        if (++drainsSincePrune >= PRUNE_DRAINS) {
            drainsSincePrune = 0;
            StepMotion.prune();
        }
        int dropped = DROPPED.getAndSet(0);
        if (dropped > 0) {
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:collisions-dropped",
                    "Camafy: Valkyrien Skies reported more than {} ship collision events in one tick; {} were dropped "
                            + "(further drops are not logged)", MAX_QUEUED, dropped);
        }
        if (QUEUE.isEmpty()) return Map.of();
        Map<String, ServerLevel> levels = new HashMap<>();
        for (ServerLevel level : server.getAllLevels()) levels.put(VsTyped.dimensionId(level), level);
        Map<ServerLevel, Long2ObjectOpenHashMap<Body>> bodies = new HashMap<>();
        Map<PairKey, Pair> pairs = new LinkedHashMap<>();
        // bounded: physics keeps adding while this runs
        for (int drained = 0; drained < MAX_QUEUED; drained++) {
            Raw raw = QUEUE.poll();
            if (raw == null) break;
            QUEUED.decrementAndGet();
            ServerLevel level = levels.get(raw.dimension());
            if (level == null || raw.idA() == raw.idB()) continue;
            Long2ObjectOpenHashMap<Body> known = bodies.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
            Body a = body(level, raw.idA(), known);
            Body b = body(level, raw.idB(), known);
            if (a.gone() || b.gone() || (a.ship() == null && b.ship() == null)) continue;
            boolean aIsLow = raw.idA() < raw.idB();
            PairKey key = aIsLow ? new PairKey(level, raw.idA(), raw.idB()) : new PairKey(level, raw.idB(), raw.idA());
            Pair pair = pairs.get(key);
            if (pair == null) pairs.put(key, pair = new Pair(level, aIsLow ? a : b, aIsLow ? b : a));
            add(pair, raw, a, b, aIsLow, min);
        }
        return publish(pairs.values());
    }

    private static Body body(ServerLevel level, long id, Long2ObjectOpenHashMap<Body> known) {
        Body body = known.get(id);
        if (body != null) return body;
        LoadedServerShip ship = VsTyped.loadedServer(level, id);
        if (ship != null) {
            Vector3dc c = ship.getTransform().getPositionInWorld();
            body = new Body(ShipRef.of(level, id), c.x(), c.y(), c.z(), false);
        } else {
            body = VsTyped.any(level, id) != null ? Body.GONE : Body.TERRAIN;
        }
        known.put(id, body);
        return body;
    }

    private static void add(Pair pair, Raw raw, Body a, Body b, boolean aIsLow, double min) {
        double[] d = raw.data();
        double toLow = aIsLow ? 1.0 : -1.0;
        for (int i = 0; i < raw.count(); i++) {
            int o = i * STRIDE;
            double px = d[o], py = d[o + 1], pz = d[o + 2];
            double length = Math.sqrt(d[o + 3] * d[o + 3] + d[o + 4] * d[o + 4] + d[o + 5] * d[o + 5]);
            double nx = d[o + 3] / length, ny = d[o + 4] / length, nz = d[o + 5] / length;
            // turn the normal to point from B toward A
            double towardA = CONVENTION.towardA(evidence(a, b, px, py, pz, nx, ny, nz));
            nx *= towardA;
            ny *= towardA;
            nz *= towardA;
            // the velocity is A's minus B's: A closes on B while moving against that normal
            double approach = -(d[o + 6] * nx + d[o + 7] * ny + d[o + 8] * nz);
            if (!raw.start() && !(approach >= min)) continue;
            pair.add(px, py, pz, nx * toLow, ny * toLow, nz * toLow, approach, d[o + 9], approachBefore(d, o, a, b, nx, ny, nz));
        }
        if (raw.start()) pair.started = true;
    }

    /**
     * How fast the two closed along the (oriented) normal at the start of the step VS reports, or
     * of the step before, whichever is faster (m/s): A's material velocity there minus B's, the
     * terrain standing still. NaN when a ship's step wasn't recorded ({@link StepMotion}).
     */
    private static double approachBefore(double[] d, int o, Body a, Body b, double nx, double ny, double nz) {
        double before = Double.NaN;
        for (int k = 0; k < 2; k++) {
            int ia = o + 11 + 3 * k;
            int ib = o + 17 + 3 * k;
            double ax = a.ship() != null ? d[ia] : 0.0;
            double ay = a.ship() != null ? d[ia + 1] : 0.0;
            double az = a.ship() != null ? d[ia + 2] : 0.0;
            double bx = b.ship() != null ? d[ib] : 0.0;
            double by = b.ship() != null ? d[ib + 1] : 0.0;
            double bz = b.ship() != null ? d[ib + 2] : 0.0;
            double closing = -((ax - bx) * nx + (ay - by) * ny + (az - bz) * nz);
            if (!Double.isNaN(closing) && !(closing <= before)) before = closing;
        }
        return before;
    }

    /**
     * How well a unit normal agrees with "from B toward A", judged by centres of mass, as a
     * cosine: B's centre toward A's for two ships; against terrain, the contact toward A's
     * centre, or B's centre toward the contact. NaN when there is nothing to judge by.
     */
    private static double evidence(Body a, Body b, double px, double py, double pz, double nx, double ny, double nz) {
        double dx, dy, dz;
        if (a.ship() != null && b.ship() != null) {
            dx = a.x() - b.x();
            dy = a.y() - b.y();
            dz = a.z() - b.z();
        } else if (a.ship() != null) {
            dx = a.x() - px;
            dy = a.y() - py;
            dz = a.z() - pz;
        } else if (b.ship() != null) {
            dx = px - b.x();
            dy = py - b.y();
            dz = pz - b.z();
        } else {
            return Double.NaN;
        }
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return distance > 1.0e-6 ? (nx * dx + ny * dy + nz * dz) / distance : Double.NaN;
    }

    private static Map<ServerLevel, List<ShipCollision>> publish(Collection<Pair> pairs) {
        Map<ServerLevel, List<ShipCollision>> out = new HashMap<>();
        for (Pair pair : pairs) {
            int[] kept = pair.fastest();
            if (kept.length == 0) continue;
            ShipRef low = pair.low.ship(), high = pair.high.ship();
            if (low != null) {
                out.computeIfAbsent(pair.level, l -> new ArrayList<>())
                        .add(new ShipCollision(low, high, pair.started, pair.contacts(kept, 1.0)));
            }
            if (high != null) {
                out.computeIfAbsent(pair.level, l -> new ArrayList<>())
                        .add(new ShipCollision(high, low, pair.started, pair.contacts(kept, -1.0)));
            }
        }
        out.replaceAll((level, list) -> List.copyOf(list));
        return Map.copyOf(out);
    }

    /** One pair's contacts over the tick, normals pointing toward {@link #low}. */
    private static final class Pair {
        /** x, y, z, nx, ny, nz, approach, separation, approach before the solver. */
        private static final int FIELDS = 9;

        final ServerLevel level;
        final Body low;
        final Body high;
        final DoubleArrayList values = new DoubleArrayList();
        boolean started;

        Pair(ServerLevel level, Body low, Body high) {
            this.level = level;
            this.low = low;
            this.high = high;
        }

        void add(double x, double y, double z, double nx, double ny, double nz, double approach, double separation,
                 double approachBefore) {
            values.add(x);
            values.add(y);
            values.add(z);
            values.add(nx);
            values.add(ny);
            values.add(nz);
            values.add(approach);
            values.add(separation);
            values.add(approachBefore);
        }

        /** Up to {@link #PER_COLLISION} contacts, fastest first, none within merge distance of a faster one. */
        int[] fastest() {
            int n = values.size() / FIELDS;
            int[] kept = new int[Math.min(n, PER_COLLISION)];
            boolean[] covered = new boolean[n];
            int k = 0;
            while (k < kept.length) {
                int best = -1;
                for (int i = 0; i < n; i++) {
                    if (!covered[i] && (best < 0 || approach(i) > approach(best))) best = i;
                }
                if (best < 0) break;
                kept[k++] = best;
                for (int i = 0; i < n; i++) {
                    if (!covered[i] && distanceSqr(i, best) < MERGE_DISTANCE_SQR) covered[i] = true; // best too
                }
            }
            return k == kept.length ? kept : Arrays.copyOf(kept, k);
        }

        /** The kept contacts with normals toward the low ({@code sign} 1) or high (-1) body. */
        List<ShipCollision.Contact> contacts(int[] kept, double sign) {
            ShipCollision.Contact[] out = new ShipCollision.Contact[kept.length];
            for (int j = 0; j < kept.length; j++) {
                int o = kept[j] * FIELDS;
                out[j] = new ShipCollision.Contact(
                        new Vec3(values.getDouble(o), values.getDouble(o + 1), values.getDouble(o + 2)),
                        new Vec3(sign * values.getDouble(o + 3), sign * values.getDouble(o + 4), sign * values.getDouble(o + 5)),
                        values.getDouble(o + 6), values.getDouble(o + 7), values.getDouble(o + 8));
            }
            return List.of(out);
        }

        private double approach(int i) {
            return values.getDouble(i * FIELDS + 6);
        }

        private double distanceSqr(int i, int j) {
            double dx = values.getDouble(i * FIELDS) - values.getDouble(j * FIELDS);
            double dy = values.getDouble(i * FIELDS + 1) - values.getDouble(j * FIELDS + 1);
            double dz = values.getDouble(i * FIELDS + 2) - values.getDouble(j * FIELDS + 2);
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /**
     * Which body VS's contact normals point toward. VS doesn't document it and its native engine
     * decides; measured on VS 2.4.11, both backends that fire events (PhysX, where the ship is
     * body A of a terrain contact, and Jolt, where the terrain is) point it toward body A, so that
     * is the answer from the first contact on. It is still checked: a normal should point roughly
     * from B's centre of mass toward A's ({@link #evidence}), and if 9 in 10 of the first
     * {@link #CHECK_VOTES} clear contacts say B instead, B holds for the rest of the server session
     * (logged). {@code -Dcamafy.vsCollisionNormal=towardA|towardB} skips the check. Server thread
     * only.
     *
     * <p>(Before, each contact was oriented by its own geometry until 200 clear contacts agreed.
     * On every contact the ship game tests saw, on both backends, that gave the same answer as
     * "toward A"; where they would differ, a hooked or hollow hull whose centre of mass lies beyond
     * the surface it touches, the geometry is the one that is wrong.)
     */
    private static final class NormalConvention {
        private static final int FORCED = forced();
        private static final boolean DEBUG = Boolean.getBoolean("camafy.debugCollisions");
        /** |cosine| a contact needs to count as a vote. */
        private static final double VOTE = 0.5;
        private static final int CHECK_VOTES = 200;

        /** 1: toward A, -1: toward B. */
        private int convention = 1;
        private boolean checked;
        private int votesA;
        private int votesB;
        /** Debug only. */
        private int geometryJudged;
        private int geometryAgainst;

        void reset() {
            convention = 1;
            checked = false;
            votesA = 0;
            votesB = 0;
            geometryJudged = 0;
            geometryAgainst = 0;
        }

        /** 1 if the raw normal points toward body A, -1 if toward B. */
        double towardA(double evidence) {
            if (FORCED != 0) return FORCED;
            if (DEBUG && !Double.isNaN(evidence) && Math.abs(evidence) >= 0.2) {
                // what orienting each contact by its own geometry (Camafy 0.1.1) would have said
                geometryJudged++;
                if (evidence < 0.0) geometryAgainst++;
            }
            if (!checked && !Double.isNaN(evidence) && Math.abs(evidence) >= VOTE) {
                if (evidence > 0.0) votesA++;
                else votesB++;
                int total = votesA + votesB;
                if (DEBUG && (total == 1 || total == 10 || total == 50 || total % 100 == 0)) {
                    Camafy.LOGGER.info("[camafy.debugCollisions] contact normals vs the bodies' centres of mass: {} of {} "
                            + "clear contacts point toward body A; geometry alone would have turned {} of {} contacts "
                            + "toward B", votesA, total, geometryAgainst, geometryJudged);
                }
                if (total >= CHECK_VOTES) check(total);
            }
            return convention;
        }

        private void check(int total) {
            checked = true;
            if (votesB * 10L >= total * 9L) {
                convention = -1;
                LogOnce.warn(Camafy.LOGGER, "camafy:vs:collision-normals",
                        "Camafy: Valkyrien Skies' contact normals point toward body B ({} of {} clear contacts), not body A "
                                + "as measured on VS 2.4.11; following them for this server", votesB, total);
            } else if (votesA * 10L >= total * 9L) {
                Camafy.LOGGER.info("Camafy: Valkyrien Skies' contact normals point toward body A of each collision event, "
                        + "as expected ({} of {} clear contacts agreed)", votesA, total);
            } else {
                LogOnce.warn(Camafy.LOGGER, "camafy:vs:collision-normals",
                        "Camafy: Valkyrien Skies' contact normals follow no single convention ({} of {} clear contacts point "
                                + "toward body A); keeping body A", votesA, total);
            }
        }

        private static int forced() {
            String value = System.getProperty("camafy.vsCollisionNormal", "").trim();
            if (value.equalsIgnoreCase("towardA")) return 1;
            if (value.equalsIgnoreCase("towardB")) return -1;
            if (!value.isEmpty()) {
                Camafy.LOGGER.warn("Camafy: ignoring -Dcamafy.vsCollisionNormal={} (expected towardA or towardB)", value);
            }
            return 0;
        }
    }
}
