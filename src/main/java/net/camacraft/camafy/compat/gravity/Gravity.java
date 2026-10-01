package net.camacraft.camafy.compat.gravity;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.math.Units;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.Objects;
import java.util.UUID;

/**
 * Which way is down, for any entity, whether or not a gravity mod is installed.
 *
 * <p>Without a provider every frame question answers for the world (world frame, pull straight
 * down, vectors passed through unchanged), so a mod can route all its gravity questions through
 * here unconditionally. A gravity mod supplies the real frames by calling
 * {@link #registerProvider} from its constructor; see {@link GravityProvider} for why the
 * dependency points that way.
 *
 * <p>How STRONG gravity is comes from more than the provider: {@link #strength} also reads the
 * Forge gravity attribute, the no-gravity flag (VS Genesis's space) and Ad Astra's planets, so
 * it is 0 in zero gravity with or without a provider. Direction and strength are separate
 * questions: a zero-gravity dimension keeps the world frame ({@link #isDefault} true) with
 * strength 0. Multiply anything that stands for gravity (a fall, a weight, grip, a rope's sag)
 * by {@link #strength}, or use {@link #acceleration} / {@link #accelerationMps2}.
 *
 * <p>A provider that throws is switched off: the first exception is logged with its stack
 * trace and every later call gets the vanilla answer for the rest of the session, so a broken
 * or mismatched gravity mod degrades to world gravity instead of crashing every tick.
 *
 * <p>Cost: each call is one provider call (for Gravity Unbound, one capability lookup). On a
 * per-tick path read {@link #frame(Entity)} once and use the frame, and use the
 * frame-taking overloads of {@link #getWorldVelocity(Entity, GravityFrame)} and
 * {@link #setWorldVelocity(Entity, Vec3, GravityFrame)}, which skip the provider entirely while
 * the frame is default.
 */
public final class Gravity {
    private static final Vec3 WORLD_DOWN = new Vec3(0, -1, 0);

    /** Vanilla gravity for living entities, blocks per tick squared; {@link #acceleration} is this times {@link #strength}. */
    public static final double VANILLA_ACCEL = GravitySources.VANILLA_ACCEL;
    /** {@link #isWeightless} below this {@link #strength}. */
    public static final double WEIGHTLESS_BELOW = 1.0E-3;

    @Nullable
    private static volatile GravityProvider provider;
    private static boolean failed;

    private Gravity() {}

    // ---- provider ----

    /**
     * Installs the gravity provider. Called once by the gravity mod, from its mod constructor
     * (any thread). Only one provider is accepted: a second one is refused and logged, since two
     * mods rotating one entity is the bug this prevents, not a feature.
     *
     * @return whether it was installed
     */
    public static synchronized boolean registerProvider(GravityProvider candidate) {
        Objects.requireNonNull(candidate, "provider");
        GravityProvider current = provider;
        if (current != null || failed) {
            Camafy.LOGGER.warn("Gravity provider '{}' refused: {}", nameOf(candidate),
                    current != null ? "'" + nameOf(current) + "' is already registered" : "an earlier provider failed this session");
            return false;
        }
        provider = candidate;
        Camafy.LOGGER.info("Gravity provider registered: {}", nameOf(candidate));
        return true;
    }

    /** Whether a gravity mod is installed and answering. False after it has failed. */
    public static boolean available() {
        return provider != null;
    }

    // ---- frames ----

    /** The entity's {@link FrameKind#MOVEMENT} frame: the one falls, impacts, looks and wall probes live in. */
    public static GravityFrame frame(Entity entity) {
        return frame(entity, FrameKind.MOVEMENT, 1.0F);
    }

    /** The entity's frame of this kind. {@link FrameKind#RENDER} is taken at the end of the tick; see {@link #renderFrame}. */
    public static GravityFrame frame(Entity entity, FrameKind kind) {
        return frame(entity, kind, 1.0F);
    }

    /** The entity's {@link FrameKind#RENDER} frame at this partial tick. */
    public static GravityFrame renderFrame(Entity entity, float partialTick) {
        return frame(entity, FrameKind.RENDER, partialTick);
    }

    private static GravityFrame frame(Entity entity, FrameKind kind, float partialTick) {
        GravityProvider p = provider;
        if (p == null || entity == null) return GravityFrame.DEFAULT;
        try {
            GravityFrame frame = p.frame(entity, kind, partialTick);
            return frame != null ? frame : GravityFrame.DEFAULT;
        } catch (Throwable t) {
            fail(p, "reading a " + kind + " frame", t);
            return GravityFrame.DEFAULT;
        }
    }

