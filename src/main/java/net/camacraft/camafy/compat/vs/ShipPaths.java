package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.data.SavedDataUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ships that follow nodes: a moving platform, a patrol boat, a hazard sweeping an arena, a ferry. A path names a ship
 * and a list of world positions; while it runs, the ship is flown from node to node at a set speed, held level, keeping
 * the heading it had when the path started (or the heading a node asks for), and pausing at a node for as long as the
 * node says. Modes: {@code LOOP} (round again), {@code BOUNCE} (back and forth) and {@code ONCE} (hold at the last
 * node). Riders stand on the ship as on any ship under way: the ship is moved by forces through Valkyrien Skies'
 * physics, never teleported. Staff set paths up in game with {@code /shippath} ({@link ShipPathCommand}); mods (Game
 * Start's arena ships) through {@link #define}, {@link #start}, {@link #stop} and {@link #remove}, and hear each node
 * reached through {@link ShipPathEvent}. Paths are kept with the world ({@code camafy_ship_paths}).
 *
 * <p>How the ship is moved. Once a game tick, on the server thread, each running path reads its ship's position,
 * decides whether the current node is reached (within half a block plus a little per m/s of speed), fires the event,
 * pauses or advances, and writes the ship's target (the node, the speed, the heading to hold, the dimension's gravity)
 * for the physics thread. Every physics step ({@link ShipForces#registerHook}) the ship gets a force toward a velocity
 * that points at the node, slowing in over the last blocks ({@code speed} at most, {@link #APPROACH} of the distance a
 * second), with the dimension's gravity cancelled so it hovers, capped at {@link #MAX_ACCEL}; and a torque that
 * rights it and holds the heading, sized by its moments of inertia about the world axes (a scaled ship's are a
 * millionth of a full-size one's: a torque sized for a full ship would spin it like a top) and capped at
 * {@link #MAX_ALPHA}. Static ships are left alone; the force provider is Camafy's single physics hook.
 *
 * <p>Switch: {@code valkyrienSkies.shipPaths} (camafy-common.toml); {@code -Dcamafy.shipPaths=false} for a run. Since
 * 0.1.82.
 */
public final class ShipPaths {
    public static final ResourceLocation KEY = Camafy.id("ship_paths");
    private static final String DATA = "camafy_ship_paths";
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipPaths"));
    /** Fraction of the distance to the node flown a second when closer than speed / APPROACH blocks: the slow-in. */
    static final double APPROACH = 1.5;
    /** Velocity error to acceleration, 1/s. */
    static final double KV = 3.0;
    /** Attitude error (radians) to angular acceleration, 1/s², and its damping, 1/s (about critically damped). */
    static final double KR = 12.0, KW = 7.0;
    static final double MAX_ACCEL = 25.0, MAX_ALPHA = 15.0;

    public enum Mode { LOOP, BOUNCE, ONCE }

    /** A node: a world position, the heading to arrive with ({@code NaN}: keep), and ticks to wait there. */
    public record Node(double x, double y, double z, double yaw, int pauseTicks) {
        public static Node at(Vec3 pos, int pauseTicks) {
            return new Node(pos.x, pos.y, pos.z, Double.NaN, pauseTicks);
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            if (!Double.isNaN(yaw)) t.putDouble("yaw", yaw);
            t.putInt("pause", pauseTicks);
            return t;
        }

        static Node load(CompoundTag t) {
            return new Node(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.contains("yaw") ? t.getDouble("yaw") : Double.NaN, t.getInt("pause"));
        }

        public Vec3 pos() {
            return new Vec3(x, y, z);
        }
    }

    /** A path and where its ship is on it. Server thread. */
    public static final class Path {
        public final String name;
        public long shipId;
        public ResourceKey<Level> dimension;
        public final List<Node> nodes = new ArrayList<>();
        public Mode mode = Mode.LOOP;
        /** Metres a second. */
        public double speed = 4.0;
        public boolean running;
        public int index;
        public int direction = 1;
        public int pauseLeft;
        /** The heading held between nodes (the ship's +X axis's angle in the XZ plane, radians); NaN until started. */
        public double holdYaw = Double.NaN;

        Path(String name, long shipId, ResourceKey<Level> dimension) {
            this.name = name;
            this.shipId = shipId;
            this.dimension = dimension;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.putLong("ship", shipId);
            t.putString("dim", dimension.location().toString());
            ListTag list = new ListTag();
            for (Node n : nodes) list.add(n.save());
            t.put("nodes", list);
            t.putString("mode", mode.name());
            t.putDouble("speed", speed);
            t.putBoolean("running", running);
            t.putInt("index", index);
            t.putInt("direction", direction);
            t.putInt("pauseLeft", pauseLeft);
            if (!Double.isNaN(holdYaw)) t.putDouble("holdYaw", holdYaw);
            return t;
        }

        static Path load(CompoundTag t) {
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("dim"));
            Path p = new Path(t.getString("name"), t.getLong("ship"),
                    ResourceKey.create(Registries.DIMENSION, dim == null ? new ResourceLocation("minecraft", "overworld") : dim));
            for (Tag n : t.getList("nodes", Tag.TAG_COMPOUND)) p.nodes.add(Node.load((CompoundTag) n));
            try {
                p.mode = Mode.valueOf(t.getString("mode"));
            } catch (IllegalArgumentException e) {
                p.mode = Mode.LOOP;
            }
            p.speed = t.contains("speed") ? t.getDouble("speed") : 4.0;
            p.running = t.getBoolean("running");
            p.index = t.getInt("index");
            p.direction = t.getInt("direction") == 0 ? 1 : t.getInt("direction");
            p.pauseLeft = t.getInt("pauseLeft");
            p.holdYaw = t.contains("holdYaw") ? t.getDouble("holdYaw") : Double.NaN;
            return p;
        }
    }

    /** What the physics thread flies toward. */
    private record Target(double x, double y, double z, double speed, double yaw, double gx, double gy, double gz) {}

    private static final class Data extends SavedData {
        final Map<String, Path> paths = new LinkedHashMap<>();

        static Data load(CompoundTag tag) {
            Data d = new Data();
            for (Tag t : tag.getList("paths", Tag.TAG_COMPOUND)) {
                Path p = Path.load((CompoundTag) t);
                d.paths.put(p.name, p);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Path p : paths.values()) list.add(p.save());
            tag.put("paths", list);
            return tag;
        }
    }

    private static final Map<Long, Target> TARGETS = new ConcurrentHashMap<>();
    private static @Nullable Data data;
    private static volatile boolean hooked;
    private static volatile boolean off;

    private ShipPaths() {}

    // ---- API ---------------------------------------------------------------------------------------------------------

    /** Whether paths can run here: VS and its force hook present and the switch on. */
    public static boolean available() {
        return !FORCED_OFF && CamafyConfig.shipPaths() && Ships.available() && ShipForces.available();
    }

    public static Collection<Path> all() {
        return data == null ? List.of() : Collections.unmodifiableCollection(data.paths.values());
    }

    @Nullable
    public static Path get(String name) {
        return data == null ? null : data.paths.get(name.toLowerCase(Locale.ROOT));
    }

    /**
     * Defines (or replaces) a path for a ship: its nodes, mode and speed; stopped until {@link #start}. Server thread.
     * Null when paths are unavailable or the name is empty.
     */
    @Nullable
    public static Path define(ServerLevel level, long shipId, String name, List<Node> nodes, Mode mode, double speed) {
        if (data == null || name == null || name.isBlank()) return null;
        String key = name.toLowerCase(Locale.ROOT);
        Path p = new Path(key, shipId, level.dimension());
        p.nodes.addAll(nodes);
        p.mode = mode == null ? Mode.LOOP : mode;
        p.speed = Math.max(0.1, speed);
        Path old = data.paths.put(key, p);
        if (old != null) TARGETS.remove(old.shipId);
        data.setDirty();
        return p;
    }

    /** Starts a path from its current node, holding the heading the ship has now. False if it has no nodes or no ship. */
    public static boolean start(String name) {
        Path p = get(name);
        if (p == null || p.nodes.isEmpty()) return false;
        p.running = true;
        p.pauseLeft = 0;
        p.holdYaw = Double.NaN; // taken from the ship on its next tick
        if (data != null) data.setDirty();
        return true;
    }

    /** Stops a path; the ship falls free. */
    public static boolean stop(String name) {
        Path p = get(name);
        if (p == null) return false;
        p.running = false;
        TARGETS.remove(p.shipId);
        if (data != null) data.setDirty();
        return true;
    }

    public static boolean remove(String name) {
        if (data == null) return false;
        Path p = data.paths.remove(name.toLowerCase(Locale.ROOT));
        if (p == null) return false;
        TARGETS.remove(p.shipId);
        data.setDirty();
        return true;
    }

    /** Marks a path changed by a caller that edited it in place (nodes, speed, mode). */
    public static void changed(Path p) {
        if (data != null) data.setDirty();
        if (p.index >= p.nodes.size()) p.index = Math.max(0, p.nodes.size() - 1);
    }

    /** The ship's heading in the convention paths hold: the angle of its +X axis in the XZ plane, radians. */
    public static double headingOf(ShipRef ref) {
        Vec3 ax = ref.vectorToWorld(new Vec3(1, 0, 0));
        return Math.atan2(ax.z, ax.x);
    }

    // ---- server side -------------------------------------------------------------------------------------------------

    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        data = SavedDataUtil.getGlobal(server, DATA, Data::load, Data::new);
        TARGETS.clear();
        if (data != null && !data.paths.isEmpty()) Camafy.LOGGER.info("[Camafy] {} ship path(s) loaded", data.paths.size());
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        data = null;
        TARGETS.clear();
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || data == null) return;
        if (!available()) {
            if (!TARGETS.isEmpty()) TARGETS.clear();
            return;
        }
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return;
        if (!hooked) {
            hooked = true;
            ShipForces.registerHook(KEY, ShipPaths::physicsTick);
        }
        boolean dirty = false;
        for (Path p : data.paths.values()) {
            if (!p.running || !p.dimension.equals(level.dimension()) || p.nodes.isEmpty()) continue;
            ShipRef ref = Ships.byId(level, p.shipId);
            if (ref == null || !ref.exists() || !ref.isLoaded()) {
                TARGETS.remove(p.shipId);
                continue;
            }
            if (Double.isNaN(p.holdYaw)) {
                // the first tick after a start: the heading to hold, and a pinned ship set free (a schematic of a
                // static ship pastes static; forces do nothing to a static ship)
                p.holdYaw = headingOf(ref);
                if (ref.isStatic()) ref.setStatic(false);
                dirty = true;
            }
            if (p.index >= p.nodes.size()) p.index = 0;
            Node node = p.nodes.get(p.index);
            Vec3 pos = ref.position();
            if (p.pauseLeft > 0) {
                if (--p.pauseLeft == 0) {
                    advance(p);
                    dirty = true;
                }
            } else {
                double reach = 0.5 + p.speed * 0.15;
                if (pos.distanceToSqr(node.x, node.y, node.z) <= reach * reach) {
                    boolean last = p.mode == Mode.ONCE && p.index == p.nodes.size() - 1;
                    MinecraftForge.EVENT_BUS.post(new ShipPathEvent(p.name, p.shipId, p.dimension, p.index, last));
                    if (last) {
                        p.running = false;
                    } else if (node.pauseTicks > 0) {
                        p.pauseLeft = node.pauseTicks;
                    } else {
                        advance(p);
                    }
                    dirty = true;
                }
            }
            Node target = p.nodes.get(Math.min(p.index, p.nodes.size() - 1));
            if (!Double.isNaN(target.yaw)) p.holdYaw = Math.toRadians(target.yaw);
            Vec3 g = ref.gravity();
            TARGETS.put(p.shipId, new Target(target.x, target.y, target.z, p.speed, p.holdYaw, g.x, g.y, g.z));
        }
        if (dirty) data.setDirty();
    }

    private static void advance(Path p) {
        int n = p.nodes.size();
        switch (p.mode) {
            case LOOP -> p.index = (p.index + 1) % n;
            case BOUNCE -> {
                if (n == 1) return;
                int next = p.index + p.direction;
                if (next >= n || next < 0) {
                    p.direction = -p.direction;
                    next = p.index + p.direction;
                }
                p.index = Math.max(0, Math.min(n - 1, next));
            }
            case ONCE -> p.index = Math.min(n - 1, p.index + 1);
        }
    }

    // ---- the physics thread ------------------------------------------------------------------------------------------

    private static void physicsTick(PhysBody ship, double dt) {
        Target t = TARGETS.get(ship.id());
        if (t == null || ship.isStatic()) return;
        double m = ship.mass();
        if (!(m > 0.0)) return;
        Vector3d p = ship.position(new Vector3d());
        Vector3d v = ship.velocity(new Vector3d());
        double ex = t.x - p.x, ey = t.y - p.y, ez = t.z - p.z;
        double dist = Math.sqrt(ex * ex + ey * ey + ez * ez);
        double want = Math.min(t.speed, dist * APPROACH);
        double vdx = 0, vdy = 0, vdz = 0;
        if (dist > 1.0e-6) {
            vdx = ex / dist * want;
            vdy = ey / dist * want;
            vdz = ez / dist * want;
        }
        double ax = (vdx - v.x) * KV - t.gx;
        double ay = (vdy - v.y) * KV - t.gy;
        double az = (vdz - v.z) * KV - t.gz;
        double a = Math.sqrt(ax * ax + ay * ay + az * az);
        if (a > MAX_ACCEL) {
            double s = MAX_ACCEL / a;
            ax *= s;
            ay *= s;
            az *= s;
        }
        Vector3d force = new Vector3d(ax * m, ay * m, az * m);
        if (force.isFinite()) ship.applyForce(force);

        // right the ship and hold its heading: the error as a rotation vector (small angles)
        Vector3d up = ship.dirToWorld(new Vector3d(0, 1, 0));
        Vector3d fwd = ship.dirToWorld(new Vector3d(1, 0, 0));
        double errX = -up.z, errZ = up.x, errY = 0.0;
        if (!Double.isNaN(t.yaw)) {
            double cur = Math.atan2(fwd.z, fwd.x);
            double d = t.yaw - cur;
            while (d > Math.PI) d -= 2 * Math.PI;
            while (d < -Math.PI) d += 2 * Math.PI;
            errY = -d;
        }
        Vector3d w = ship.angularVelocity(new Vector3d());
        double alX = KR * errX - KW * w.x, alY = KR * errY - KW * w.y, alZ = KR * errZ - KW * w.z;
        double al = Math.sqrt(alX * alX + alY * alY + alZ * alZ);
        if (al > MAX_ALPHA) {
            double s = MAX_ALPHA / al;
            alX *= s;
            alY *= s;
            alZ *= s;
        }
        double ix = ship.inertiaAbout(new Vector3d(1, 0, 0)), iy = ship.inertiaAbout(new Vector3d(0, 1, 0)), iz = ship.inertiaAbout(new Vector3d(0, 0, 1));
        Vector3d torque = new Vector3d(alX * ix, alY * iy, alZ * iz);
        if (torque.isFinite()) ship.applyTorque(torque);
    }

    /** For tests: whether a ship is being flown now. */
    public static boolean isFlying(long shipId) {
        return TARGETS.containsKey(shipId);
    }
}
