package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Ships drift with the water they float in. Valkyrien Skies 2.4.11 floats a hull in water and drags it against the
 * water as if the water stood still, so a raft in a flowing river (Streams Reflowing's rivers, Dynamic Waters', a
 * vanilla stream) stayed where it was (the owner's report, 2026-10-10). The water's own current is what every mod
 * already answers through {@code FluidState.getFlow} (Streams Reflowing imposes its river's direction and speed there;
 * vanilla's flowing water gives its slope), so nothing of those mods is read directly.
 *
 * <p>Two halves, as Flow Fun's liquid buoyancy. Every {@link #SCAN_EVERY} ticks per ship, on the server thread, the
 * hull blocks of every loaded, moving ship whose box touches water (one palette test per chunk section first) are
 * looked at, sampled above {@link #MAX_SAMPLES}: a block whose centre's cell, or the cell under it, is water with a
 * current gets a row with the current there (m/s: the flow vector times {@code valkyrienSkies.currentSpeed}, flat).
 * On the physics thread every step, each row pulls its hull point toward the current: a force of
 * {@code valkyrienSkies.currentDrag} newtons per m/s per block on the difference between the water's velocity and the
 * point's own (flat), the water's drag in the water's frame. Valkyrien Skies' own drag still holds the hull against
 * still water, so a ship settles at most of the current's speed and can still be steered against it. Static ships
 * and a hull out of the water feel nothing; rows older than {@link #STALE_TICKS} are dropped.
 *
 * <p>Switch: {@code valkyrienSkies.shipsDriftInCurrents} (camafy-common.toml).
 */
public final class ShipCurrents {
    private static final ResourceLocation KEY = new ResourceLocation(Camafy.MODID, "currents");
    private static final int SCAN_EVERY = 10;
    private static final int STALE_TICKS = 30;
    private static final int MAX_SAMPLES = 512;
    private static final double MIN_FLOW = 1.0E-3;
    private static final Predicate<BlockState> HULL = state -> !state.isAir() && state.getFluidState().isEmpty();
    private static final Predicate<BlockState> WATER = state -> state.getFluidState().is(FluidTags.WATER);

    private static final Map<Long, Snapshot> SNAPSHOTS = new ConcurrentHashMap<>();
    private static volatile long now;
    private static volatile boolean hooked;

    private ShipCurrents() {}

    /** Ship-space points with the water's velocity there (m/s, world), and the drag per point (N per m/s). */
    private record Snapshot(long madeAt, double[] sx, double[] sy, double[] sz, double[] cx, double[] cz, double drag) {}

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return; // frozen (/tick)
        if (!CamafyConfig.shipsDriftInCurrents()) {
            if (!SNAPSHOTS.isEmpty()) SNAPSHOTS.clear();
            return;
        }
        if (!Ships.available() || !ShipForces.available()) return;
        if (!hooked) {
            hooked = true;
            ShipForces.registerHook(KEY, ShipCurrents::physicsTick);
        }
        long time = level.getGameTime();
        now = time;
        Ships.forEachLoaded(level, ref -> {
            if (Math.floorMod(time + ref.id(), SCAN_EVERY) != 0) return;
            try {
                scan(level, ref, time);
            } catch (RuntimeException e) {
                SNAPSHOTS.remove(ref.id()); // a ship half unloaded this tick: next time
            }
        });
    }

    static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel) SNAPSHOTS.clear();
    }

    private static void scan(ServerLevel level, ShipRef ref, long time) {
        long id = ref.id();
        AABB box = ref.worldAabb();
        BoundingBox bounds = ref.shipyardBlocks();
        if (box == null || bounds == null || ref.isStatic() || !anyWaterIn(level, box.expandTowards(0.0, -1.0, 0.0))) {
            SNAPSHOTS.remove(id);
            return;
        }
        long volume = (long) bounds.getXSpan() * bounds.getYSpan() * bounds.getZSpan();
        int stride = (int) Math.max(1, (volume + MAX_SAMPLES - 1) / MAX_SAMPLES);
        double scale = ref.scale();
        double speedPerFlow = CamafyConfig.currentSpeed();
        double drag = CamafyConfig.currentDrag() * scale * scale * stride;
        List<double[]> rows = new ArrayList<>();
        int[] counter = {0};
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        ref.forEachBlock(HULL, (shipPos, state) -> {
            if (stride > 1 && (counter[0]++ % stride) != 0) return;
            Vec3 world = ref.toWorld(Vec3.atCenterOf(shipPos));
            cell.set(Mth.floor(world.x), Mth.floor(world.y), Mth.floor(world.z));
            if (!level.hasChunk(cell.getX() >> 4, cell.getZ() >> 4)) return;
            FluidState fluid = level.getFluidState(cell);
            if (!fluid.is(FluidTags.WATER)) {
                // a hull block floating on the surface: its centre is above the water, the water is under it
                cell.move(0, -1, 0);
                fluid = level.getFluidState(cell);
                if (!fluid.is(FluidTags.WATER)) return;
            }
            Vec3 flow = fluid.getFlow(level, cell);
            double fx = flow.x * speedPerFlow, fz = flow.z * speedPerFlow;
            if (fx * fx + fz * fz < MIN_FLOW * MIN_FLOW) return;
            rows.add(new double[]{shipPos.getX() + 0.5, shipPos.getY() + 0.5, shipPos.getZ() + 0.5, fx, fz});
        });
        if (rows.isEmpty()) {
            SNAPSHOTS.remove(id);
            return;
        }
        int n = rows.size();
        double[] sx = new double[n], sy = new double[n], sz = new double[n], cx = new double[n], cz = new double[n];
        for (int i = 0; i < n; i++) {
            double[] r = rows.get(i);
            sx[i] = r[0]; sy[i] = r[1]; sz[i] = r[2]; cx[i] = r[3]; cz[i] = r[4];
        }
        SNAPSHOTS.put(id, new Snapshot(time, sx, sy, sz, cx, cz, drag));
    }

    /** The physics thread: each row's hull point pulled toward the water's velocity there (flat). */
    private static void physicsTick(PhysBody ship, double dt) {
        Snapshot snap = SNAPSHOTS.get(ship.id());
        if (snap == null || ship.isStatic()) return;
        if (now - snap.madeAt > STALE_TICKS) {
            SNAPSHOTS.remove(ship.id(), snap);
            return;
        }
        Vector3d centre = ship.position(new Vector3d());
        Vector3d v = ship.velocity(new Vector3d());
        Vector3d w = ship.angularVelocity(new Vector3d());
        Vector3d point = new Vector3d();
        Vector3d shipPoint = new Vector3d();
        Vector3d force = new Vector3d();
        // no more than takes the hull to the current's speed in one step, whatever the config says: never an overshoot
        double massPerRow = ship.mass() / snap.sx.length;
        double cap = dt > 0.0 && massPerRow > 0.0 ? massPerRow / dt : Double.MAX_VALUE;
        double k = Math.min(snap.drag, cap);
        for (int i = 0; i < snap.sx.length; i++) {
            shipPoint.set(snap.sx[i], snap.sy[i], snap.sz[i]);
            point.set(shipPoint);
            ship.toWorld(point);
            double rx = point.x - centre.x, ry = point.y - centre.y, rz = point.z - centre.z;
            double vx = v.x + (w.y * rz - w.z * ry);
            double vz = v.z + (w.x * ry - w.y * rx);
            force.set((snap.cx[i] - vx) * k, 0.0, (snap.cz[i] - vz) * k);
            if (force.isFinite() && force.lengthSquared() > 0.0) ship.applyForceAtShipPos(force, shipPoint);
        }
    }

    /** Whether any chunk section the box touches holds water (one palette test per section). */
    static boolean anyWaterIn(ServerLevel level, AABB box) {
        int minX = Mth.floor(box.minX) >> 4, maxX = Mth.floor(box.maxX) >> 4;
        int minZ = Mth.floor(box.minZ) >> 4, maxZ = Mth.floor(box.maxZ) >> 4;
        int minY = Math.max(level.getMinBuildHeight(), Mth.floor(box.minY));
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(box.maxY));
        if (maxY < minY) return false;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int index = 0; index < sections.length; index++) {
                    int baseY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(index));
                    if (baseY + 15 < minY || baseY > maxY) continue;
                    LevelChunkSection section = sections[index];
                    if (section != null && !section.hasOnlyAir() && section.maybeHas(WATER)) return true;
                }
            }
        }
        return false;
    }

    /** For tests and the harness: the rows a ship has right now (0: none). */
    public static int rowsOf(Level level, long shipId) {
        Snapshot s = SNAPSHOTS.get(shipId);
        return s == null ? 0 : s.sx.length;
    }
}
