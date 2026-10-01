package net.camacraft.camafy.compat.gravity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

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

    /**
     * The provider's own gravity as a multiple of vanilla's 0.08 blocks per tick squared; 1.0 is
     * ordinary gravity. Only what this mod applies: {@link Gravity#strength} combines it with
     * the other sources (the Forge attribute, Ad Astra, the no-gravity flag).
     */
    double strength(Entity entity);

    /**
     * Whether the provider drives this entity's gravity in full right now, replacing every other
     * source: then {@link #strength} is the entity's whole gravity, and Camafy doesn't combine it
     * with the no-gravity flag, the Forge attribute or Ad Astra. Gravity Unbound: inside a field,
     * where it pulls even no-gravity entities (VS Genesis's space) and vetoes Ad Astra's own
     * gravity. False by default.
     *
     * @since 0.1.7
     */
    default boolean ownsGravity(Entity entity) {
        return false;
    }

    /**
     * The id of the {@code forge:entity_gravity} attribute modifier through which the provider
     * applies {@link #strength} to living entities, or null if it uses none. Camafy leaves that
     * modifier out when it reads the attribute, so the provider's strength isn't counted twice.
     *
     * @since 0.1.7
     */
    @Nullable
    default UUID strengthModifierId() {
        return null;
    }

    /**
     * The provider's gravity strength for things at this position that have no entity (a rope
     * span, a particle), as a multiple of vanilla's: its per-dimension setting, say. 1.0 by
     * default. Only the provider's own share; {@link Gravity#ambientStrength} adds the rest.
     *
     * @since 0.1.7
     */
    default double ambientStrength(Level level, Vec3 pos) {
        return 1.0;
    }

    /** The cardinal the {@link FrameKind#PHYSICS} frame pulls toward; {@link Direction#DOWN} by default. */
    Direction cardinalDown(Entity entity);

    /**
     * The cardinal gravity pulls toward at a position with no entity (a liquid deciding which way
     * to flow, a falling block): the strongest field covering the position, else
     * {@link Direction#DOWN}. Called for every spreading fluid block, so it must be cheap and
     * must never load chunks. DOWN by default.
     *
     * @since 0.1.17
     */
    default Direction directionAt(Level level, BlockPos pos) {
        return Direction.DOWN;
    }

    /**
     * How strongly gravity pulls at a position with no entity, as a multiple of vanilla's 0.08
     * blocks per tick squared: the field covering the position (a plating field set weaker or
     * stronger than the world's), else this provider's {@link #ambientStrength} there. For a
     * liquid deciding how fast to fall (Flow Fun!: a dense liquid pours fast under a strong
     * field, a light one drifts). Cheap, never loads chunks. The ambient strength by default.
     *
     * @since 0.1.17
     */
    default double strengthAt(Level level, BlockPos pos) {
        return ambientStrength(level, Vec3.atCenterOf(pos));
    }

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

    /**
     * Whether the entity is inside a gravity field mounted on a Valkyrien Skies ship right now
     * (Gravity Unbound's plating or core on a ship). The gravity mod then keeps VS carrying the
     * entity with that ship itself, airborne or not, so nothing else should make VS let go of it.
     * False by default.
     *
     * @since 0.1.12
     */
    default boolean ridesShipField(Entity entity) {
        return false;
    }

    /** Points the entity's base gravity toward {@code down}. */
    void setBaseDirection(Entity entity, Direction down);

    /** Puts the entity's base gravity back to vanilla. */
    void reset(Entity entity);
}
