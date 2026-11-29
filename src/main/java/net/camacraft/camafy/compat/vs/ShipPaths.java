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
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ships that follow nodes: a moving platform, a patrol boat, a hazard sweeping an arena, a ferry, a door that is a
 * ship, a prop that grows. A path names a ship and a list of nodes; a node is a world position and, if it says so, an
 * orientation (yaw, pitch and roll, degrees, Minecraft's conventions on the ship as it was built: yaw 0 keeps its
 * built heading, yaw 90 turns its built south side west, positive pitch noses down) and a scale, with a wait in ticks.
 * While the path runs the ship is flown by force from node to node at a set speed; its orientation and scale are blended
 * from what they were when the leg began to what the node asks, by how far along the leg it is, so a path is a keyframe
 * animation of movement, rotation and size; a node that asks nothing keeps the orientation and scale the ship had.
 * A path may also spin: a constant rate about yaw, pitch and roll (degrees a second) laid over whatever the nodes ask,
 * and a path with a spin and no nodes holds its place and turns forever (a spinning platform, a windmill, a rolling
 * barrel). Modes: {@code LOOP} (round again), {@code BOUNCE} (back and forth) and {@code ONCE} (hold at the last node) and {@code RESTART} (back to the first node by teleport, then again). Riders
 * stand on the ship as on any ship under way: it is moved through Valkyrien Skies' physics, never teleported, except
 * that a scale change is VS's own scaling of the ship in place. Staff set paths up in game with {@code /shippath}
 * ({@link ShipPathCommand}); mods (Game Start's arena ships) through {@link #define}, {@link #start}, {@link #stop}
 * and {@link #remove}, and hear each node reached through {@link ShipPathEvent}. Paths are kept with the world
 * ({@code camafy_ship_paths}).
 *
 * <p>How the ship is moved. Once a game tick, on the server thread, each running path reads its ship, decides whether
 * the current node is reached (within half a block plus a little per m/s of speed), fires the event, pauses or
 * advances, blends the orientation and scale for this moment of the leg, scales the ship if its scale is to change,
 * and writes the target (the node, the speed, the orientation, the dimension's gravity) for the physics thread. Every
 * physics step ({@link ShipForces#registerHook}) the ship gets a force toward a velocity that points at the node,
 * slowing in over the last blocks ({@code speed} at most, {@link #APPROACH} of the distance a second), with the
 * dimension's gravity cancelled so it hovers, capped at {@link #MAX_ACCEL}; and a torque toward the target
 * orientation, from the axis and angle between the two, damped by the spin, sized by the ship's moments of inertia
 * about the world axes (a scaled ship's are a millionth of a full-size one's: a torque sized for a full ship would
 * spin it like a top) and capped at {@link #MAX_ALPHA}. A static ship is set free when its path starts; the force
 * provider is Camafy's single physics hook.
 *
 * <p>Switch: {@code valkyrienSkies.shipPaths} (camafy-common.toml); {@code -Dcamafy.shipPaths=false} for a run. Since
 * 0.1.82; orientation and scale on nodes since 0.1.83.
 */
public final class ShipPaths {
    public static final ResourceLocation KEY = Camafy.id("ship_paths");
    private static final String DATA = "camafy_ship_paths";
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipPaths"));
    /** Fraction of the distance to the node flown a second when closer than speed / APPROACH blocks: the slow-in. */
    static final double APPROACH = 1.5;
    /** Velocity error to acceleration, 1/s. */
    static final double KV = 3.0;
    /** Orientation error (radians) to angular acceleration, 1/s², and its damping, 1/s (about critically damped). */
    static final double KR = 12.0, KW = 7.0;
    static final double MAX_ACCEL = 25.0, MAX_ALPHA = 15.0;
    /** A scale change smaller than this isn't worth scaling the ship for. */
    static final double SCALE_EPSILON = 0.01;
    /** A node with a pose is reached once the ship has taken it, within this angle (degrees) and scale fraction, or after SETTLE_TICKS. */
    static final double POSE_ANGLE = 5.0, POSE_SCALE = 0.02;
    static final int SETTLE_TICKS = 60;
    /** A ship slower than WAKE_BELOW m/s is given a push of WAKE_MPS m/s toward its node every WAKE_EVERY ticks, so physics does not leave it asleep. */
    static final int WAKE_EVERY = 10;
    static final double WAKE_BELOW = 0.1, WAKE_MPS = 0.05;

    /**
     * What a path does at its last node: {@code LOOP} flies on to the first node, {@code BOUNCE} turns round,
     * {@code ONCE} holds, {@code RESTART} puts the ship back at the first node at once (teleported there, at rest, in
     * the first node's pose if it asks one) and runs the path again.
     */
    public enum Mode { LOOP, BOUNCE, ONCE, RESTART }

    /**
     * A node: a world position; the orientation to arrive with as yaw, pitch and roll in degrees ({@code NaN}: keep);
     * the scale to arrive at ({@code NaN}: keep); and ticks to wait there.
     */
    public record Node(double x, double y, double z, double yaw, double pitch, double roll, double scale, int pauseTicks) {
        public static Node at(Vec3 pos, int pauseTicks) {
            return new Node(pos.x, pos.y, pos.z, Double.NaN, Double.NaN, Double.NaN, Double.NaN, pauseTicks);
        }

        public boolean hasRotation() {
            return !Double.isNaN(yaw) || !Double.isNaN(pitch) || !Double.isNaN(roll);
        }

        public boolean hasScale() {
            return !Double.isNaN(scale) && scale > 0.0;
        }

        /** The orientation this node asks for, with an unspecified angle taken as 0. */
        public Quaterniond rotation() {
            return euler(Double.isNaN(yaw) ? 0.0 : yaw, Double.isNaN(pitch) ? 0.0 : pitch, Double.isNaN(roll) ? 0.0 : roll);
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            if (!Double.isNaN(yaw)) t.putDouble("yaw", yaw);
            if (!Double.isNaN(pitch)) t.putDouble("pitch", pitch);
            if (!Double.isNaN(roll)) t.putDouble("roll", roll);
            if (!Double.isNaN(scale)) t.putDouble("scale", scale);
            t.putInt("pause", pauseTicks);
            return t;
        }

        static Node load(CompoundTag t) {
            return new Node(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"),
                    t.contains("yaw") ? t.getDouble("yaw") : Double.NaN, t.contains("pitch") ? t.getDouble("pitch") : Double.NaN,
                    t.contains("roll") ? t.getDouble("roll") : Double.NaN, t.contains("scale") ? t.getDouble("scale") : Double.NaN,
                    t.getInt("pause"));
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
        /** A constant turn laid over the path, degrees a second about yaw (the world's up), pitch and roll; 0 for none. */
        public double spinYaw, spinPitch, spinRoll;
        // the leg under way, taken from the ship when the leg began; not saved (taken again on the next tick)
        @Nullable Quaterniond legRot;
        double legScale = Double.NaN;
        @Nullable Vec3 legFrom;
        /** The spin turned so far, laid over the leg's orientation. */
        @Nullable Quaterniond spun;
        /** Ticks spent at the node waiting for the pose. */
        int settleTicks;

        /** For tests and logs: the leg under way. */
        public String legState() {
            return "legFrom " + legFrom + " legScale " + legScale + " settleTicks " + settleTicks + " spun " + spun;
        }

        public boolean spins() {
            return spinYaw != 0.0 || spinPitch != 0.0 || spinRoll != 0.0;
        }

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
            if (spins()) {
                t.putDouble("spinYaw", spinYaw);
                t.putDouble("spinPitch", spinPitch);
                t.putDouble("spinRoll", spinRoll);
            }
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
            p.spinYaw = t.getDouble("spinYaw");
            p.spinPitch = t.getDouble("spinPitch");
            p.spinRoll = t.getDouble("spinRoll");
            return p;
        }
    }

    /** The latest pose of a flown ship from the physics thread (position, orientation, velocity, spin) and when it was taken. */
    private record PhysPose(double x, double y, double z, double qx, double qy, double qz, double qw, double vx, double vy, double vz,
                            double wx, double wy, double wz, long nanos) {}

    /** What the physics thread flies toward: the node, the speed, the orientation for this moment, gravity. */
    private record Target(double x, double y, double z, double speed, double qx, double qy, double qz, double qw, double gx, double gy, double gz,
                          double wx, double wy, double wz) {}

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
    private static final Map<Long, PhysPose> POSES = new ConcurrentHashMap<>();
    private static @Nullable Data data;
    private static volatile boolean hooked;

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
        if (old != null) forget(old.shipId);
        data.setDirty();
        return p;
    }

    /** Starts a path from its current node; the leg begins from where the ship is, as it is. False with no nodes and no spin. */
    public static boolean start(String name) {
        Path p = get(name);
        if (p == null || (p.nodes.isEmpty() && !p.spins())) return false;
        p.running = true;
        p.pauseLeft = 0;
        p.legRot = null;
        p.legFrom = null;
        p.legScale = Double.NaN;
        p.spun = null;
        if (data != null) data.setDirty();
        return true;
    }

    /** Stops a path; the ship falls free where it is. */
    public static boolean stop(String name) {
        Path p = get(name);
        if (p == null) return false;
        p.running = false;
        forget(p.shipId);
        if (data != null) data.setDirty();
        return true;
    }

    public static boolean remove(String name) {
        if (data == null) return false;
        Path p = data.paths.remove(name.toLowerCase(Locale.ROOT));
        if (p == null) return false;
        forget(p.shipId);
        data.setDirty();
        return true;
    }

    private static void forget(long shipId) {
        TARGETS.remove(shipId);
        POSES.remove(shipId);
    }

    /** Marks a path changed by a caller that edited it in place (nodes, speed, mode). */
    public static void changed(Path p) {
        if (data != null) data.setDirty();
        if (p.index >= p.nodes.size()) p.index = Math.max(0, p.nodes.size() - 1);
    }

    /** An orientation from yaw, pitch and roll in degrees (Minecraft's conventions on the ship as built). */
    public static Quaterniond euler(double yawDegrees, double pitchDegrees, double rollDegrees) {
        return new Quaterniond().rotationY(Math.toRadians(-yawDegrees)).rotateX(Math.toRadians(pitchDegrees)).rotateZ(Math.toRadians(rollDegrees));
    }

    /** A ship's orientation as yaw, pitch and roll in degrees, the inverse of {@link #euler}; null when unresolved. */
    @Nullable
    public static double[] eulerOf(ShipRef ref) {
        Quaterniond q = ref.rotation();
        if (q == null) return null;
        Vector3d angles = q.getEulerAnglesYXZ(new Vector3d());
        return new double[]{-Math.toDegrees(angles.y), Math.toDegrees(angles.x), Math.toDegrees(angles.z)};
    }

    /** The angle in degrees between two orientations. */
    public static double angleBetween(Quaterniondc a, Quaterniondc b) {
        Quaterniond d = new Quaterniond(b).mul(new Quaterniond(a).conjugate());
        double w = Math.min(1.0, Math.abs(d.w));
        return Math.toDegrees(2.0 * Math.acos(w));
    }

    // ---- server side -------------------------------------------------------------------------------------------------

    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        data = SavedDataUtil.getGlobal(server, DATA, Data::load, Data::new);
        TARGETS.clear();
        POSES.clear();
        if (data != null && !data.paths.isEmpty()) Camafy.LOGGER.info("[Camafy] {} ship path(s) loaded", data.paths.size());
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        data = null;
        TARGETS.clear();
        POSES.clear();
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || data == null) return;
        ShipPathView.tick(level);
        if (!available()) {
            if (!TARGETS.isEmpty()) TARGETS.clear();
            if (!POSES.isEmpty()) POSES.clear();
            return;
        }
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return;
        if (!hooked) {
            hooked = true;
            ShipForces.registerHook(KEY, ShipPaths::physicsTick);
        }
        boolean dirty = false;
        for (Path p : data.paths.values()) {
            if (!p.running || !p.dimension.equals(level.dimension()) || (p.nodes.isEmpty() && !p.spins())) continue;
            ShipRef ref = Ships.byId(level, p.shipId);
            if (ref == null || !ref.exists() || !ref.isLoaded()) {
                forget(p.shipId);
                continue;
            }
            Vec3 pos = ref.position();
            Quaterniond rot = ref.rotation();
            double scale = ref.scale();
            if (pos == null || rot == null || Double.isNaN(scale)) continue;
            if (p.legRot == null || p.legFrom == null) {
                // the first tick of a leg (after a start or a node): where the ship is and how it stands, and a pinned ship
                // set free (a schematic of a static ship pastes static; forces do nothing to a static ship)
                p.legRot = rot;
                p.legFrom = pos;
                p.legScale = scale;
                if (ref.isStatic()) ref.setStatic(false);
            }
            double wx = 0, wy = 0, wz = 0;
            if (p.spins()) {
                // the spin turned another tick, laid over the leg's orientation (world yaw first, then pitch and roll),
                // and the rate the controller is to keep
                Quaterniond step = euler(p.spinYaw / 20.0, p.spinPitch / 20.0, p.spinRoll / 20.0);
                p.spun = p.spun == null ? step : step.mul(p.spun);
                wy = Math.toRadians(-p.spinYaw);
                wx = Math.toRadians(p.spinPitch);
                wz = Math.toRadians(p.spinRoll);
            }
            if (p.nodes.isEmpty()) {
                // a spin alone: hold the place and the orientation the path started with, turning
                Quaterniond held = p.spun == null ? p.legRot : new Quaterniond(p.spun).mul(p.legRot);
                Vec3 g0 = ref.gravity();
                if (g0 == null) g0 = new Vec3(0, -10, 0);
                TARGETS.put(p.shipId, new Target(p.legFrom.x, p.legFrom.y, p.legFrom.z, p.speed, held.x, held.y, held.z, held.w, g0.x, g0.y, g0.z, wx, wy, wz));
                continue;
            }
            if (p.index >= p.nodes.size()) p.index = 0;
            Node node = p.nodes.get(p.index);
            double reach = 0.5 + p.speed * 0.15;
            if (p.pauseLeft > 0) {
                if (--p.pauseLeft == 0) {
                    advance(p, ref, pos, rot, scale);
                    dirty = true;
                }
            } else {
                if (pos.distanceToSqr(node.x, node.y, node.z) <= reach * reach && !poseReached(p, node, rot, scale) && p.settleTicks++ < SETTLE_TICKS) {
                    // at the node but not yet in its pose: hold here, the pose target is the node's, until it is taken or 3 s pass
                } else if (pos.distanceToSqr(node.x, node.y, node.z) <= reach * reach) {
                    p.settleTicks = 0;
                    boolean last = p.mode == Mode.ONCE && p.index == p.nodes.size() - 1;
                    MinecraftForge.EVENT_BUS.post(new ShipPathEvent(p.name, p.shipId, p.dimension, p.index, last));
                    if (last) {
                        p.running = false;
                    } else if (node.pauseTicks > 0) {
                        p.pauseLeft = node.pauseTicks;
                    } else {
                        advance(p, ref, pos, rot, scale);
                    }
                    dirty = true;
                }
            }
            Node target = p.nodes.get(Math.min(p.index, p.nodes.size() - 1));
            // how far along the leg the ship is: the blend of orientation and scale
            double t = 1.0;
            Vec3 leg = new Vec3(target.x - p.legFrom.x, target.y - p.legFrom.y, target.z - p.legFrom.z);
            double legLength = leg.length();
            if (legLength > 1.0e-3 && p.pauseLeft == 0) {
                // the distance flown along the leg over the leg less the reach: the pose is complete where the node counts as reached
                double flown = pos.subtract(p.legFrom).dot(leg) / legLength;
                t = Math.max(0.0, Math.min(1.0, flown / Math.max(legLength - reach, 1.0e-3)));
            }
            Quaterniond want = target.hasRotation() ? new Quaterniond(p.legRot).slerp(target.rotation(), t) : new Quaterniond(p.legRot);
            if (p.spun != null) want = new Quaterniond(p.spun).mul(want);
            if (target.hasScale()) {
                double from = Double.isNaN(p.legScale) ? scale : p.legScale;
                double wantScale = from + (target.scale - from) * t;
                if (Math.abs(wantScale - scale) > SCALE_EPSILON) rescale(ref, wantScale);
            }
            if (level.getGameTime() % WAKE_EVERY == 0) keepAwake(level, p, ref, pos, target);
            Vec3 g = ref.gravity();
            if (g == null) g = new Vec3(0, -10, 0);
            TARGETS.put(p.shipId, new Target(target.x, target.y, target.z, p.speed, want.x, want.y, want.z, want.w, g.x, g.y, g.z, wx, wy, wz));
        }
        if (dirty) data.setDirty();
    }

    /**
     * Valkyrien Skies' physics puts a body at rest to sleep and leaves a sleeping body alone until something pushes it,
     * and a force doesn't count as a push (see {@link ShipWake}): a ship that came to rest at a node (the finish of a
     * path, a wait, the turn of a corner) stayed there with the force toward the next node unanswered, so a path
     * that looped ran to its last node and stopped. A ship that is all but at rest is given the smallest impulse,
     * toward the node it is flying to, every {@link #WAKE_EVERY} ticks.
     */
    private static void keepAwake(ServerLevel level, Path p, ShipRef ref, Vec3 pos, Node target) {
        PhysPose pose = POSES.get(p.shipId);
        if (pose != null && pose.vx * pose.vx + pose.vy * pose.vy + pose.vz * pose.vz > WAKE_BELOW * WAKE_BELOW) return;
        double mass = ref.physicalMass();
        if (!(mass > 0.0) || !Double.isFinite(mass)) return;
        Vec3 to = new Vec3(target.x - pos.x, target.y - pos.y, target.z - pos.z);
        double len = to.length();
        Vec3 dir = len > 1.0e-3 ? to.scale(1.0 / len) : new Vec3(0.0, 1.0, 0.0);
        ShipForces.applyImpulse(level, p.shipId, dir.scale(WAKE_MPS * mass), null);
    }

    /** Whether the ship stands in the node's pose (its orientation under the spin, its scale), as far as the node asks one. */
    private static boolean poseReached(Path p, Node node, Quaterniond rot, double scale) {
        if (node.hasRotation()) {
            Quaterniond want = node.rotation();
            if (p.spun != null) want = new Quaterniond(p.spun).mul(want);
            if (angleBetween(rot, want) > POSE_ANGLE) return false;
        }
        return !node.hasScale() || Math.abs(scale - node.scale) <= POSE_SCALE * Math.max(node.scale, 1.0e-3);
    }

    /**
     * Scales the ship through VS's teleport, aimed from the physics thread's latest pose: the server's transform lags a
     * free-running physics thread by up to a step, and a teleport from it every tick held the ship back that step each time
     * (half speed over a leg). The pose is carried forward by the time since that step (none while physics is synchronized
     * with the game tick, when the body waits for it).
     */
    private static void rescale(ShipRef ref, double wantScale) {
        PhysPose pose = POSES.get(ref.id());
        long now = System.nanoTime();
        if (pose == null || now - pose.nanos > 500_000_000L) {
            ref.setScale(wantScale);
            return;
        }
        double dt = net.camacraft.camafy.compat.vs.impl.VsTickRate.isSynchronized() ? 0.0 : (now - pose.nanos) / 1.0e9 + 1.0 / 120.0;
        Vec3 at = new Vec3(pose.x + pose.vx * dt, pose.y + pose.vy * dt, pose.z + pose.vz * dt);
        Quaterniond rot = new Quaterniond(pose.qx, pose.qy, pose.qz, pose.qw);
        double w = Math.sqrt(pose.wx * pose.wx + pose.wy * pose.wy + pose.wz * pose.wz);
        if (w * dt > 1.0e-6) rot = new Quaterniond().rotationAxis(w * dt, pose.wx / w, pose.wy / w, pose.wz / w).mul(rot);
        ref.teleport(at, rot, new Vec3(pose.vx, pose.vy, pose.vz), new Vec3(pose.wx, pose.wy, pose.wz), wantScale);
    }

    private static void advance(Path p, ShipRef ref, Vec3 pos, Quaterniond rot, double scale) {
        int n = p.nodes.size();
        if (p.mode == Mode.RESTART && n > 1 && p.index == n - 1) {
            // the end: the ship is put back at the first node, at rest, and the path runs again from it
            Node first = p.nodes.get(0);
            Quaterniond r = first.hasRotation() ? first.rotation() : rot;
            double s = first.hasScale() ? first.scale() : scale;
            Quaterniond turned = p.spun == null ? r : new Quaterniond(p.spun).mul(r);
            if (ref.teleport(first.pos(), turned, Vec3.ZERO, Vec3.ZERO, s)) {
                POSES.remove(p.shipId);
                p.index = 0;
                p.legFrom = first.pos();
                p.legRot = r;
                p.legScale = s;
                p.settleTicks = 0;
                return;
            }
        }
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
            case RESTART -> p.index = (p.index + 1) % n;
        }
        // the next leg begins from where the ship is now, as it stands
        p.legFrom = pos;
        p.legRot = rot;
        p.legScale = scale;
        p.settleTicks = 0;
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

        // the orientation: the current one from the ship's axes, the error to the target as an axis times an angle
        Vector3d xAxis = ship.dirToWorld(new Vector3d(1, 0, 0));
        Vector3d yAxis = ship.dirToWorld(new Vector3d(0, 1, 0));
        Vector3d zAxis = ship.dirToWorld(new Vector3d(0, 0, 1));
        Quaterniond current = new Quaterniond().setFromNormalized(new Matrix3d(xAxis, yAxis, zAxis));
        Quaterniond error = new Quaterniond(t.qx, t.qy, t.qz, t.qw).mul(current.conjugate(new Quaterniond()));
        if (error.w < 0) error.set(-error.x, -error.y, -error.z, -error.w);
        double sinHalf = Math.sqrt(error.x * error.x + error.y * error.y + error.z * error.z);
        double angle = 2.0 * Math.atan2(sinHalf, Math.max(1.0e-12, error.w));
        double errX = 0, errY = 0, errZ = 0;
        if (sinHalf > 1.0e-9) {
            errX = error.x / sinHalf * angle;
            errY = error.y / sinHalf * angle;
            errZ = error.z / sinHalf * angle;
        }
        Vector3d w = ship.angularVelocity(new Vector3d());
        POSES.put(ship.id(), new PhysPose(p.x, p.y, p.z, current.x, current.y, current.z, current.w, v.x, v.y, v.z, w.x, w.y, w.z, System.nanoTime()));
        double alX = KR * errX + KW * (t.wx - w.x), alY = KR * errY + KW * (t.wy - w.y), alZ = KR * errZ + KW * (t.wz - w.z);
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
