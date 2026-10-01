package net.camacraft.camafy.compat.vs;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * A ship as the physics thread sees it, during a {@link PhysicsHook} call: live transform and
 * velocity, and the means to push it. Valid only inside that call; don't keep it.
 *
 * <p>Units: world axes, metres, m/s, rad/s, kg, newtons, newton-metres. Forces here are
 * <em>continuous</em>: each call adds that force for this one physics step, so a steady
 * push is applied on every step. Non-finite vectors are ignored (VS would throw on them).
 */
public interface PhysBody {
    long id();

    /** Kilograms: the body VS's physics moves (a scaled ship's scaled mass). */
    double mass();

    /** Static ships ignore forces. */
    boolean isStatic();

    /** Uniform ship-to-world scale (1 for ordinary ships). */
    double scale();

    /** Centre of mass, world space, into {@code dest}. */
    Vector3d position(Vector3d dest);

    /** Linear velocity, m/s, into {@code dest}. */
    Vector3d velocity(Vector3d dest);

    /** Angular velocity, rad/s, world axes, into {@code dest}. */
    Vector3d angularVelocity(Vector3d dest);

    /** A ship-space point to world space, in place. */
    Vector3d toWorld(Vector3d inOut);

    /** A world point to ship space, in place. */
    Vector3d toShip(Vector3d inOut);

    /** A ship-space direction to world axes, rotation only, in place. */
    Vector3d dirToWorld(Vector3d inOut);

    /** A world direction to ship axes, rotation only, in place. */
    Vector3d dirToShip(Vector3d inOut);

    /**
     * Moment of inertia about a world axis through the centre of mass (unit axis), kg·m², of the body VS's physics
     * moves: for a ship scaled with {@code /vs scale}, already the scaled body's (unlike the server side's inertia
     * data, which keeps the blocks' at full size; see {@code ShipRef.physicalMass()}).
     */
    double inertiaAbout(Vector3dc worldAxis);

    /** Angular momentum, world axes, into {@code dest}: the physical one (a scaled ship's, with its scaled inertia). */
    Vector3d angularMomentum(Vector3d dest);

    /** A force at the centre of mass (pure translation). */
    void applyForce(Vector3dc worldForce);

    /** A force at a world point (also turns the ship). */
    void applyForceAt(Vector3dc worldForce, Vector3dc worldPoint);

    /** A force at a ship-space point, e.g. a block position on the hull. */
    void applyForceAtShipPos(Vector3dc worldForce, Vector3dc shipPos);

    /** A torque, world axes. */
    void applyTorque(Vector3dc worldTorque);

    /**
     * Another ship in the same physics world: read its live state freely. Pushing it works, but
     * VS applies each ship's queued forces right after that ship's own hooks run, so a force
     * put on a ship already stepped this physics tick lands one step late. Where exact
     * equal-and-opposite timing matters (stiff ship-to-ship couplings), compute the pair force
     * in both ships' own hook calls and have each apply only its own half.
     */
    @Nullable
    PhysBody other(long shipId);
}