    /**
     * Whether the entity's frame of this kind is exactly the world's. Pick the kind by what is
     * about to happen: MOVEMENT before converting velocities or asking "which way is up",
     * RENDER before touching a camera or model, PHYSICS for block-collision boxes. About the
     * direction only: an entity in zero gravity has a default frame. Use {@link #isNormal} for
     * "vanilla gravity in every respect".
     */
    public static boolean isDefault(Entity entity, FrameKind kind) {
        GravityProvider p = provider;
        if (p == null || entity == null) return true;
        try {
            return p.isDefault(entity, kind);
        } catch (Throwable t) {
            fail(p, "checking a " + kind + " frame", t);
            return true;
        }
    }

    /** World-space unit up of the MOVEMENT frame (continuous, never snapped); {@code (0, 1, 0)} by default. */
    public static Vec3 up(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return GravityFrame.WORLD_UP;
        try {
            return unitOr(p.up(entity), GravityFrame.WORLD_UP);
        } catch (Throwable t) {
            fail(p, "reading the up vector", t);
            return GravityFrame.WORLD_UP;
        }
    }

    /**
     * World-space unit direction gravity is pulling the entity right now; {@code (0, -1, 0)}
     * by default. "Is a field still acting on me" is the pull; "which way am I turned" is the
     * frame, which lags behind it.
     */
    public static Vec3 pullDirection(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return WORLD_DOWN;
        try {
            return unitOr(p.pullDirection(entity), WORLD_DOWN);
        } catch (Throwable t) {
            fail(p, "reading the pull direction", t);
            return WORLD_DOWN;
        }
    }

    /**
     * The gravity actually pulling this entity, as a multiple of vanilla's (0.08 blocks per tick
     * squared for living entities): exactly 1.0 under plain vanilla gravity, so callers can
     * multiply unconditionally, and 0 in zero gravity. Never negative.
     *
     * <p>Since 0.1.7 this combines every source, not just the gravity mod's (that is
     * {@link #providerStrength}):
     * <ul>
     * <li>the provider's strength (Gravity Unbound's fields, potions, per-dimension setting);</li>
     * <li>the entity's {@code forge:entity_gravity} attribute next to its default (how other
     *     low-gravity mods do it), leaving out the provider's own modifier and vanilla's slow
     *     falling, which brakes a descent rather than lightening anything;</li>
     * <li>0 for an entity flagged no-gravity (VS Genesis's space dimensions flag every entity;
     *     vanilla also flags bees, parrots and allays while they fly, and they read 0 then: use
     *     {@link #ambientStrength(Entity)} for the gravity of the place instead);</li>
     * <li>Ad Astra's planet or orbit gravity, applied the way Ad Astra applies it: it lifts by
     *     {@code 1 - fraction} of vanilla gravity, and floats a living entity outright at 5% of
     *     Earth's or less.</li>
     * </ul>
     * While the provider {@linkplain GravityProvider#ownsGravity owns} the entity's gravity (a
     * Gravity Unbound field), its strength alone is the answer. Ad Astra's correction reaches
     * only some entity types (see {@link GravitySources}); its fraction is still reported for
     * the others, since a mod scripting their motion should follow the planet.
     *
     * <p>Not gated on the frame: a core straight overhead leaves the frame upright and the
     * strength changed; a zero-gravity dimension leaves the frame at world up and the strength
     * at 0. So {@link #isDefault} says nothing about strength; {@link #isNormal} checks both.
     * Cost: the provider's lookup, one attribute read and, with Ad Astra, its gravity query.
     */
    public static double strength(Entity entity) {
        if (entity == null) return 1.0;
        GravityProvider p = provider;
        double own = 1.0;
        UUID modifier = null;
        if (p != null) {
            try {
                own = p.strength(entity);
                if (!Double.isFinite(own)) own = 1.0;
                if (p.ownsGravity(entity)) return Math.max(0.0, own);
                modifier = p.strengthModifierId();
            } catch (Throwable t) {
                fail(p, "reading the gravity strength", t);
                own = 1.0;
                modifier = null;
            }
        }
        if (entity.isNoGravity()) return 0.0;
        double strength = own * GravitySources.attributeRatio(entity, modifier);
        float planet = GravitySources.adAstraFraction(entity);
        if (planet != 1.0F) {
            if (planet <= GravitySources.AD_ASTRA_ZERO_G && entity instanceof LivingEntity) return 0.0;
            strength -= 1.0 - planet;
        }
        return strength > 0.0 ? strength : 0.0;
    }

