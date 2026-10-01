package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.fml.ModList;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.primitives.AABBic;
import org.valkyrienskies.core.api.ships.DragController;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.PhysShip;
import org.valkyrienskies.core.api.world.PhysLevel;

import java.lang.reflect.Method;

/**
 * Two corrections to Valkyrien Skies 2.4.11's physics for ships it has scaled ({@code /vs scale}; VS Genesis's
 * space): its physics body is the scaled one (mass times the cube of the scale, inertia times the fifth power),
 * but two things it feeds that body still use the ship's full-size geometry. Measured with a one-block oak ship
 * at 0.25 (harness {@code ship_torque_quarter}, {@code ship_scale_slime}), VS alone, none of our mods acting:
 *
 * <ul>
 *   <li><b>Air drag.</b> VS's drag controller adds up the drag of each exposed face in shipyard units: full-size
 *   areas, applied at full-size lever arms. On a body 1/64 as heavy with 1/1024 the inertia that drag is many
 *   times too strong and its torque more so, and VS applies it explicitly, so once a scaled ship moves or spins
 *   fast enough it overshoots every step: a quarter-scale block given 3 rad/s of spin in free flight span up to
 *   80 rad/s within half a second and flew off sideways, and one rolling over slime (whose friction keeps it
 *   spinning) left the world at 80,000 m/s. With VS's linear drag off it kept its spin exactly. So below scale 1
 *   VS's linear drag is switched off for the ship and replaced here by the drag of the scaled hull (the drag
 *   equation over its projected area times the scale squared, at the centre of mass), never taking out more
 *   than half the ship's speed in one step. VS's lift and rotational drag stay (both stable in the same tests).</li>
 *   <li><b>Forces at a point.</b> {@code applyWorldForceToModelPos} (and {@code applyWorldForce}, which goes
 *   through it) turn the point into a lever arm in shipyard units, so a push at the edge of a quarter-scale ship
 *   turns it four times as hard as it should (measured: 3.17 rad/s where 0.80 is right). Camafy's own forces at a
 *   point ({@code ShipForces}, {@code PhysBody}) go through {@link #applyAtShipPos} instead, which scales the lever
 *   arm, at any scale other than 1.</li>
 * </ul>
 *
 * Only for VS 2.4.11 (the build these were measured on); other builds are left as they are, with a warning.
 * {@code valkyrienSkies.scaledShipFixes} in {@code camafy-common.toml} turns both off.
 */
final class ScaledShipPhysics {
    /** The drag coefficient of the replacement drag (a blunt hull). */
    static final double DRAG_COEFFICIENT = 1.0;
    /** The replacement drag never takes out more than this share of the ship's speed in one step. */
    private static final double MAX_SPEED_SHARE_PER_STEP = 0.5;

    static final boolean VS_BUILD_MATCHES;

    static {
        String version = "";
        try {
            version = ModList.get().getModContainerById("valkyrienskies")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("");
        } catch (Throwable ignored) {
        }
        VS_BUILD_MATCHES = version.startsWith("2.4.11");
        if (!VS_BUILD_MATCHES) {
            Camafy.LOGGER.warn("Camafy: Valkyrien Skies {} isn't the 2.4.11 build its scaled-ship fixes were measured on;"
                    + " scaled ships keep VS's own drag and point forces", version);
        }
    }

    private static volatile Method dragGetter;
    private static volatile boolean dragBroken;

    private ScaledShipPhysics() {}

    static boolean active() {
        return VS_BUILD_MATCHES && CamafyConfig.scaledShipFixes();
    }

    // ---- physics thread --------------------------------------------------------------------

    /** Start of the ship's step: VS's drag off below scale 1 (back on above), and the scaled hull's drag instead. */
    static void step(CamafyForceQueue queue, PhysShip ship, PhysLevel level, double dt) {
        boolean on = active();
        double s = VsTyped.scale(ship.getTransform());
        boolean small = on && s < 1.0 - 1.0e-6;
        if (small != queue.vsDragOff) {
            if (setVsDrag(ship, !small)) queue.vsDragOff = small;
        }
        if (!small || !(dt > 0.0)) return;
        Vector3dc v = ship.getVelocity();
        double speed = v.length();
        if (!(speed > 1.0e-6) || !Double.isFinite(speed)) return;
        double mass = ship.getMass();
        if (!(mass > 0.0) || !Double.isFinite(mass)) return;
        double y = ship.getTransform().getPositionInWorld().y();
        double rho;
        try {
            rho = level.getAerodynamicUtils().getAirDensityForY(y, level.getDimension());
        } catch (Throwable t) {
            rho = 1.225;
        }
        if (!(rho > 0.0) || !Double.isFinite(rho)) return;
        // the hull's projected area across the flow, ship axes: its shipyard box's faces times the scale squared
        Quaterniondc rotation = ship.getTransform().getShipToWorldRotation();
        Vector3d dir = rotation.transformInverse(new Vector3d(v).div(speed));
        double hx = queue.hullX, hy = queue.hullY, hz = queue.hullZ;
        double area = s * s * (Math.abs(dir.x) * hy * hz + Math.abs(dir.y) * hx * hz + Math.abs(dir.z) * hx * hy);
        double force = 0.5 * rho * DRAG_COEFFICIENT * area * speed * speed;
        force = Math.min(force, MAX_SPEED_SHARE_PER_STEP * mass * speed / dt);
        if (!(force > 0.0) || !Double.isFinite(force)) return;
        ship.applyWorldForceToBodyPos(new Vector3d(v).mul(-force / speed), new Vector3d());
    }

