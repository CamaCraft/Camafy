package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.PhysBody;
import net.camacraft.camafy.util.log.LogOnce;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.PhysShip;
import org.valkyrienskies.core.api.world.PhysLevel;

/**
 * {@link PhysBody} over VS's physics ship. One instance per force attachment, re-bound for
 * each physics step (the physics thread steps one ship at a time), so hooks cost no
 * allocation unless they look up other ships.
 *
 * <p>VS queues force and torque vectors <em>by reference</em> until the step ends, so every
 * apply call hands it a fresh copy; and it throws on non-finite vectors, so those are dropped
 * here (logged once) instead of reaching it.
 */
final class PhysBodyImpl implements PhysBody {
    private PhysShip ship;
    private PhysLevel level;

    PhysBodyImpl bind(PhysShip ship, PhysLevel level) {
        this.ship = ship;
        this.level = level;
        return this;
    }

    void unbind() {
        this.ship = null;
        this.level = null;
    }

    @Override
    public long id() {
        return ship.getId();
    }

    @Override
    public double mass() {
        return ship.getMass();
    }

    @Override
    public boolean isStatic() {
        return ship.isStatic();
    }

    @Override
    public double scale() {
        return VsTyped.scale(ship.getTransform());
    }

    @Override
    public Vector3d position(Vector3d dest) {
        return dest.set(ship.getTransform().getPositionInWorld());
    }

    @Override
    public Vector3d velocity(Vector3d dest) {
        return dest.set(ship.getVelocity());
    }

    @Override
    public Vector3d angularVelocity(Vector3d dest) {
        return dest.set(ship.getAngularVelocity());
    }

    @Override
    public Vector3d toWorld(Vector3d inOut) {
        return ship.getTransform().getShipToWorld().transformPosition(inOut);
    }

    @Override
    public Vector3d toShip(Vector3d inOut) {
        return ship.getTransform().getWorldToShip().transformPosition(inOut);
    }

    @Override
    public Vector3d dirToWorld(Vector3d inOut) {
        return ship.getTransform().getShipToWorldRotation().transform(inOut);
    }

    @Override
    public Vector3d dirToShip(Vector3d inOut) {
        return ship.getTransform().getShipToWorldRotation().transformInverse(inOut);
    }

    /** VS's inertia tensor is in ship axes, so the axis is taken into ship axes first. */
    @Override
    public double inertiaAbout(Vector3dc worldAxis) {
        Vector3d axis = ship.getTransform().getShipToWorldRotation().transformInverse(new Vector3d(worldAxis));
        Vector3d ia = ship.getMomentOfInertia().transform(axis, new Vector3d());
        return Math.max(0.0, ia.dot(axis));
    }

    /** L = R I Rᵀ ω, with VS's ship-axes tensor I. */
    @Override
    public Vector3d angularMomentum(Vector3d dest) {
        Quaterniondc rotation = ship.getTransform().getShipToWorldRotation();
        rotation.transformInverse(dest.set(ship.getAngularVelocity()));
        ship.getMomentOfInertia().transform(dest);
        return rotation.transform(dest);
    }

    @Override
    public void applyForce(Vector3dc worldForce) {
        if (finite(worldForce, "force")) ship.applyWorldForceToBodyPos(new Vector3d(worldForce), new Vector3d());
    }

    @Override
    public void applyForceAt(Vector3dc worldForce, Vector3dc worldPoint) {
        if (finite(worldForce, "force") && finite(worldPoint, "point")) {
            ship.applyWorldForce(new Vector3d(worldForce), new Vector3d(worldPoint));
        }
    }

    @Override
    public void applyForceAtShipPos(Vector3dc worldForce, Vector3dc shipPos) {
        if (finite(worldForce, "force") && finite(shipPos, "point")) {
            ship.applyWorldForceToModelPos(new Vector3d(worldForce), new Vector3d(shipPos));
        }
    }

    @Override
    public void applyTorque(Vector3dc worldTorque) {
        if (finite(worldTorque, "torque")) ship.applyWorldTorque(new Vector3d(worldTorque));
    }

    @Override
    @Nullable
    public PhysBody other(long shipId) {
        PhysShip other = level.getShipById(shipId);
        return other == null ? null : new PhysBodyImpl().bind(other, level);
    }

    static boolean finite(Vector3dc v, String what) {
        if (v.isFinite()) return true;
        LogOnce.warn(Camafy.LOGGER, "camafy:vs:nonfinite:" + what,
                "Camafy: a non-finite ship {} ({}) was dropped; Valkyrien Skies would have thrown on it", what, v);
        return false;
    }
}