    /**
     * The gravity mod's own strength for the entity, as a multiple of vanilla's: 1.0 without
     * one. Before 0.1.7 this was what {@link #strength} returned; use it only where the other
     * sources are already accounted for. A non-finite answer reads as 1.0.
     *
     * @since 0.1.7
     */
    public static double providerStrength(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return 1.0;
        try {
            double strength = p.strength(entity);
            return Double.isFinite(strength) ? strength : 1.0;
        } catch (Throwable t) {
            fail(p, "reading the gravity strength", t);
            return 1.0;
        }
    }

    /**
     * The entity's gravity as a world vector in blocks per tick squared: the
     * {@linkplain #pullDirection pull} times {@link #VANILLA_ACCEL} times {@link #strength}.
     * {@code (0, -0.08, 0)} under vanilla gravity, zero in zero gravity. What moves it.
     *
     * @since 0.1.7
     */
    public static Vec3 acceleration(Entity entity) {
        double strength = strength(entity);
        if (strength == 0.0) return Vec3.ZERO;
        return pullDirection(entity).scale(VANILLA_ACCEL * strength);
    }

    /**
     * The entity's gravity as a world vector in m/s² on the weight scale: 1 g is
     * {@link Units#STANDARD_GRAVITY} (9.81), along the pull. {@code (0, -9.81, 0)} under vanilla
     * gravity, zero in space. For weights, grip and felt acceleration; mass times this is the
     * entity's weight in newtons. (Minecraft's falls are 0.08 blocks per tick squared, 32 m/s²,
     * but the weight system and Full Stop treat ordinary gravity as one real g; use
     * {@link #acceleration} for motion.)
     *
     * @since 0.1.7
     */
    public static Vec3 accelerationMps2(Entity entity) {
        double strength = strength(entity);
        if (strength == 0.0) return Vec3.ZERO;
        return pullDirection(entity).scale(Units.STANDARD_GRAVITY * strength);
    }

    /**
     * Speed (blocks per tick, along the entity's {@code deltaMovement} y) that another mod adds to
     * this living entity at the start of its move this tick to lower its gravity: Ad Astra on a
     * planet lifts by {@code 0.08 × (1 - fraction)} before the move rather than weakening the
     * pull. A mod that writes an entity's whole velocity each tick and applies gravity itself
     * from {@link #strength} (a grapple swing, a wall cling) subtracts this from what it writes,
     * or the planet's low gravity counts twice and the entity creeps upward. 0 without Ad Astra
     * and in every case where it doesn't lift (orbit, water, gliding, slow falling, flight,
     * Gravity Unbound's fields).
     *
     * @since 0.1.7
     */
    public static double preMoveLift(Entity entity) {
        return entity == null ? 0.0 : GravitySources.adAstraLift(entity);
    }

    /**
     * Whether nothing pulls the entity: {@link #strength} below {@link #WEIGHTLESS_BELOW}. True in
     * VS Genesis's space, an Ad Astra orbit, a Gravity Unbound zero-strength field, or for any
     * entity flagged no-gravity.
     *
     * @since 0.1.7
     */
    public static boolean isWeightless(Entity entity) {
        return strength(entity) < WEIGHTLESS_BELOW;
    }

    /**
     * Whether the entity has plain vanilla gravity in every respect: its MOVEMENT frame is the
     * world's and its {@link #strength} is exactly 1. The fast path for mods that skip all
     * gravity handling otherwise; {@link #isDefault} alone misses low and zero gravity.
     *
     * @since 0.1.7
     */
    public static boolean isNormal(Entity entity) {
        return isDefault(entity, FrameKind.MOVEMENT) && strength(entity) == 1.0;
    }

