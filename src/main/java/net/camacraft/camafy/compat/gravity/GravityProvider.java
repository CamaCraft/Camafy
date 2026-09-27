package net.camacraft.camafy.compat.gravity;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What a gravity mod tells Camafy, implemented BY the gravity mod (Gravity Unbound's
 * {@code GuGravityProvider}) and handed over with {@link Gravity#registerProvider}.
 *
 * <p>The direction matters. If Camafy optionally depended on Gravity Unbound while Gravity
 * Unbound required Camafy, the two would form a Gradle cycle and a Forge mod-sorting cycle.
 * This way Camafy names nothing of Gravity Unbound, Gravity Unbound depends on Camafy, and the
 * mods that read gravity (Full Stop, WallJump, MKW) compile against Camafy alone.
 *
 * <p>Every method may be called every tick for every entity, on the server and client threads.
 * How the provider finds an entity's gravity state, and whether it caches it, is its own
 * business; Camafy never holds on to anything but the returned values. Callers reach this only
 * through {@link Gravity}, which never passes a null entity and turns the first exception into
 * "no provider" for the rest of the session.
 */
public interface GravityProvider {
    /** Name for log lines. */
    default String name() {
        return getClass().getName();
    }

    /** Whether the entity's frame of this kind is exactly the world's (see {@link FrameKind} for how they nest). */
    boolean isDefault(Entity entity, FrameKind kind);

    /**
     * The entity's frame of this kind; {@link GravityFrame#DEFAULT} whenever
     * {@link #isDefault(Entity, FrameKind)} is true. {@code partialTick} is only read for
     * {@link FrameKind#RENDER}. The returned frame is kept by callers for a tick, so it must not
     * share mutable state with the provider ({@link GravityFrame#of} copies).
     */
    GravityFrame frame(Entity entity, FrameKind kind, float partialTick);

    /** World-space unit up of the {@link FrameKind#MOVEMENT} frame; {@code (0, 1, 0)} while it is default. */
    default Vec3 up(Entity entity) {
        return frame(entity, FrameKind.MOVEMENT, 1.0F).up();
    }

    /**
     * World-space unit direction gravity pulls the entity along right now: the continuous
     * field vector where there is one. Differs from {@code -up}: leaving a field, the pull
     * snaps back to world down at once while the frame eases round for several more ticks.
     */
    Vec3 pullDirection(Entity entity);

    /** Gravity as a multiple of vanilla's 0.08 blocks per tick squared; 1.0 is ordinary gravity. */
    double strength(Entity entity);

    /** The cardinal the {@link FrameKind#PHYSICS} frame pulls toward; {@link Direction#DOWN} by default. */
    Direction cardinalDown(Entity entity);

    /**
     * An entity's own {@code deltaMovement}-convention vector in world axes, with exactly the
     * convention the provider's {@code Entity.move} applies. Must return {@code movement} itself
     * whenever the {@link FrameKind#MOVEMENT} frame is default, so plain gravity stays
     * bit-identical to vanilla.
     */
    Vec3 movementToWorld(Entity entity, Vec3 movement);

    /** The exact inverse of {@link #movementToWorld}, with the same identity guarantee. */
    Vec3 worldToMovement(Entity entity, Vec3 world);

    /** Whether the provider will change this entity's gravity at all. */
    boolean canChange(Entity entity);

    /**
     * Whether the gravity mod is holding the entity fast to the surface it stands on right now
     * (Gravity Unbound: standing on gravity plating, or clinging with Surface Cling boots), so
     * that it rides along with that surface whatever it does. Mods that would otherwise shake,
     * slide or throw an entity off a moving deck leave anchored ones in place. Server and client
     * threads; false by default.
     *
     * @since 0.1.3
     */
    default boolean isAnchored(Entity entity) {
        return false;
    }

    /**
     * Keeps the surface the entity stands on held for another tick, for mechanics that pin it
     * in mid-air against a wall. A no-op when nothing is held.
     */
    void sustainHeldSurface(Entity entity);

    /** Points the entity's base gravity toward {@code down}. */
    void setBaseDirection(Entity entity, Direction down);

    /** Puts the entity's base gravity back to vanilla. */
    void reset(Entity entity);
}
