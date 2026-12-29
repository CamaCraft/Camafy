package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Vector3dc;
import org.joml.primitives.AABBdc;
import org.joml.primitives.AABBic;
import org.valkyrienskies.core.api.ships.LoadedServerShip;

import java.util.ArrayList;
import java.util.List;

/**
 * What the {@link ContactGovernor} needs from the server thread, every tick, for each loaded, non-static ship:
 *
 * <ul>
 *   <li><b>Whether it is in reach of something</b>, when Valkyrien Skies reports no collisions itself (its default
 *   backend, Krunch classic, fires no collision events at all; see {@code ShipCollisions}): its world box, grown
 *   by {@link #REACH} metres, overlaps another ship's world box or reaches down to the terrain's surface under it
 *   (the motion-blocking heightmap, sampled over its footprint, at most 289 columns a ship). Such a ship is judged
 *   for the next {@link #MARK_TICKS} ticks. A ship below the surface (in a cave, under an overhang) counts as in
 *   reach. Coarse on purpose: a ship flying low over the ground is judged too, which only matters if it gains
 *   more than the governor's margin in one step there; a ship high in the air or out in space never is.</li>
 *   <li><b>Which ships could reach it</b> before the next check: those within {@link #REACH} plus the distance
 *   the two can close in {@link #LOOKAHEAD_SECONDS} at their speeds. Their energy joins its budget, so a fast
 *   ship striking it between two checks can hand it that energy.</li>
 *   <li><b>Its hull radius</b> (the farthest corner of its shipyard box from the centre of mass, at its scale),
 *   for the spin margin.</li>
 * </ul>
 *
 * Server thread only.
 */
final class ContactProximity {
    /** How far around a ship's world box counts as in reach (m). */
    static final double REACH = 0.5;
    /** Ticks a mark lasts. */
    static final int MARK_TICKS = 2;
    /** How far ahead (s) ships that could strike each other before the next check are looked for. */
    static final double LOOKAHEAD_SECONDS = 0.15;
    /** Columns sampled per footprint side, at most. */
    private static final int MAX_SIDE_SAMPLES = 17;
    /** Ship ids named in a log label, at most. */
    private static final int MAX_LABEL_SHIPS = 3;
    private static final CamafyForceQueue[] NONE = new CamafyForceQueue[0];

    private ContactProximity() {}

    static void serverTick(MinecraftServer server) {
        if (!CamafyConfig.contactGovernor()) return;
        long tick = server.getTickCount();
        for (ServerLevel level : server.getAllLevels()) {
            List<LoadedServerShip> ships = new ArrayList<>();
            List<AABBdc> boxes = new ArrayList<>();
            VsTyped.forEachLoaded(level, loaded -> {
                if (!(loaded instanceof LoadedServerShip ship)) return;
                AABBdc box = ship.getWorldAABB();
                if (box == null) return;
                ships.add(ship);
                boxes.add(box);
            });
            int n = ships.size();
            if (n == 0) continue;
            CamafyForceQueue[] queues = new CamafyForceQueue[n];
            double[] speeds = new double[n];
            for (int i = 0; i < n; i++) {
                queues[i] = ForceAttachments.existing(ships.get(i));
                Vector3dc v = ships.get(i).getVelocity();
                double speed = v == null ? 0.0 : v.length();
                speeds[i] = Double.isFinite(speed) ? speed : 0.0;
            }
            List<CamafyForceQueue> near = new ArrayList<>();
            StringBuilder label = new StringBuilder();
            for (int i = 0; i < n; i++) {
                CamafyForceQueue queue = queues[i];
                LoadedServerShip ship = ships.get(i);
                if (queue == null || ship.isStatic()) continue;
                near.clear();
                label.setLength(0);
                AABBdc box = boxes.get(i);
                boolean reach = false;
                int named = 0;
                for (int j = 0; j < n; j++) {
                    if (j == i) continue;
                    // ships held together by joints (a phys-bearing rotor in its ship) are one machine: its motor
                    // turning the rotor is no contact handing it energy
                    if (net.camacraft.camafy.compat.vs.Ships.joined(level, ship.getId(), ships.get(j).getId())) continue;
                    double gap = gap(box, boxes.get(j));
                    if (gap <= REACH) {
                        reach = true;
                        if (named++ < MAX_LABEL_SHIPS) label.append(label.length() == 0 ? "" : ", ").append("ship ").append(ships.get(j).getId());
                    }
                    if (gap <= REACH + (speeds[i] + speeds[j]) * LOOKAHEAD_SECONDS && queues[j] != null) near.add(queues[j]);
                }
                if (inReachOfTerrain(level, box)) {
                    reach = true;
                    label.append(label.length() == 0 ? "" : ", ").append("terrain");
                }
                queue.neighbours = near.isEmpty() ? NONE : near.toArray(NONE);
                queue.hullRadius = hullRadius(ship);
                queue.jointed = jointed(level, ship.getId());
                if (reach) {
                    queue.reachLabel = label.toString();
                    queue.inReachUntilTick = tick + MARK_TICKS;
                }
            }
        }
    }