    /**
     * A world force at a ship-space point: VS's own call at scale 1 (or with the fixes off), else at the lever arm
     * VS should have used, the shipyard offset from the centre of mass times the scale.
     */
    static void applyAtShipPos(PhysShip ship, Vector3dc force, Vector3dc shipPos) {
        double s = active() ? VsTyped.scale(ship.getTransform()) : 1.0;
        if (Math.abs(s - 1.0) < 1.0e-9 || !(s > 0.0) || !Double.isFinite(s)) {
            ship.applyWorldForceToModelPos(force, shipPos);
            return;
        }
        Vector3d arm = new Vector3d(shipPos).sub(ship.getTransform().getPositionInShip()).mul(s);
        ship.applyWorldForceToBodyPos(force, arm);
    }

    /**
     * The lever arm (world axes, from the centre of mass) that a force at this ship-space point acts at as Camafy
     * applies it: scaled when the fixes are on, the shipyard offset VS uses otherwise.
     */
    static Vector3d worldArm(PhysShip ship, Vector3dc shipPos) {
        double s = active() ? VsTyped.scale(ship.getTransform()) : 1.0;
        if (!(s > 0.0) || !Double.isFinite(s)) s = 1.0;
        Vector3d arm = new Vector3d(shipPos).sub(ship.getTransform().getPositionInShip()).mul(s);
        return ship.getTransform().getShipToWorldRotation().transform(arm);
    }

    /** A world force at a world point, through {@link #applyAtShipPos}. */
    static void applyAtWorldPos(PhysShip ship, Vector3dc force, Vector3dc worldPos) {
        if (!active()) {
            ship.applyWorldForce(force, worldPos);
            return;
        }
        Vector3d shipPos = ship.getTransform().getWorldToShip().transformPosition(new Vector3d(worldPos));
        applyAtShipPos(ship, force, shipPos);
    }

    /** Switches VS's linear drag for the ship; false if it couldn't (then nothing is changed). */
    private static boolean setVsDrag(PhysShip ship, boolean enabled) {
        if (dragBroken) return false;
        try {
            Method getter = dragGetter;
            if (getter == null) {
                getter = ship.getClass().getMethod("getDragController");
                dragGetter = getter;
            }
            Object controller = getter.invoke(ship);
            if (!(controller instanceof DragController drag)) return false;
            if (enabled) {
                drag.enableDrag();
            } else {
                drag.disableDrag();
            }
            return true;
        } catch (Throwable t) {
            dragBroken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:scaled-drag",
                    "Camafy can't reach Valkyrien Skies' drag controller; scaled ships keep VS's own drag: {}", t.toString());
            return false;
        }
    }

    // ---- server thread ---------------------------------------------------------------------

    /** Every second: each scaled ship's shipyard box, for the replacement drag's area. */
    static void serverTick(MinecraftServer server) {
        if (!active() || server.getTickCount() % 20 != 0) return;
        for (ServerLevel level : server.getAllLevels()) {
            VsTyped.forEachLoaded(level, loaded -> {
                if (!(loaded instanceof LoadedServerShip ship)) return;
                double s = VsTyped.scale(ship.getTransform());
                if (!(s < 1.0 - 1.0e-6)) return;
                CamafyForceQueue queue = ForceAttachments.existing(ship);
                AABBic box = ship.getShipAABB();
                if (queue == null || box == null) return;
                queue.hullX = Math.max(1, box.maxX() - box.minX());
                queue.hullY = Math.max(1, box.maxY() - box.minY());
                queue.hullZ = Math.max(1, box.maxZ() - box.minZ());
            });
        }
    }
}
