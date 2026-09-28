package net.camacraft.camafy.compat.vs;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * One joint made by {@link ShipJoints}: a ship held to another ship, or to the ground, at one
 * point. Safe to keep on the server thread; it holds ids and numbers, never a live ship.
 *
 * <p>Its {@link #state()} moves one way, from {@link State#PENDING} to {@link State#ACTIVE} and
 * then to one of the end states. A joint in an end state stays there: make a new one to join the
 * bodies again.
 *
 * <p>The measurements ({@link #stretch()}, {@link #twist()}, {@link #load()}) are taken on the
 * physics thread every physics step while the joint is active, and read here without locking
 * (each is at most one step old). They are NaN until the first step has measured them.
 *
 * @since 0.1.10
 */
public final class ShipJoint {
    /** Where a joint is in its life. */
    public enum State {
        /** Handed to VS; VS creates it at its next physics step. */
        PENDING,
        /** VS holds the two bodies together. */
        ACTIVE,
        /**
         * Pulled apart: its load passed the break force, or its two anchors were dragged apart
         * past the tear limits (see {@link ShipJoints.Settings}). Camafy has removed it from VS.
         */
        TORN,
        /** Removed by {@link #remove()}. */
        REMOVED,
        /**
         * VS dropped it: one of the ships left the physics world (unloaded, deleted,
         * disassembled). VS removes every joint of a ship it takes out of physics.
         */
        DROPPED,
        /** VS refused it (a ship wasn't in the physics world yet, or the server stopped first). */
        FAILED;

        /** Whether the joint may still hold (pending or active). */
        public boolean live() {
            return this == PENDING || this == ACTIVE;
        }
    }

    private final VsBackend.JointHandle handle;
    private final long ship;
    private final long other;
    private final Vec3 anchor;
    private final Vec3 otherAnchor;
    private final ShipJoints.Settings settings;

    ShipJoint(VsBackend.JointHandle handle, long ship, long other, Vec3 anchor, Vec3 otherAnchor,
              ShipJoints.Settings settings) {
        this.handle = Objects.requireNonNull(handle, "handle");
        this.ship = ship;
        this.other = other;
        this.anchor = anchor;
        this.otherAnchor = otherAnchor;
        this.settings = settings;
    }

    /** The ship this joint holds. */
    public long ship() {
        return ship;
    }

    /** The other ship, or {@link ShipJoints#GROUND}. */
    public long other() {
        return other;
    }

    /** Whether the ship is held to the ground (the world itself) rather than to another ship. */
    public boolean toGround() {
        return other == ShipJoints.GROUND;
    }

    /** The anchor on {@link #ship()}, ship space. */
    public Vec3 anchor() {
        return anchor;
    }

    /** The anchor on the other body: ship space of {@link #other()}, or world space on the ground. */
    public Vec3 otherAnchor() {
        return otherAnchor;
    }

    public ShipJoints.Settings settings() {
        return settings;
    }

    public State state() {
        return handle.state();
    }

    /** Pending or active: VS holds it, or is about to. */
    public boolean isValid() {
        return handle.state().live();
    }

    /** VS's id for the joint, -1 while it is pending or when VS never made it. For logs. */
    public int vsId() {
        return handle.vsId();
    }

    /**
     * Metres between the two anchors, latest physics step. Zero for a joint that holds
     * perfectly; how far it gives under load depends on the physics backend (see
     * {@link ShipJoints}).
     */
    public double stretch() {
        return handle.stretch();
    }

    /** Radians the two bodies have turned against each other since they were joined, latest step. */
    public double twist() {
        return handle.twist();
    }

    /**
     * Metres per second at which the two anchors are moving apart (negative: together), latest
     * physics step.
     */
    public double separatingSpeed() {
        return handle.separatingSpeed();
    }

    /**
     * The pull on the joint beyond what it held when it set, newtons, at Camafy's latest look (VS
     * reports no joint forces; see {@link ShipJoints}). NaN until the first reading after it set,
     * and on PhysX and Jolt always for an unbreakable joint, which isn't probed.
     */
    public double load() {
        return handle.load();
    }

    /** The largest {@link #load()} seen so far. */
    public double peakLoad() {
        return handle.peakLoad();
    }

    /**
     * How this joint's pull is known, from the physics backend it was made on:
     * {@code "compliance"} (classic Krunch: from its stretch, every step), {@code "probe+native"}
     * (PhysX: let go of for one physics step twice a second, and the engine's own break force
     * against sudden blows) or {@code "probe"} (Jolt).
     */
    public String loadMode() {
        return handle.loadMode();
    }

    /** Why the joint ended, for logs ("" while it is live). */
    public String endReason() {
        return handle.endReason();
    }

    /**
     * Takes the joint out of VS (or cancels it while pending). Does nothing once it has ended.
     * Server thread.
     */
    public void remove() {
        ShipJoints.remove(this);
    }

    VsBackend.JointHandle handle() {
        return handle;
    }

    @Override
    public String toString() {
        return "ShipJoint[" + ship + " to " + (toGround() ? "ground" : Long.toString(other)) + ", " + state()
                + ", vs id " + vsId() + "]";
    }
}