    /**
     * Whether Valkyrien Skies holds the ship with any joint (to the ground or to another ship): a Clockwork bearing, a
     * hinge, a rope, Camafy's glue. False when that can't be read.
     */
    private static boolean jointed(ServerLevel level, long id) {
        if (ContactGovernor.JUDGE_JOINTED_SHIPS) return false;
        try {
            java.util.Set<Integer> joints = org.valkyrienskies.mod.common.ValkyrienSkiesMod
                    .getOrCreateGTPA(VsTyped.dimensionId(level)).getJointsFromShip(id);
            return joints != null && !joints.isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    /** How far apart two boxes are along the axis that separates them most (m); 0 or less when they overlap. */
    private static double gap(AABBdc a, AABBdc b) {
        double dx = Math.max(b.minX() - a.maxX(), a.minX() - b.maxX());
        double dy = Math.max(b.minY() - a.maxY(), a.minY() - b.maxY());
        double dz = Math.max(b.minZ() - a.maxZ(), a.minZ() - b.maxZ());
        return Math.max(dx, Math.max(dy, dz));
    }

    /** The farthest corner of the ship's shipyard box from its centre of mass, at its scale (m); 0 if unknown. */
    private static double hullRadius(LoadedServerShip ship) {
        try {
            AABBic box = ship.getShipAABB();
            if (box == null) return 0.0;
            Vector3dc c = ship.getTransform().getPositionInShip();
            double s = VsTyped.scale(ship.getTransform());
            if (!(s > 0.0) || !Double.isFinite(s)) s = 1.0;
            double dx = Math.max(Math.abs(box.minX() - c.x()), Math.abs(box.maxX() - c.x()));
            double dy = Math.max(Math.abs(box.minY() - c.y()), Math.abs(box.maxY() - c.y()));
            double dz = Math.max(Math.abs(box.minZ() - c.z()), Math.abs(box.maxZ() - c.z()));
            double r = Math.sqrt(dx * dx + dy * dy + dz * dz) * s;
            return Double.isFinite(r) ? r : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** Whether a ship's world box reaches down to the terrain's surface under it (or is below it). */
    private static boolean inReachOfTerrain(ServerLevel level, AABBdc b) {
        double minX = b.minX() - REACH, minY = b.minY() - REACH, minZ = b.minZ() - REACH;
        double maxX = b.maxX() + REACH, maxZ = b.maxZ() + REACH;
        // a ship flung out of the world has no land under it, and counting blocks up to the largest number never ends
        double edge = Level.MAX_LEVEL_SIZE;
        if (!(minX > -edge && maxX < edge && minZ > -edge && maxZ < edge)) return false;
        int x0 = (int) Math.floor(minX), x1 = (int) Math.floor(maxX);
        int z0 = (int) Math.floor(minZ), z1 = (int) Math.floor(maxZ);
        int strideX = Math.max(1, (x1 - x0) / (MAX_SIDE_SAMPLES - 1) + 1);
        int strideZ = Math.max(1, (z1 - z0) / (MAX_SIDE_SAMPLES - 1) + 1);
        for (int x = x0; x <= x1 + strideX - 1; x += strideX) {
            int cx = Math.min(x, x1);
            for (int z = z0; z <= z1 + strideZ - 1; z += strideZ) {
                int cz = Math.min(z, z1);
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx >> 4, cz >> 4);
                if (chunk == null) continue;
                int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, cx & 15, cz & 15) + 1;
                if (minY <= surface) return true;
            }
        }
        return false;
    }
}
