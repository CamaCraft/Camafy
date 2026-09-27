package net.camacraft.camafy.compat.vs.impl;

import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipCollision;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.util.text.Fmt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.primitives.AABBd;
import org.joml.primitives.AABBdc;
import org.joml.primitives.AABBic;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.core.api.world.ServerShipWorld;
import org.valkyrienskies.mod.api.ValkyrienSkies;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ship collisions for Valkyrien Skies' default physics backend, KRUNCH_CLASSIC, which fires no
 * collision events at all (measured: 0 events while ships landed and bounced). Published through
 * the facade's {@code ShipCollisions} in the same shape as VS's own events, so subscribers can't
 * tell the two apart. Server thread only; the facade runs it at the start of each server tick,
 * after VS has applied its latest physics frame.
 *
 * <p><b>1. Watching.</b> Every tick, each loaded, non-static ship's motion (linear velocity at
 * the centre of mass, angular velocity, pose) is compared with the last <em>new</em> physics
 * frame seen for it (a game tick that got no new frame, as on a server running ahead of real
 * time, is skipped). Only the loss of speed that nothing but a collision explains counts: at the
 * centre of mass and the 8 corners of the ship's block bounds, the change of each point's velocity
 * against its previous direction, after taking out up to {@link #GRAVITY_SECONDS} of gravity along
 * gravity's direction (a ship thrown upwards slows by gravity alone). The largest of those is the
 * ship's deceleration. Below {@link #MIN_TRIGGER} or half the lowest subscriber's threshold,
 * whichever is higher, nothing else happens: a resting, sliding or rolling ship never gets past
 * here. A ship that moved much further than its speed allows (a teleport) or whose mass changed by
 * more than a quarter is skipped for that frame.
 *
 * <p><b>2. Finding where it hit.</b> For a ship that suddenly slowed, its <em>surface</em> hull
 * blocks (blocks with a collision shape and at least one side not covered by a neighbour, cached
 * per ship and rebuilt only when the ship's block bounds or mass change, or after
 * {@link #SURFACE_MAX_AGE} ticks) are tested, one probe line each: from the block's centre now,
 * along the direction that block was moving in the previous frame ({@code v + ω × r} of the
 * previous pose), at a few points just before and beyond its leading extent ({@link #REACH}).
 * Only blocks whose exposed side faces that way, and that moved at least as fast as the lowest
 * subscriber threshold, are probed; at most {@link #MAX_PROBES_PER_SHIP} per ship (the leading
 * ones first) and {@link #MAX_PROBES_PER_TICK} in all. A probe point inside terrain's collision
 * shape (loaded chunks only, never a shipyard chunk, never leaves: VS's own data makes leaves
 * non-colliding) or inside a nearby loaded ship's block (ship against ship, through that ship's
 * transform) is a hit.
 *
 * <p><b>3. The contact.</b> The struck box's face is the one the probe line entered through (or,
 * when the line starts inside it, the face turned against the motion). Normal: that face's
 * outward normal in world space, so from the terrain (or other ship) toward the ship. Point: the
 * hull block's face toward it, projected onto that face and kept within it. Approach: the hull
 * block's velocity in the previous frame into the face (minus the other ship's, for ship against
 * ship), i.e. measured before the solver, as Jolt does; contacts slower than the lowest subscriber
 * threshold are dropped. Separation: the hull block's gap to the face (negative: overlapping).
 * Every fallback contact is {@code started}. Per ship and pair at most 8 contacts are kept,
 * fastest first, none within 0.25 m of one kept, and among contacts nearly as fast as the fastest
 * one left ({@link #TIE}) the one farthest from those already kept goes first, so a flat landing
 * reports its corners rather than one row.
 *
 * <p>Never loads a chunk. Costs nothing but the watching while no ship slows down.
 */
final class CollisionFallback {
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugCollisions");

    /** Deceleration (m/s, one frame) below which a ship is never probed. */
    static final double MIN_TRIGGER = 0.5;
    /** The trigger as a share of the lowest subscriber threshold, when that is higher. */
    static final double TRIGGER_SHARE = 0.5;
    /** Gravity this long may act between two frames without counting as a collision (s). */
    static final double GRAVITY_SECONDS = 0.15;
    /** A frame whose centre of mass moved further than this plus {@link #JUMP_SECONDS} of its speed is a teleport. */
    static final double JUMP_METRES = 8.0;
    static final double JUMP_SECONDS = 1.0;
    /** Probe points along the motion, metres past the hull block's leading extent (negative: inside it). */
    static final double[] REACH = {-0.25, 0.02, 0.2, 0.45};
    /** How much of a face must turn into the motion (cosine) to count as leading. */
    static final double LEADING = 0.05;
    static final int MAX_PROBES_PER_SHIP = 4096;
    static final int MAX_PROBES_PER_TICK = 16384;
    /** A ship whose block bounds hold more cells than this is too big to scan. */
    static final long MAX_SCAN_CELLS = 16L << 20;
    static final int MAX_SURFACE = 262_144;
    /** Ticks a surface list may be reused after it was built, when nothing it depends on changed. */
    static final long SURFACE_MAX_AGE = 1200;
    static final int PER_COLLISION = 8;
    static final double MERGE_DISTANCE_SQR = 0.25 * 0.25;
    /** Contacts at least this share of the fastest one left are picked for spread, not speed. */
    static final double TIE = 0.9;
    /** How far inside a face's edges a contact point is kept. */
    private static final double FACE_INSET = 0.01;
    private static final double EPS = 1.0e-4;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final Direction[] DIRECTIONS = Direction.values();
    /** x, y, z, nx, ny, nz, approach, separation. */
    private static final int F = 8;

    /** Per VS dimension id, per ship id. Server thread only. */
    private static final Map<String, Long2ObjectOpenHashMap<Track>> TRACKS = new HashMap<>();
    private static final Stats STATS = new Stats();

    private CollisionFallback() {}

    // ---- lifecycle ---------------------------------------------------------------------------

    private static boolean warmedUp;

    /**
     * Loads what probing a hull needs on the fallback's first tick (right after a world loads)
     * rather than at the first crash: measured, the first probe of a session otherwise stalls that
     * tick by 50 to 120 ms, loading classes through Forge's transforming class loader.
     */
    private static void warmUp() {
        warmedUp = true;
        long started = System.nanoTime();
        ClassLoader loader = CollisionFallback.class.getClassLoader();
        for (Class<?> type : new Class<?>[]{Surface.class, Neighbour.class, Reader.class, Out.class, Contacts.class,
                PairKey.class, LongArrayList.class, ByteArrayList.class, DoubleArrayList.class, IntArrays.class, AABBd.class}) {
            try {
                Class.forName(type.getName(), true, loader);
            } catch (ClassNotFoundException | LinkageError e) {
                return; // nothing lost: it loads when first needed
            }
        }
        Contacts contacts = new Contacts();
        contacts.add(0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 2.0, 0.0);
        contacts.add(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.9, 0.0);
        contacts.kept(1.0);
        int[] order = {0, 1};
        double[] priority = {0.0, 1.0};
        IntArrays.quickSort(order, 0, 2, (a, b) -> Double.compare(priority[b], priority[a]));
        Surface.sixteenth(0.5, true);
        if (DEBUG) {
            Camafy.LOGGER.info("[camafy.debugCollisions] fallback warmed up in {} us", (System.nanoTime() - started) / 1000);
        }
    }

    static void clear() {
        TRACKS.clear();
        STATS.reset();
    }

    static String stats() {
        String s = STATS.toString();
        STATS.reset();
        return s;
    }

    // ---- one tick ----------------------------------------------------------------------------

    static Map<ServerLevel, List<ShipCollision>> tick(MinecraftServer server, double min) {
        if (!warmedUp) warmUp();
        long started = System.nanoTime();
        ServerShipWorld world = ValkyrienSkies.api().getServerShipWorld(server);
        if (world == null) return Map.of();
        long tick = server.getTickCount();
        Map<String, ServerLevel> levels = new HashMap<>();
        for (ServerLevel level : server.getAllLevels()) levels.put(VsTyped.dimensionId(level), level);

        // 1. this tick's frames (the tracks still hold the previous ones)
        List<Frame> frames = new ArrayList<>();
        for (LoadedServerShip ship : world.getLoadedShips()) {
            String dimension = ship.getChunkClaimDimension();
            ServerLevel level = levels.get(dimension);
            if (level == null) continue;
            Track track = TRACKS.computeIfAbsent(dimension, d -> new Long2ObjectOpenHashMap<>())
                    .computeIfAbsent(ship.getId(), id -> new Track());
            track.seen = tick;
            STATS.ships++;
            if (ship.isStatic()) {
                track.hasFrame = false;
                continue;
            }
            Frame frame = Frame.read(ship, level, dimension, track, tick);
            if (frame == null) {
                track.hasFrame = false;
            } else if (frame != Frame.SAME) {
                frames.add(frame);
            }
        }

        // 2. who slowed down, and where did it hit
        long probedBefore = STATS.probed, triggersBefore = STATS.triggers;
        double trigger = Math.max(MIN_TRIGGER, TRIGGER_SHARE * min);
        Out out = new Out();
        int budget = MAX_PROBES_PER_TICK;
        Map<ServerLevel, Vector3d> gravity = new HashMap<>();
        for (Frame frame : frames) {
            Track prev = frame.track;
            if (!prev.hasFrame || !frame.hasBlocks) continue;
            STATS.frames++;
            Vector3d g = gravity.computeIfAbsent(frame.level, VsTyped::dimensionGravity);
            double loss = deceleration(prev, frame, g);
            if (loss < trigger) continue;
            STATS.triggers++;
            if (jumped(prev, frame)) {
                STATS.jumps++;
                continue;
            }
            if (budget <= 0) {
                STATS.overBudget++;
                continue;
            }
            budget -= detect(world, frame, prev, min, loss, trigger, budget, out);
        }

        // 3. remember this tick's frames
        for (Frame frame : frames) frame.track.store(frame);
        if (tick % 100 == 0) prune(tick);

        Map<ServerLevel, List<ShipCollision>> result = out.publish();
        long nanos = System.nanoTime() - started;
        STATS.tick(nanos, STATS.triggers > triggersBefore || STATS.probed > probedBefore);
        return result;
    }

    private static void prune(long tick) {
        for (Iterator<Long2ObjectOpenHashMap<Track>> it = TRACKS.values().iterator(); it.hasNext(); ) {
            Long2ObjectOpenHashMap<Track> tracks = it.next();
            tracks.values().removeIf(t -> t.seen < tick - 20);
            if (tracks.isEmpty()) it.remove();
        }
    }

    // ---- watching ----------------------------------------------------------------------------

    /**
     * The largest speed lost at the centre of mass or a corner of the block bounds between the
     * previous frame and this one, against each point's previous direction, gravity's share taken
     * out (m/s).
     */
    private static double deceleration(Track p, Frame n, Vector3dc g) {
        double gl = g.length();
        double gx = 0.0, gy = 0.0, gz = 0.0, allow = 0.0;
        if (gl > 1.0e-6) {
            gx = g.x() / gl;
            gy = g.y() / gl;
            gz = g.z() / gl;
            allow = gl * GRAVITY_SECONDS;
        }
        double best = pointLoss(p.vx, p.vy, p.vz, n.vx, n.vy, n.vz, gx, gy, gz, allow);
        Vector3d a = new Vector3d(), b = new Vector3d();
        for (int i = 0; i < 8; i++) {
            double sx = (i & 1) == 0 ? n.minX : n.maxX + 1.0;
            double sy = (i & 2) == 0 ? n.minY : n.maxY + 1.0;
            double sz = (i & 4) == 0 ? n.minZ : n.maxZ + 1.0;
            p.toWorld.transformPosition(sx, sy, sz, a);
            n.toWorld.transformPosition(sx, sy, sz, b);
            double rx = a.x - p.cx, ry = a.y - p.cy, rz = a.z - p.cz;
            double px = p.vx + (p.wy * rz - p.wz * ry);
            double py = p.vy + (p.wz * rx - p.wx * rz);
            double pz = p.vz + (p.wx * ry - p.wy * rx);
            rx = b.x - n.cx;
            ry = b.y - n.cy;
            rz = b.z - n.cz;
            double nx = n.vx + (n.wy * rz - n.wz * ry);
            double ny = n.vy + (n.wz * rx - n.wx * rz);
            double nz = n.vz + (n.wx * ry - n.wy * rx);
            best = Math.max(best, pointLoss(px, py, pz, nx, ny, nz, gx, gy, gz, allow));
        }
        return best;
    }

    /** Speed a point lost along its previous direction, after up to {@code allow} m/s of gravity. */
    private static double pointLoss(double px, double py, double pz, double nx, double ny, double nz,
                                    double gx, double gy, double gz, double allow) {
        double speed = Math.sqrt(px * px + py * py + pz * pz);
        if (speed < 1.0e-3) return 0.0;
        double dx = nx - px, dy = ny - py, dz = nz - pz;
        double along = dx * gx + dy * gy + dz * gz;
        double byGravity = along <= 0.0 ? 0.0 : Math.min(along, allow);
        dx -= gx * byGravity;
        dy -= gy * byGravity;
        dz -= gz * byGravity;
        return -(dx * px + dy * py + dz * pz) / speed;
    }

    private static boolean jumped(Track p, Frame n) {
        double dx = n.cx - p.cx, dy = n.cy - p.cy, dz = n.cz - p.cz;
        double moved = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double speeds = Math.sqrt(p.vx * p.vx + p.vy * p.vy + p.vz * p.vz) + Math.sqrt(n.vx * n.vx + n.vy * n.vy + n.vz * n.vz);
        if (moved > JUMP_METRES + speeds * JUMP_SECONDS) return true;
        return p.mass > 0.0 && Double.isFinite(p.mass) && Math.abs(n.mass - p.mass) > 0.25 * p.mass;
    }

    // ---- finding where it hit ------------------------------------------------------------------

    /** Probes one decelerating ship's leading hull; returns how many hull blocks it probed. */
    private static int detect(ServerShipWorld world, Frame f, Track prev, double min, double loss, double trigger,
                              int budget, Out out) {
        long started = System.nanoTime();
        Surface cached = prev.surface;
        Surface surface = surface(f, prev);
        long surfaceNanos = System.nanoTime() - started;
        if (surface.tooBig) {
            if (DEBUG) {
                Camafy.LOGGER.info("[camafy.debugCollisions] fallback: ship {} slowed by {} m/s but is too big to probe",
                        f.ship.getId(), Fmt.num(loss, 2));
            }
            return 0;
        }
        int n = surface.count;
        if (n == 0) return 0;

        Matrix4d now = f.toWorld;
        Vector3d axX = now.transformDirection(1.0, 0.0, 0.0, new Vector3d());
        Vector3d axY = now.transformDirection(0.0, 1.0, 0.0, new Vector3d());
        Vector3d axZ = now.transformDirection(0.0, 0.0, 1.0, new Vector3d());
        double scale = f.scale;
        axX.div(scale);
        axY.div(scale);
        axZ.div(scale);
        Vector3d[] faceNormal = new Vector3d[6];
        for (Direction d : DIRECTIONS) {
            faceNormal[d.ordinal()] = new Vector3d(axX).mul(d.getStepX()).add(axY.x * d.getStepY(), axY.y * d.getStepY(),
                    axY.z * d.getStepY()).add(axZ.x * d.getStepZ(), axZ.y * d.getStepZ(), axZ.z * d.getStepZ());
        }

        // pass 1: blocks turned into their own previous motion, fast enough to matter
        double pointMin = Math.max(min, 0.05);
        int[] index = new int[Math.min(n, 1024)];
        double[] priority = new double[index.length];
        int leading = 0;
        Vector3d tmp = new Vector3d();
        for (int i = 0; i < n; i++) {
            surface.centre(i, tmp);
            prev.toWorld.transformPosition(tmp);
            double rx = tmp.x - prev.cx, ry = tmp.y - prev.cy, rz = tmp.z - prev.cz;
            double ux = prev.vx + (prev.wy * rz - prev.wz * ry);
            double uy = prev.vy + (prev.wz * rx - prev.wx * rz);
            double uz = prev.vz + (prev.wx * ry - prev.wy * rx);
            double speed = Math.sqrt(ux * ux + uy * uy + uz * uz);
            if (speed < pointMin) continue;
            int faces = surface.faces[i];
            boolean lead = false;
            for (int d = 0; d < 6 && !lead; d++) {
                if ((faces & (1 << d)) == 0) continue;
                Vector3d fn = faceNormal[d];
                lead = (fn.x * ux + fn.y * uy + fn.z * uz) / speed > LEADING;
            }
            if (!lead) continue;
            if (leading == index.length) {
                index = java.util.Arrays.copyOf(index, leading * 2);
                priority = java.util.Arrays.copyOf(priority, leading * 2);
            }
            index[leading] = i;
            // leading edge first: how far ahead of the centre of mass along its own motion
            priority[leading] = (rx * ux + ry * uy + rz * uz) / speed + 0.05 * speed;
            leading++;
        }
        int cap = Math.min(MAX_PROBES_PER_SHIP, Math.max(256, budget));
        int[] order = new int[leading];
        for (int k = 0; k < leading; k++) order[k] = k;
        if (leading > cap) {
            double[] pri = priority;
            IntArrays.quickSort(order, 0, leading, (a, b) -> Double.compare(pri[b], pri[a]));
        }
        int probes = Math.min(leading, cap);

        // pass 2: probe
        List<Neighbour> neighbours = neighbours(world, f);
        Reader terrain = new Reader(f.level, true);
        Reader ships = new Reader(f.level, false);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        Vector3d q = new Vector3d(), local = new Vector3d();
        int found = 0;
        for (int k = 0; k < probes; k++) {
            int i = index[order[k]];
            surface.centre(i, tmp);
            now.transformPosition(tmp, q);
            prev.toWorld.transformPosition(tmp);
            double rx = tmp.x - prev.cx, ry = tmp.y - prev.cy, rz = tmp.z - prev.cz;
            double upx = prev.vx + (prev.wy * rz - prev.wz * ry);
            double upy = prev.vy + (prev.wz * rx - prev.wx * rz);
            double upz = prev.vz + (prev.wx * ry - prev.wy * rx);
            double speed = Math.sqrt(upx * upx + upy * upy + upz * upz);
            double ux = upx / speed, uy = upy / speed, uz = upz / speed;
            // half sizes in world metres
            double hx = surface.half(i, 0) * scale, hy = surface.half(i, 1) * scale, hz = surface.half(i, 2) * scale;
            double extent = hx * Math.abs(ux * axX.x + uy * axX.y + uz * axX.z)
                    + hy * Math.abs(ux * axY.x + uy * axY.y + uz * axY.z)
                    + hz * Math.abs(ux * axZ.x + uy * axZ.y + uz * axZ.z);
            for (double reach : REACH) {
                double t = Math.max(0.0, extent + reach);
                double wx = q.x + ux * t, wy = q.y + uy * t, wz = q.z + uz * t;
                Neighbour other = null;
                double[] box = terrainBox(terrain, cursor, wx, wy, wz);
                if (box == null) {
                    for (Neighbour candidate : neighbours) {
                        box = candidate.probe(ships, cursor, wx, wy, wz, local);
                        if (box != null) {
                            other = candidate;
                            break;
                        }
                    }
                }
                if (box == null) continue;
                if (contact(out, f, other, box, q, ux, uy, uz, upx, upy, upz, hx, hy, hz, axX, axY, axZ, min)) found++;
                break;
            }
        }
        STATS.probed += probes;
        STATS.reads += terrain.reads + ships.reads;
        long nanos = System.nanoTime() - started;
        STATS.detectNanos += nanos;
        STATS.maxDetectNanos = Math.max(STATS.maxDetectNanos, nanos);
        if (DEBUG) {
            Camafy.LOGGER.info("[camafy.debugCollisions] fallback: ship {} slowed by {} m/s (trigger {}): {} surface blocks "
                            + "({} {} us), {} leading, {} probed, {} hits at {}+ m/s, {} block reads, {} us in all",
                    f.ship.getId(), Fmt.num(loss, 2), Fmt.num(trigger, 2), n, surface == cached ? "cached," : "built in",
                    surfaceNanos / 1000, leading, probes, found, Fmt.num(min, 2), terrain.reads + ships.reads, nanos / 1000);
        }
        return probes;
    }

    /**
     * Turns a probe hit into a contact (see the class notes) and adds it to {@code out}; false
     * when it meets slower than {@code min}. {@code box} is the struck box in its own space: world
     * space for terrain, {@code other}'s shipyard for a ship.
     */
    private static boolean contact(Out out, Frame f, @Nullable Neighbour other, double[] box, Vector3d q,
                                   double ux, double uy, double uz, double upx, double upy, double upz,
                                   double hx, double hy, double hz, Vector3d axX, Vector3d axY, Vector3d axZ, double min) {
        // the probe line in the box's space
        Vector3d o = new Vector3d(q), d = new Vector3d(ux, uy, uz);
        if (other != null) {
            other.toShip.transformPosition(o);
            other.toShip.transformDirection(d);
            d.normalize();
        }
        double[] oc = {o.x, o.y, o.z}, dc = {d.x, d.y, d.z};
        int axis = -1;
        double enter = Double.NEGATIVE_INFINITY;
        for (int a = 0; a < 3; a++) {
            if (Math.abs(dc[a]) < 1.0e-9) continue;
            double t1 = (box[a] - oc[a]) / dc[a], t2 = (box[a + 3] - oc[a]) / dc[a];
            double near = Math.min(t1, t2);
            if (near > enter) {
                enter = near;
                axis = a;
            }
        }
        if (axis < 0 || enter < 0.0) {
            // the line starts inside the box (deep overlap): the face turned against the motion
            axis = 0;
            for (int a = 1; a < 3; a++) if (Math.abs(dc[a]) > Math.abs(dc[axis])) axis = a;
        }
        double sign = dc[axis] > 0.0 ? -1.0 : 1.0;
        double plane = sign > 0.0 ? box[axis + 3] : box[axis];
        Vector3d normal = new Vector3d(axis == 0 ? sign : 0.0, axis == 1 ? sign : 0.0, axis == 2 ? sign : 0.0);
        if (other != null) other.toWorld.transformDirection(normal).normalize();

        // the hull block's face toward the struck face, projected onto it
        double s0 = axX.dot(normal), s1 = axY.dot(normal), s2 = axZ.dot(normal);
        Vector3d face = new Vector3d(q);
        if (Math.abs(s0) >= Math.abs(s1) && Math.abs(s0) >= Math.abs(s2)) {
            face.fma(-Math.signum(s0) * hx, axX);
        } else if (Math.abs(s1) >= Math.abs(s2)) {
            face.fma(-Math.signum(s1) * hy, axY);
        } else {
            face.fma(-Math.signum(s2) * hz, axZ);
        }
        if (other != null) other.toShip.transformPosition(face);
        double[] fc = {face.x, face.y, face.z};
        fc[axis] = plane;
        for (int b = 0; b < 3; b++) {
            if (b == axis) continue;
            double lo = box[b] + FACE_INSET, hi = box[b + 3] - FACE_INSET;
            fc[b] = lo > hi ? 0.5 * (box[b] + box[b + 3]) : Math.max(lo, Math.min(hi, fc[b]));
        }
        Vector3d point = new Vector3d(fc[0], fc[1], fc[2]);
        if (other != null) other.toWorld.transformPosition(point);

        // closing speed before the solver: this block's previous velocity (less the other ship's)
        double rvx = upx, rvy = upy, rvz = upz;
        if (other != null) {
            double rx = point.x - other.cx, ry = point.y - other.cy, rz = point.z - other.cz;
            rvx -= other.vx + (other.wy * rz - other.wz * ry);
            rvy -= other.vy + (other.wz * rx - other.wx * rz);
            rvz -= other.vz + (other.wx * ry - other.wy * rx);
        }
        double approach = -(rvx * normal.x + rvy * normal.y + rvz * normal.z);
        if (!(approach > 0.0) || approach < min) return false;
        double reach = hx * Math.abs(s0) + hy * Math.abs(s1) + hz * Math.abs(s2);
        double separation = q.dot(normal) - reach - point.dot(normal);
        if (!Double.isFinite(point.x + point.y + point.z + normal.x + normal.y + normal.z + separation)) return false;
        long self = f.ship.getId();
        if (other == null) {
            out.terrain(f.level, self).add(point.x, point.y, point.z, normal.x, normal.y, normal.z, approach, separation);
        } else {
            // stored with normals toward the pair's lower id
            double toLow = self < other.id ? 1.0 : -1.0;
            out.pair(f.level, self, other.id).add(point.x, point.y, point.z,
                    normal.x * toLow, normal.y * toLow, normal.z * toLow, approach, separation);
        }
        return true;
    }

    /** The terrain collision box holding a world point, or null (the cell below too: fences, walls). */
    @Nullable
    private static double[] terrainBox(Reader reader, BlockPos.MutableBlockPos cursor, double x, double y, double z) {
        int bx = floor(x), by = floor(y), bz = floor(z);
        double[] box = cellBox(reader, cursor, bx, by, bz, x, y, z);
        return box != null ? box : cellBox(reader, cursor, bx, by - 1, bz, x, y, z);
    }

    /** The collision box of the block at a cell that holds a point (same space as the cell), or null. */
    @Nullable
    private static double[] cellBox(Reader reader, BlockPos.MutableBlockPos cursor, int bx, int by, int bz,
                                    double x, double y, double z) {
        BlockState state = reader.get(bx, by, bz);
        // leaves: VS's own block data marks them non-colliding, so ships pass through them
        if (state.isAir() || state.is(BlockTags.LEAVES)) return null;
        cursor.set(bx, by, bz);
        double lx = x - bx, ly = y - by, lz = z - bz;
        if (state.isCollisionShapeFullBlock(reader.level, cursor)) {
            return inside(lx, ly, lz, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0) ? new double[]{bx, by, bz, bx + 1, by + 1, bz + 1} : null;
        }
        VoxelShape shape = state.getCollisionShape(reader.level, cursor);
        if (shape.isEmpty()) return null;
        for (AABB a : shape.toAabbs()) {
            if (inside(lx, ly, lz, a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ)) {
                return new double[]{bx + a.minX, by + a.minY, bz + a.minZ, bx + a.maxX, by + a.maxY, bz + a.maxZ};
            }
        }
        return null;
    }

    private static boolean inside(double x, double y, double z, double x0, double y0, double z0, double x1, double y1, double z1) {
        return x >= x0 - EPS && x <= x1 + EPS && y >= y0 - EPS && y <= y1 + EPS && z >= z0 - EPS && z <= z1 + EPS;
    }

    /** Loaded ships (static ones included) whose world bounds come within 1.5 m of this one's. */
    private static List<Neighbour> neighbours(ServerShipWorld world, Frame f) {
        AABBdc bounds = f.ship.getWorldAABB();
        if (bounds == null) return List.of();
        AABBd around = new AABBd(bounds.minX() - 1.5, bounds.minY() - 1.5, bounds.minZ() - 1.5,
                bounds.maxX() + 1.5, bounds.maxY() + 1.5, bounds.maxZ() + 1.5);
        List<Neighbour> out = new ArrayList<>(2);
        Long2ObjectOpenHashMap<Track> tracks = TRACKS.get(f.dimension);
        for (LoadedServerShip other : world.getLoadedShips().getIntersecting(around, f.dimension)) {
            if (other.getId() == f.ship.getId()) continue;
            Neighbour neighbour = Neighbour.of(other, tracks == null ? null : tracks.get(other.getId()));
            if (neighbour != null) out.add(neighbour);
        }
        return out;
    }

    // ---- the hull ----------------------------------------------------------------------------

    private static Surface surface(Frame f, Track track) {
        Surface s = track.surface;
        long massBits = Double.doubleToLongBits(f.mass);
        if (s != null && s.minX == f.minX && s.minY == f.minY && s.minZ == f.minZ && s.maxX == f.maxX
                && s.maxY == f.maxY && s.maxZ == f.maxZ && s.massBits == massBits && f.tick - s.built <= SURFACE_MAX_AGE) {
            return s;
        }
        s = Surface.build(f, massBits);
        track.surface = s;
        return s;
    }

    /** A ship's surface hull blocks in ship space: blocks with a collision shape and an uncovered side. */
    private static final class Surface {
        final int minX, minY, minZ, maxX, maxY, maxZ;
        final long massBits;
        final long built;
        final boolean tooBig;
        final int count;
        final long[] pos;
        /** Bit per {@link Direction#ordinal()}: that side is uncovered. */
        final byte[] faces;
        /** Collision bounds within the cell, 1/16 block: min x, y, z, max x, y, z per block. */
        final byte[] bounds;

        private Surface(Frame f, long massBits, boolean tooBig, LongArrayList pos, ByteArrayList faces, ByteArrayList bounds) {
            this.minX = f.minX;
            this.minY = f.minY;
            this.minZ = f.minZ;
            this.maxX = f.maxX;
            this.maxY = f.maxY;
            this.maxZ = f.maxZ;
            this.massBits = massBits;
            this.built = f.tick;
            this.tooBig = tooBig;
            this.count = pos.size();
            this.pos = pos.toLongArray();
            this.faces = faces.toByteArray();
            this.bounds = bounds.toByteArray();
        }

        /** The centre of block {@code i}'s collision bounds, ship space. */
        void centre(int i, Vector3d out) {
            long p = pos[i];
            int o = i * 6;
            out.set(BlockPos.getX(p) + (bounds[o] + bounds[o + 3]) / 32.0, BlockPos.getY(p) + (bounds[o + 1] + bounds[o + 4]) / 32.0,
                    BlockPos.getZ(p) + (bounds[o + 2] + bounds[o + 5]) / 32.0);
        }

        /** Half of block {@code i}'s collision bounds along an axis (0 x, 1 y, 2 z), ship units. */
        double half(int i, int axis) {
            int o = i * 6 + axis;
            return (bounds[o + 3] - bounds[o]) / 32.0;
        }

        static Surface build(Frame f, long massBits) {
            LongArrayList pos = new LongArrayList();
            ByteArrayList faces = new ByteArrayList();
            ByteArrayList bounds = new ByteArrayList();
            long cells = (long) (f.maxX - f.minX + 1) * (f.maxY - f.minY + 1) * (f.maxZ - f.minZ + 1);
            STATS.rebuilds++;
            if (cells > MAX_SCAN_CELLS) return new Surface(f, massBits, true, pos, faces, bounds);
            ServerLevel level = f.level;
            Reader reader = new Reader(level, false);
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();
            long scanned = 0;
            for (int chunkX = f.minX >> 4; chunkX <= f.maxX >> 4; chunkX++) {
                for (int chunkZ = f.minZ >> 4; chunkZ <= f.maxZ >> 4; chunkZ++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                    if (chunk == null) continue;
                    int baseX = SectionPos.sectionToBlockCoord(chunkX), baseZ = SectionPos.sectionToBlockCoord(chunkZ);
                    int x0 = Math.max(f.minX, baseX), x1 = Math.min(f.maxX, baseX + 15);
                    int z0 = Math.max(f.minZ, baseZ), z1 = Math.min(f.maxZ, baseZ + 15);
                    LevelChunkSection[] sections = chunk.getSections();
                    for (int index = 0; index < sections.length; index++) {
                        LevelChunkSection section = sections[index];
                        if (section == null || section.hasOnlyAir()) continue;
                        int baseY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(index));
                        int y0 = Math.max(f.minY, baseY), y1 = Math.min(f.maxY, baseY + 15);
                        for (int y = y0; y <= y1; y++) {
                            for (int z = z0; z <= z1; z++) {
                                for (int x = x0; x <= x1; x++) {
                                    scanned++;
                                    BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                                    if (state.isAir() || state.is(BlockTags.LEAVES)) continue;
                                    cursor.set(x, y, z);
                                    boolean full = state.isCollisionShapeFullBlock(level, cursor);
                                    VoxelShape shape = null;
                                    if (!full) {
                                        shape = state.getCollisionShape(level, cursor);
                                        if (shape.isEmpty()) continue;
                                    }
                                    int mask = 0;
                                    for (Direction d : DIRECTIONS) {
                                        side.setWithOffset(cursor, d);
                                        if (uncovered(level, side, reader.get(side.getX(), side.getY(), side.getZ()), d)) {
                                            mask |= 1 << d.ordinal();
                                        }
                                    }
                                    if (mask == 0) continue;
                                    if (pos.size() >= MAX_SURFACE) {
                                        STATS.rebuiltCells += scanned;
                                        return new Surface(f, massBits, true, new LongArrayList(), new ByteArrayList(),
                                                new ByteArrayList());
                                    }
                                    pos.add(BlockPos.asLong(x, y, z));
                                    faces.add((byte) mask);
                                    if (full) {
                                        bounds.addElements(bounds.size(), new byte[]{0, 0, 0, 16, 16, 16});
                                    } else {
                                        AABB b = shape.bounds();
                                        bounds.addElements(bounds.size(), new byte[]{sixteenth(b.minX, false),
                                                sixteenth(b.minY, false), sixteenth(b.minZ, false), sixteenth(b.maxX, true),
                                                sixteenth(b.maxY, true), sixteenth(b.maxZ, true)});
                                    }
                                }
                            }
                        }
                    }
                }
            }
            STATS.rebuiltCells += scanned;
            return new Surface(f, massBits, false, pos, faces, bounds);
        }

        /** Whether a hull block's side toward {@code d} is open: its neighbour there doesn't cover it. */
        private static boolean uncovered(ServerLevel level, BlockPos pos, BlockState neighbour, Direction d) {
            if (neighbour.isAir() || neighbour.is(BlockTags.LEAVES)) return true;
            if (neighbour.isCollisionShapeFullBlock(level, pos)) return false;
            VoxelShape shape = neighbour.getCollisionShape(level, pos);
            return shape.isEmpty() || !Block.isFaceFull(shape, d.getOpposite());
        }

        private static byte sixteenth(double v, boolean up) {
            double s = v * 16.0;
            long r = up ? (long) Math.ceil(s - 1.0e-6) : (long) Math.floor(s + 1.0e-6);
            return (byte) Math.max(-64, Math.min(127, r));
        }
    }

    // ---- state -------------------------------------------------------------------------------

    /** What the fallback remembers about one ship: its last new frame, and its surface. */
    private static final class Track {
        long seen;
        boolean hasFrame;
        double vx, vy, vz, wx, wy, wz, cx, cy, cz, mass;
        final Matrix4d toWorld = new Matrix4d();
        @Nullable
        Surface surface;

        boolean same(Vector3dc v, Vector3dc w, Vector3dc c) {
            return hasFrame && vx == v.x() && vy == v.y() && vz == v.z() && wx == w.x() && wy == w.y() && wz == w.z()
                    && cx == c.x() && cy == c.y() && cz == c.z();
        }

        void store(Frame f) {
            hasFrame = true;
            vx = f.vx;
            vy = f.vy;
            vz = f.vz;
            wx = f.wx;
            wy = f.wy;
            wz = f.wz;
            cx = f.cx;
            cy = f.cy;
            cz = f.cz;
            mass = f.mass;
            toWorld.set(f.toWorld);
        }
    }

    /** A ship's motion and pose this tick. */
    private static final class Frame {
        /** No new physics frame since the last one seen. */
        static final Frame SAME = new Frame();

        final LoadedServerShip ship;
        final ServerLevel level;
        final String dimension;
        final Track track;
        final long tick;
        final double vx, vy, vz, wx, wy, wz, cx, cy, cz, mass, scale;
        final Matrix4d toWorld;
        final boolean hasBlocks;
        /** Inclusive block bounds, ship space (valid with {@link #hasBlocks}). */
        final int minX, minY, minZ, maxX, maxY, maxZ;

        private Frame() {
            ship = null;
            level = null;
            dimension = null;
            track = null;
            tick = 0;
            vx = vy = vz = wx = wy = wz = cx = cy = cz = mass = scale = 0.0;
            toWorld = null;
            hasBlocks = false;
            minX = minY = minZ = maxX = maxY = maxZ = 0;
        }

        private Frame(LoadedServerShip ship, ServerLevel level, String dimension, Track track, long tick, Vector3dc v,
                      Vector3dc w, Vector3dc c, double mass, ShipTransform t, @Nullable AABBic box) {
            this.ship = ship;
            this.level = level;
            this.dimension = dimension;
            this.track = track;
            this.tick = tick;
            this.vx = v.x();
            this.vy = v.y();
            this.vz = v.z();
            this.wx = w.x();
            this.wy = w.y();
            this.wz = w.z();
            this.cx = c.x();
            this.cy = c.y();
            this.cz = c.z();
            this.mass = mass;
            this.scale = VsTyped.scale(t);
            this.toWorld = new Matrix4d(t.getShipToWorld());
            int x0 = 0, y0 = 0, z0 = 0, x1 = -1, y1 = -1, z1 = -1;
            if (box != null) {
                // VS's maximum is exclusive
                x0 = Math.min(box.minX(), box.maxX());
                x1 = Math.max(box.minX(), box.maxX()) - 1;
                y0 = Math.min(box.minY(), box.maxY());
                y1 = Math.max(box.minY(), box.maxY()) - 1;
                z0 = Math.min(box.minZ(), box.maxZ());
                z1 = Math.max(box.minZ(), box.maxZ()) - 1;
            }
            this.hasBlocks = x1 >= x0 && y1 >= y0 && z1 >= z0;
            this.minX = x0;
            this.minY = y0;
            this.minZ = z0;
            this.maxX = x1;
            this.maxY = y1;
            this.maxZ = z1;
        }

        /** This tick's frame, {@link #SAME} when VS has no new one, null when unreadable. */
        @Nullable
        static Frame read(LoadedServerShip ship, ServerLevel level, String dimension, Track track, long tick) {
            ShipTransform t = ship.getTransform();
            Vector3dc v = ship.getVelocity(), w = ship.getAngularVelocity(), c = t.getPositionInWorld();
            if (!v.isFinite() || !w.isFinite() || !c.isFinite()) return null;
            if (track.same(v, w, c)) return SAME;
            double mass = ship.getInertiaData().getMass();
            return new Frame(ship, level, dimension, track, tick, v, w, c, mass, t, ship.getShipAABB());
        }
    }

    /** Another loaded ship near a decelerating one: its pose now and its motion in the previous frame. */
    private static final class Neighbour {
        final long id;
        final Matrix4d toShip, toWorld;
        final int minX, minY, minZ, maxX, maxY, maxZ;
        final double vx, vy, vz, wx, wy, wz, cx, cy, cz;

        private Neighbour(LoadedServerShip ship, AABBic box, @Nullable Track track) {
            ShipTransform t = ship.getTransform();
            this.id = ship.getId();
            this.toShip = new Matrix4d(t.getWorldToShip());
            this.toWorld = new Matrix4d(t.getShipToWorld());
            this.minX = Math.min(box.minX(), box.maxX());
            this.maxX = Math.max(box.minX(), box.maxX()) - 1;
            this.minY = Math.min(box.minY(), box.maxY());
            this.maxY = Math.max(box.minY(), box.maxY()) - 1;
            this.minZ = Math.min(box.minZ(), box.maxZ());
            this.maxZ = Math.max(box.minZ(), box.maxZ()) - 1;
            if (ship.isStatic()) {
                vx = vy = vz = wx = wy = wz = 0.0;
                Vector3dc c = t.getPositionInWorld();
                cx = c.x();
                cy = c.y();
                cz = c.z();
            } else if (track != null && track.hasFrame) {
                vx = track.vx;
                vy = track.vy;
                vz = track.vz;
                wx = track.wx;
                wy = track.wy;
                wz = track.wz;
                cx = track.cx;
                cy = track.cy;
                cz = track.cz;
            } else {
                Vector3dc v = ship.getVelocity(), w = ship.getAngularVelocity(), c = t.getPositionInWorld();
                vx = v.x();
                vy = v.y();
                vz = v.z();
                wx = w.x();
                wy = w.y();
                wz = w.z();
                cx = c.x();
                cy = c.y();
                cz = c.z();
            }
        }

        @Nullable
        static Neighbour of(LoadedServerShip ship, @Nullable Track track) {
            AABBic box = ship.getShipAABB();
            if (box == null || Math.max(box.minX(), box.maxX()) <= Math.min(box.minX(), box.maxX())) return null;
            return new Neighbour(ship, box, track);
        }

        /** The collision box (this ship's shipyard space) of its block holding a world point, or null. */
        @Nullable
        double[] probe(Reader reader, BlockPos.MutableBlockPos cursor, double x, double y, double z, Vector3d local) {
            toShip.transformPosition(x, y, z, local);
            if (local.x < minX - 0.5 || local.x > maxX + 1.5 || local.y < minY - 0.5 || local.y > maxY + 1.5
                    || local.z < minZ - 0.5 || local.z > maxZ + 1.5) {
                return null;
            }
            int bx = floor(local.x), by = floor(local.y), bz = floor(local.z);
            double[] box = cellBox(reader, cursor, bx, by, bz, local.x, local.y, local.z);
            return box != null ? box : cellBox(reader, cursor, bx, by - 1, bz, local.x, local.y, local.z);
        }
    }

    /** Block reads that never load a chunk; terrain readers also never read a shipyard chunk. */
    private static final class Reader {
        final ServerLevel level;
        private final boolean terrain;
        @Nullable
        private LevelChunk chunk;
        private int chunkX, chunkZ;
        private boolean cached;
        long reads;

        Reader(ServerLevel level, boolean terrain) {
            this.level = level;
            this.terrain = terrain;
        }

        BlockState get(int x, int y, int z) {
            reads++;
            if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) return AIR;
            int cx = x >> 4, cz = z >> 4;
            if (!cached || cx != chunkX || cz != chunkZ) {
                chunkX = cx;
                chunkZ = cz;
                cached = true;
                chunk = terrain && VsTyped.chunkInShipyard(level, cx, cz) ? null : level.getChunkSource().getChunkNow(cx, cz);
            }
            if (chunk == null) return AIR;
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            return section.hasOnlyAir() ? AIR : section.getBlockState(x & 15, y & 15, z & 15);
        }
    }

    // ---- publishing --------------------------------------------------------------------------

    private record PairKey(ServerLevel level, long low, long high) {}

    /** This tick's contacts: per level per ship against terrain, and per pair of ships. */
    private static final class Out {
        final Map<ServerLevel, Long2ObjectOpenHashMap<Contacts>> terrain = new LinkedHashMap<>();
        final Map<PairKey, Contacts> pairs = new LinkedHashMap<>();

        Contacts terrain(ServerLevel level, long ship) {
            return terrain.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>()).computeIfAbsent(ship, id -> new Contacts());
        }

        Contacts pair(ServerLevel level, long a, long b) {
            return pairs.computeIfAbsent(new PairKey(level, Math.min(a, b), Math.max(a, b)), k -> new Contacts());
        }

        Map<ServerLevel, List<ShipCollision>> publish() {
            if (terrain.isEmpty() && pairs.isEmpty()) return Map.of();
            Map<ServerLevel, List<ShipCollision>> out = new HashMap<>();
            terrain.forEach((level, ships) -> {
                for (Long2ObjectMap.Entry<Contacts> e : ships.long2ObjectEntrySet()) {
                    List<ShipCollision.Contact> kept = e.getValue().kept(1.0);
                    if (kept.isEmpty()) continue;
                    out.computeIfAbsent(level, l -> new ArrayList<>())
                            .add(new ShipCollision(ShipRef.of(level, e.getLongKey()), null, true, kept));
                    STATS.contacts += kept.size();
                }
            });
            pairs.forEach((key, contacts) -> {
                List<ShipCollision.Contact> towardLow = contacts.kept(1.0);
                if (towardLow.isEmpty()) return;
                ShipRef low = ShipRef.of(key.level(), key.low()), high = ShipRef.of(key.level(), key.high());
                List<ShipCollision> list = out.computeIfAbsent(key.level(), l -> new ArrayList<>());
                list.add(new ShipCollision(low, high, true, towardLow));
                list.add(new ShipCollision(high, low, true, contacts.kept(-1.0)));
                STATS.contacts += towardLow.size();
            });
            out.replaceAll((level, list) -> List.copyOf(list));
            return Map.copyOf(out);
        }
    }

    /** Candidate contacts of one ship or pair, {@link #F} values each. */
    private static final class Contacts {
        final DoubleArrayList v = new DoubleArrayList();
        @Nullable
        private int[] kept;

        void add(double x, double y, double z, double nx, double ny, double nz, double approach, double separation) {
            v.add(x);
            v.add(y);
            v.add(z);
            v.add(nx);
            v.add(ny);
            v.add(nz);
            v.add(approach);
            v.add(separation);
        }

        /** The kept contacts, fastest first, normals times {@code sign}. */
        List<ShipCollision.Contact> kept(double sign) {
            if (kept == null) kept = select();
            ShipCollision.Contact[] out = new ShipCollision.Contact[kept.length];
            for (int j = 0; j < kept.length; j++) {
                int o = kept[j] * F;
                out[j] = new ShipCollision.Contact(new Vec3(v.getDouble(o), v.getDouble(o + 1), v.getDouble(o + 2)),
                        new Vec3(sign * v.getDouble(o + 3), sign * v.getDouble(o + 4), sign * v.getDouble(o + 5)),
                        v.getDouble(o + 6), v.getDouble(o + 7));
            }
            return List.of(out);
        }

        /** Up to {@link #PER_COLLISION}: fastest first, spread among near-equals, none within merge distance. */
        private int[] select() {
            int n = v.size() / F;
            int[] out = new int[Math.min(n, PER_COLLISION)];
            boolean[] covered = new boolean[n];
            int k = 0;
            while (k < out.length) {
                int best = -1;
                for (int i = 0; i < n; i++) {
                    if (!covered[i] && (best < 0 || approach(i) > approach(best))) best = i;
                }
                if (best < 0) break;
                if (k > 0) {
                    double floor = approach(best) * TIE;
                    double far = nearestKept(best, out, k);
                    for (int i = 0; i < n; i++) {
                        if (covered[i] || approach(i) < floor) continue;
                        double d = nearestKept(i, out, k);
                        if (d > far) {
                            far = d;
                            best = i;
                        }
                    }
                }
                out[k++] = best;
                for (int i = 0; i < n; i++) {
                    if (!covered[i] && distanceSqr(i, best) < MERGE_DISTANCE_SQR) covered[i] = true;
                }
            }
            int[] kept = k == out.length ? out : java.util.Arrays.copyOf(out, k);
            // fastest first
            for (int i = 1; i < kept.length; i++) {
                int x = kept[i], j = i - 1;
                while (j >= 0 && approach(kept[j]) < approach(x)) {
                    kept[j + 1] = kept[j];
                    j--;
                }
                kept[j + 1] = x;
            }
            return kept;
        }

        private double nearestKept(int i, int[] kept, int k) {
            double best = Double.POSITIVE_INFINITY;
            for (int j = 0; j < k; j++) best = Math.min(best, distanceSqr(i, kept[j]));
            return best;
        }

        private double approach(int i) {
            return v.getDouble(i * F + 6);
        }

        private double distanceSqr(int i, int j) {
            double dx = v.getDouble(i * F) - v.getDouble(j * F);
            double dy = v.getDouble(i * F + 1) - v.getDouble(j * F + 1);
            double dz = v.getDouble(i * F + 2) - v.getDouble(j * F + 2);
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /** Counters for {@code -Dcamafy.debugCollisions}; server thread. */
    private static final class Stats {
        long ticks, ships, frames, triggers, jumps, overBudget, rebuilds, rebuiltCells, probed, reads, contacts;
        /** Ticks that only watched (no ship slowed down), and those that probed a hull. */
        long quietTicks, quietNanos, quietMaxNanos, busyTicks, busyNanos, busyMaxNanos;
        long detectNanos, maxDetectNanos;

        void tick(long nanos, boolean busy) {
            ticks++;
            if (busy) {
                busyTicks++;
                busyNanos += nanos;
                busyMaxNanos = Math.max(busyMaxNanos, nanos);
            } else {
                quietTicks++;
                quietNanos += nanos;
                quietMaxNanos = Math.max(quietMaxNanos, nanos);
            }
        }

        void reset() {
            ticks = ships = frames = triggers = jumps = overBudget = rebuilds = rebuiltCells = probed = reads = contacts = 0;
            quietTicks = quietNanos = quietMaxNanos = busyTicks = busyNanos = busyMaxNanos = 0;
            detectNanos = maxDetectNanos = 0;
        }

        @Override
        public String toString() {
            if (ticks == 0) return "idle";
            return ticks + " ticks, " + Fmt.num((double) ships / ticks, 1) + " ships/tick, " + frames + " new frames compared, "
                    + triggers + " decelerations (" + jumps + " jumps skipped, " + overBudget + " over budget), "
                    + rebuilds + " surface builds (" + rebuiltCells + " cells), " + probed + " hull blocks probed ("
                    + reads + " block reads), " + contacts + " contacts published | watching only: " + quietTicks
                    + " ticks, " + micros(quietNanos, quietTicks) + " us avg, " + Fmt.num(quietMaxNanos / 1000.0, 1)
                    + " us max | with a deceleration: " + busyTicks + " ticks, " + micros(busyNanos, busyTicks) + " us avg, "
                    + Fmt.num(busyMaxNanos / 1000.0, 1) + " us max (probing " + Fmt.num(maxDetectNanos / 1000.0, 1)
                    + " us max per ship)";
        }

        private static String micros(long nanos, long count) {
            return count == 0 ? "-" : Fmt.num(nanos / 1000.0 / count, 1);
        }
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
