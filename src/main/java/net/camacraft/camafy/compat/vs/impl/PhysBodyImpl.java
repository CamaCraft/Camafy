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

import java.util.Objects;

/**
 * {@link PhysBody} over VS's physics ship. One instance per force attachment, re-bound for
 * each physics step (the physics thread steps one ship at a time), so hooks cost no
 * allocation unless they look up other ships.
 *
 * <p>VS queues force and torque vectors <em>by reference</em> until the step ends, so every
 * apply call hands it a fresh copy; and it throws on non-finite vectors, so those are dropped
 * here (logged once) instead of reaching it.
 *
 * <p>Blame: a caller's bad argument (null) throws before VS is touched, an ordinary exception
 * charged to the hook that passed it. Anything VS itself throws is wrapped in
 * {@link VsFailure}, which switches Camafy's force support off instead of removing the
 * (innocent) hooks one by one.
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

    /** VS failed underneath a hook's call. */
    static final class VsFailure extends RuntimeException {
        VsFailure(Throwable cause) {
            super(cause.toString(), cause);
        }
    }

    private PhysShip ship() {
        PhysShip s = ship;
        if (s == null) throw new IllegalStateException("PhysBody used outside its physics hook call");
        return s;
    }

    @Override
    public long id() {
        PhysShip s = ship();
        try {
            return s.getId();
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public double mass() {
        PhysShip s = ship();
        try {
            return s.getMass();
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public boolean isStatic() {
        PhysShip s = ship();
        try {
            return s.isStatic();
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public double scale() {
        PhysShip s = ship();
        try {
            return VsTyped.scale(s.getTransform());
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d position(Vector3d dest) {
        Objects.requireNonNull(dest, "dest");
        PhysShip s = ship();
        try {
            return dest.set(s.getTransform().getPositionInWorld());
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d velocity(Vector3d dest) {
        Objects.requireNonNull(dest, "dest");
        PhysShip s = ship();
        try {
            return dest.set(s.getVelocity());
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d angularVelocity(Vector3d dest) {
        Objects.requireNonNull(dest, "dest");
        PhysShip s = ship();
        try {
            return dest.set(s.getAngularVelocity());
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d toWorld(Vector3d inOut) {
        Objects.requireNonNull(inOut, "inOut");
        PhysShip s = ship();
        try {
            return s.getTransform().getShipToWorld().transformPosition(inOut);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d toShip(Vector3d inOut) {
        Objects.requireNonNull(inOut, "inOut");
        PhysShip s = ship();
        try {
            return s.getTransform().getWorldToShip().transformPosition(inOut);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d dirToWorld(Vector3d inOut) {
        Objects.requireNonNull(inOut, "inOut");
        PhysShip s = ship();
        try {
            return s.getTransform().getShipToWorldRotation().transform(inOut);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public Vector3d dirToShip(Vector3d inOut) {
        Objects.requireNonNull(inOut, "inOut");
        PhysShip s = ship();
        try {
            return s.getTransform().getShipToWorldRotation().transformInverse(inOut);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    /** VS's inertia tensor is in ship axes, so the axis is taken into ship axes first. */
    @Override
    public double inertiaAbout(Vector3dc worldAxis) {
        Vector3d axis = new Vector3d(Objects.requireNonNull(worldAxis, "worldAxis"));
        PhysShip s = ship();
        try {
            s.getTransform().getShipToWorldRotation().transformInverse(axis);
            Vector3d ia = s.getMomentOfInertia().transform(axis, new Vector3d());
            return Math.max(0.0, ia.dot(axis));
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    /** L = R I Rᵀ ω, with VS's ship-axes tensor I. */
    @Override
    public Vector3d angularMomentum(Vector3d dest) {
        Objects.requireNonNull(dest, "dest");
        PhysShip s = ship();
        try {
            Quaterniondc rotation = s.getTransform().getShipToWorldRotation();
            rotation.transformInverse(dest.set(s.getAngularVelocity()));
            s.getMomentOfInertia().transform(dest);
            return rotation.transform(dest);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public void applyForce(Vector3dc worldForce) {
        Vector3d force = new Vector3d(Objects.requireNonNull(worldForce, "worldForce"));
        PhysShip s = ship();
        if (!finite(force, "force")) return;
        try {
            s.applyWorldForceToBodyPos(force, new Vector3d()); // body origin = centre of mass
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public void applyForceAt(Vector3dc worldForce, Vector3dc worldPoint) {
        Vector3d force = new Vector3d(Objects.requireNonNull(worldForce, "worldForce"));
        Vector3d point = new Vector3d(Objects.requireNonNull(worldPoint, "worldPoint"));
        PhysShip s = ship();
        if (!finite(force, "force") || !finite(point, "point")) return;
        try {
            s.applyWorldForce(force, point);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public void applyForceAtShipPos(Vector3dc worldForce, Vector3dc shipPos) {
        Vector3d force = new Vector3d(Objects.requireNonNull(worldForce, "worldForce"));
        Vector3d point = new Vector3d(Objects.requireNonNull(shipPos, "shipPos"));
        PhysShip s = ship();
        if (!finite(force, "force") || !finite(point, "point")) return;
        try {
            s.applyWorldForceToModelPos(force, point);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    public void applyTorque(Vector3dc worldTorque) {
        Vector3d torque = new Vector3d(Objects.requireNonNull(worldTorque, "worldTorque"));
        PhysShip s = ship();
        if (!finite(torque, "torque")) return;
        try {
            s.applyWorldTorque(torque);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
    }

    @Override
    @Nullable
    public PhysBody other(long shipId) {
        ship();
        PhysShip other;
        try {
            other = level.getShipById(shipId);
        } catch (Throwable t) {
            throw new VsFailure(t);
        }
        return other == null ? null : new PhysBodyImpl().bind(other, level);
    }

    static boolean finite(Vector3dc v, String what) {
        if (v.isFinite()) return true;
        LogOnce.warn(Camafy.LOGGER, "camafy:vs:nonfinite:" + what,
                "Camafy: a non-finite ship {} ({}) was dropped; Valkyrien Skies would have thrown on it", what, v);
        return false;
    }
}
