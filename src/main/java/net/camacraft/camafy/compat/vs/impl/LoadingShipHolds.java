package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.primitives.AABBd;
import org.joml.primitives.AABBdc;
import org.joml.primitives.AABBic;
import org.valkyrienskies.core.api.ships.Ship;

/**
 * Valkyrien Skies 2.4.11 holds a body still while it touches a ship that isn't loaded for it
 * ({@code valkyrienSkies.loadingShipsHoldOnlyAtTheirBlocks}). The owner's report: "Every single time a valkyrien skies
 * ship is brought into the world (created) there is a moment where my player's movement completely stops and I am
 * stuck ... It also happens when I delete a ship."
 *
 * <p><b>Cause.</b> VS's {@code EntityShipCollisionUtils.isCollidingWithUnloadedShips} cancels every move of a body
 * ({@code Entity.move}, both sides) and its server sends a player who moves anyway back where it was ("moved while
 * colliding with unloaded ships!": 11 of them in the owner's log at one Shipify) when a ship "intersects" the body that
 * the player's client hasn't confirmed it knows, or whose chunks under the body aren't loaded. Its idea of intersecting
 * is the box of all the ship's shipyard chunks, put in the world: a whole chunk (16 blocks) across and 16 blocks above
 * and below the ship's blocks. A ship is made, and for the round trip in which the client hears of it, loads it and
 * tells the server, and its chunk comes in, everyone within that box was frozen; a one-block ship froze the player who
 * made it from five blocks off. Deleting one did the same while it was half gone.
 *
 * <p><b>Fix.</b> The hold stays where it means something, a body at the ship's own blocks (one that could fall through
 * a deck whose chunk hasn't arrived, a player logging in on a ship): VS's per-ship test is skipped for a ship whose
 * blocks are further from the body than it can move this tick and a quarter block more (the body's box taken into the
 * ship's space, VS's box of the ship's blocks), and for a ship with no blocks at all (one being deleted).
 */
public final class LoadingShipHolds {
    /** Room (world blocks) beyond what the body can move this tick before a ship's blocks are too far to matter. */
    private static final double MARGIN = 0.25;

    /** -Dcamafy.loadingShipHolds=vs keeps VS's own hold for a run (the harness's before/after). */
    private static volatile boolean forcedOff = "vs".equalsIgnoreCase(System.getProperty("camafy.loadingShipHolds"));

    private static volatile int skipped;

    private LoadingShipHolds() {}

    public static boolean enabled() {
        return !forcedOff && CamafyConfig.loadingShipsHoldOnlyAtTheirBlocks();
    }

    /** For tests: VS's own hold (true) or this module's switch (false) for the rest of the session. */
    public static void forceOff(boolean off) {
        forcedOff = off;
    }

    /** How often VS's per-ship hold was skipped (for the harness). */
    public static int skipped() {
        return skipped;
    }

    /** Whether {@code ship}'s blocks are out of {@code entity}'s reach this tick, so the ship can't hold it. */
    public static boolean farFromBlocks(Entity entity, AABBdc entityBox, Ship ship) {
        AABBic blocks = ship.getShipAABB();
        if (blocks == null) {
            // no blocks (VS keeps no box for an empty ship: one being deleted, its blocks already gone): nothing to hold
            skipped++;
            return true;
        }
        double scale = ship.getTransform().getShipToWorldScaling().x();
        if (!(scale > 1.0e-6) || !Double.isFinite(scale)) return false;
        AABBd inShip = new AABBd(entityBox).transform(ship.getWorldToShip());
        if (!inShip.isValid() || !Double.isFinite(inShip.minX) || !Double.isFinite(inShip.maxX)) return false;
        double m = (MARGIN + 2.0 * speed(entity)) / scale;
        // VS's box of the ship's blocks: minimum inclusive, maximum exclusive (block coordinates)
        boolean far = inShip.maxX < blocks.minX() - m || inShip.minX > blocks.maxX() + m
                || inShip.maxY < blocks.minY() - m || inShip.minY > blocks.maxY() + m
                || inShip.maxZ < blocks.minZ() - m || inShip.minZ > blocks.maxZ() + m;
        if (far) skipped++;
        return far;
    }

    /** How far (world blocks) the body moves in a tick: its velocity or its last step, whichever is more. */
    private static double speed(Entity entity) {
        Vec3 v = entity.getDeltaMovement();
        double dx = entity.getX() - entity.xo, dy = entity.getY() - entity.yo, dz = entity.getZ() - entity.zo;
        double step = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double s = Math.max(v.length(), step);
        return Double.isFinite(s) ? Math.min(s, 64.0) : 64.0;
    }
}