    /**
     * The gravity of the entity's surroundings, as a multiple of vanilla's: {@link #strength}
     * without the entity's own no-gravity flag or gravity attribute. The provider's strength
     * (Gravity Unbound's fields reach it), 0 in VS Genesis's space dimensions, and Ad Astra's
     * planet or orbit gravity where it stands (smoothly, without Ad Astra's float-outright
     * threshold). For what hangs off or leaves the entity (a rope tied to it, a dropped item,
     * a fish it tosses) and for entities vanilla flags no-gravity for its own reasons (a flying
     * bee, parrot or allay reads 0 from {@link #strength} but hangs a rope like anything else).
     *
     * @since 0.1.7
     */
    public static double ambientStrength(Entity entity) {
        if (entity == null) return 1.0;
        double strength = 1.0;
        GravityProvider p = provider;
        if (p != null) {
            try {
                strength = p.strength(entity);
                if (!Double.isFinite(strength)) strength = 1.0;
                if (p.ownsGravity(entity)) return Math.max(0.0, strength);
            } catch (Throwable t) {
                fail(p, "reading the gravity strength", t);
                strength = 1.0;
            }
        }
        if (GravitySources.isGenesisSpace(entity.level())) return 0.0;
        float planet = GravitySources.adAstraFraction(entity);
        if (planet != 1.0F) strength -= 1.0 - planet;
        return strength > 0.0 ? strength : 0.0;
    }

    /**
     * Gravity at a place, for things there that have no entity of their own (a rope span, a
     * knot, a particle), as a multiple of vanilla's: 1.0 normally, 0 in VS Genesis's space
     * dimensions and Ad Astra's orbits, Ad Astra's planet gravity (its Gravity Normalizer
     * included on the server) and the gravity mod's per-dimension setting otherwise. Its
     * direction is world down: fields that turn gravity act on entities, not on places.
     *
     * @since 0.1.7
     */
    public static double ambientStrength(Level level, Vec3 pos) {
        if (level == null || pos == null) return 1.0;
        if (GravitySources.isGenesisSpace(level)) return 0.0;
        double strength = 1.0;
        GravityProvider p = provider;
        if (p != null) {
            try {
                strength = p.ambientStrength(level, pos);
                if (!Double.isFinite(strength)) strength = 1.0;
            } catch (Throwable t) {
                fail(p, "reading the ambient gravity", t);
                strength = 1.0;
            }
        }
        float planet = GravitySources.adAstraFraction(level, BlockPos.containing(pos));
        if (planet != 1.0F) strength -= 1.0 - planet;
        return strength > 0.0 ? strength : 0.0;
    }

    /** The cardinal the PHYSICS frame pulls toward (block collision, debug readouts); DOWN by default. */
    public static Direction cardinalDown(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return Direction.DOWN;
        try {
            Direction down = p.cardinalDown(entity);
            return down != null ? down : Direction.DOWN;
        } catch (Throwable t) {
            fail(p, "reading the cardinal direction", t);
            return Direction.DOWN;
        }
    }

    /**
     * The cardinal gravity pulls toward at a position with no entity: the provider's field there,
     * else DOWN. What liquids fall along ({@code liquid.LiquidGravity}).
     *
     * @since 0.1.17
     */
    public static Direction cardinalDownAt(Level level, BlockPos pos) {
        GravityProvider p = provider;
        if (p == null || level == null || pos == null) return Direction.DOWN;
        try {
            Direction down = p.directionAt(level, pos);
            return down != null ? down : Direction.DOWN;
        } catch (Throwable t) {
            fail(p, "reading the cardinal direction at a position", t);
            return Direction.DOWN;
        }
    }

    /**
     * How strongly gravity pulls at a position with no entity, as a multiple of vanilla's: the
     * provider's field there when one covers the position, else the ambient strength
     * ({@link #ambientStrength(Level, Vec3)}: the dimension's, Ad Astra's planets, zero in VS
     * Genesis's space). What liquids fall by ({@code liquid.LiquidGravity}).
     *
     * @since 0.1.17
     */
    public static double strengthAt(Level level, BlockPos pos) {
        if (level == null || pos == null) return 1.0;
        Vec3 centre = Vec3.atCenterOf(pos);
        GravityProvider p = provider;
        if (p != null) {
            try {
                double field = p.strengthAt(level, pos);
                double ambient = p.ambientStrength(level, centre);
                if (Double.isFinite(field) && field != ambient) {
                    // a field covers the position: its pull stands on its own
                    return Math.max(0.0, field);
                }
            } catch (Throwable t) {
                fail(p, "reading the gravity strength at a position", t);
            }
        }
        return ambientStrength(level, centre);
    }

    // ---- velocity ----

    /**
     * An entity's {@code deltaMovement}-convention vector in world axes. Under a gravity mod
     * {@code deltaMovement} is stored LOCAL to the entity's frame and rotated in
     * {@code Entity.move}; this applies exactly that rotation, including the conventions a
     * hand-rolled quaternion gets wrong (Gravity Unbound: projectiles move in world axes, and a
     * non-player settled on UP gravity uses a half-turned convention). Unchanged by default.
     */
    public static Vec3 movementToWorld(Entity entity, Vec3 movement) {
        GravityProvider p = provider;
        if (p == null || entity == null) return movement;
        try {
            Vec3 world = p.movementToWorld(entity, movement);
            return world != null ? world : movement;
        } catch (Throwable t) {
            fail(p, "converting a vector out of the movement convention", t);
            return movement;
        }
    }

    /** The exact inverse of {@link #movementToWorld}. */
    public static Vec3 worldToMovement(Entity entity, Vec3 world) {
        GravityProvider p = provider;
        if (p == null || entity == null) return world;
        try {
            Vec3 movement = p.worldToMovement(entity, world);
            return movement != null ? movement : world;
        } catch (Throwable t) {
            fail(p, "converting a vector into the movement convention", t);
            return world;
        }
    }

    /** The entity's {@code deltaMovement} in world axes (blocks per tick). */
    public static Vec3 getWorldVelocity(Entity entity) {
        return movementToWorld(entity, entity.getDeltaMovement());
    }

    /**
     * {@link #getWorldVelocity(Entity)} given the entity's MOVEMENT frame, already read this
     * tick: a default frame answers {@code getDeltaMovement()} without asking the provider.
     */
    public static Vec3 getWorldVelocity(Entity entity, GravityFrame movementFrame) {
        return movementFrame.isDefault() ? entity.getDeltaMovement() : getWorldVelocity(entity);
    }

    /** Writes a world-axis velocity (blocks per tick) into the entity's {@code deltaMovement} convention. */
    public static void setWorldVelocity(Entity entity, Vec3 worldVelocity) {
        entity.setDeltaMovement(worldToMovement(entity, worldVelocity));
    }

    /** {@link #setWorldVelocity(Entity, Vec3)} given the entity's MOVEMENT frame, already read this tick. */
    public static void setWorldVelocity(Entity entity, Vec3 worldVelocity, GravityFrame movementFrame) {
        if (movementFrame.isDefault()) {
            entity.setDeltaMovement(worldVelocity);
        } else {
            setWorldVelocity(entity, worldVelocity);
        }
    }

    // ---- frame transforms ----

    /**
     * A vector in the entity's MOVEMENT frame (what its model is steered and drawn in at the end
     * of the tick) expressed in world axes. Not the same as {@link #movementToWorld}: Gravity
     * Unbound moves a non-player settled on UP gravity through a mirrored convention. Positions
     * that must line up with the model (a seat, a hand) want this one. Unchanged by default.
     */
    public static Vec3 frameToWorld(Entity entity, Vec3 local) {
        return frame(entity).localToWorld(local);
    }

    /** The inverse of {@link #frameToWorld}. */
    public static Vec3 worldToFrame(Entity entity, Vec3 world) {
        return frame(entity).worldToLocal(world);
    }

    /**
     * A velocity composed in the entity's MOVEMENT frame (say from its yaw), re-expressed in its
     * {@code deltaMovement} convention so it moves where the frame says. Returns {@code local}
     * itself whenever the two conventions agree on it, which under Gravity Unbound is everywhere
     * except a non-player settled on UP gravity (where a vector built from the yaw would
     * otherwise move mirrored: forward goes backward at yaw 90).
     */
    public static Vec3 frameToMovement(Entity entity, Vec3 local) {
        GravityProvider p = provider;
        if (p == null || entity == null) return local;
        try {
            if (p.isDefault(entity, FrameKind.MOVEMENT)) return local;
            GravityFrame frame = p.frame(entity, FrameKind.MOVEMENT, 1.0F);
            if (frame == null) return local;
            Vec3 shown = frame.localToWorld(local);
            Vec3 moved = p.movementToWorld(entity, local);
            // The provider may rotate in float, so "the same" is judged to float precision.
            if (moved == null || shown.distanceToSqr(moved) <= 1.0E-10 * Math.max(1.0, local.lengthSqr())) {
                return local;
            }
            Vec3 movement = p.worldToMovement(entity, shown);
            return movement != null ? movement : local;
        } catch (Throwable t) {
            fail(p, "re-expressing a frame vector for the movement convention", t);
            return local;
        }
    }

    /**
     * A world vector in the frame the entity is DRAWN in at this partial tick, e.g. before
     * spending a world offset on a pose stack the gravity mod has already rotated.
     */
    public static Vec3 worldToRenderFrame(Entity entity, Vec3 world, float partialTick) {
        return renderFrame(entity, partialTick).worldToLocal(world);
    }

    /** The inverse of {@link #worldToRenderFrame}. */
    public static Vec3 renderFrameToWorld(Entity entity, Vec3 local, float partialTick) {
        return renderFrame(entity, partialTick).localToWorld(local);
    }

    /**
     * The entity's world-to-local RENDER rotation at this partial tick (a new quaternion), or
     * null when it is drawn in the world frame. For billboards: anything built from the camera
     * orientation alone faces the right way under a turned frame but is rolled wrong.
     */
    @Nullable
    public static Quaternionf renderRotation(Entity entity, float partialTick) {
        GravityFrame frame = renderFrame(entity, partialTick);
        return frame.isDefault() ? null : frame.rotationF();
    }

    // ---- control ----

    /** Whether the gravity mod will move this entity at all; false without one. */
    public static boolean canChange(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return false;
        try {
            return p.canChange(entity);
        } catch (Throwable t) {
            fail(p, "checking whether gravity can change", t);
            return false;
        }
    }

    /**
     * Whether the gravity mod holds the entity fast to the surface it stands on right now:
     * under Gravity Unbound, standing on gravity plating or clinging with Surface Cling boots.
     * An anchored entity rides its surface whatever the surface does, so a mod that would throw
     * it off a deck that stops or swerves (Full Stop's deck momentum) leaves it where it is.
     * False without a provider.
     *
     * @since 0.1.3
     */
    public static boolean isAnchored(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return false;
        try {
            return p.isAnchored(entity);
        } catch (Throwable t) {
            fail(p, "checking whether an entity is anchored", t);
            return false;
        }
    }

    /**
     * Whether the gravity mod holds the entity in a field mounted on a Valkyrien Skies ship (Gravity
     * Unbound's plating or core on a ship): it keeps VS carrying the entity with that ship itself,
     * jumping or not, so a mod that would make VS let go of a rider leaving the deck leaves this one
     * alone. False without a provider.
     *
     * @since 0.1.12
     */
    public static boolean ridesShipField(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return false;
        try {
            return p.ridesShipField(entity);
        } catch (Throwable t) {
            fail(p, "checking whether an entity rides a ship's field", t);
            return false;
        }
    }

    /**
     * Keeps the surface the entity stands on held for another tick. Call every tick while a
     * mechanic pins it in mid-air against a wall (a cling, a wall ride), or the gravity mod
     * lets the hold lapse and drops the frame onto the raw field. A no-op outside a field.
     */
    public static void sustainHeldSurface(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return;
        try {
            p.sustainHeldSurface(entity);
        } catch (Throwable t) {
            fail(p, "sustaining a held surface", t);
        }
    }

    /**
     * Points the entity's base gravity toward {@code down}. Mostly for gametests.
     *
     * @return false without a provider, so a test can skip rather than fail
     */
    public static boolean setBaseDirection(Entity entity, Direction down) {
        GravityProvider p = provider;
        if (p == null || entity == null) return false;
        try {
            p.setBaseDirection(entity, down);
            return true;
        } catch (Throwable t) {
            fail(p, "setting a base direction", t);
            return false;
        }
    }

    /** Puts the entity's base gravity back to vanilla. */
    public static void reset(Entity entity) {
        GravityProvider p = provider;
        if (p == null || entity == null) return;
        try {
            p.reset(entity);
        } catch (Throwable t) {
            fail(p, "resetting gravity", t);
        }
    }

    // ---- internals ----

    /** A unit version of {@code v}, or {@code fallback} for null, zero or non-finite vectors (a NaN frame is unrecoverable downstream). */
    private static Vec3 unitOr(@Nullable Vec3 v, Vec3 fallback) {
        if (v == null) return fallback;
        double lengthSquared = v.lengthSqr();
        if (!(lengthSquared > 1.0E-12) || !Double.isFinite(lengthSquared)) return fallback;
        return Math.abs(lengthSquared - 1.0) <= 1.0E-9 ? v : v.scale(1.0 / Math.sqrt(lengthSquared));
    }

    private static void fail(GravityProvider p, String what, Throwable t) {
        synchronized (Gravity.class) {
            if (provider != p) return; // already switched off by another thread
            provider = null;
            failed = true;
        }
        Camafy.LOGGER.error("Gravity provider '{}' failed while {}; world gravity is used for the rest of this session",
                nameOf(p), what, t);
    }

    private static String nameOf(GravityProvider p) {
        try {
            return p.name();
        } catch (Throwable t) {
            return p.getClass().getName();
        }
    }
}
