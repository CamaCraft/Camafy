package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.util.math.Units;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * How Valkyrien Skies carries entities, and how to work with it rather than against it.
 *
 * <p>VS carries an entity positionally: at the end of each tick it moves everything standing
 * on a ship by the ship's motion (and turns its yaw), records that offset as the entity's
 * "added movement", and never touches {@code deltaMovement}. An entity keeps being carried
 * for a short while after leaving the deck (with the carry decaying), and VS forgets it when
 * it has stood on no ship for about 25 ticks. Anything that measures motion from position
 * deltas must subtract the carry; anything that holds an entity against a hull must keep VS's
 * registration alive with {@link #keepRiding}.
 *
 * <p>Works on both sides (each keeps its own drag state). Without VS: nothing is carried.
 */
public final class ShipEntities {
    private ShipEntities() {}

    /**
     * The world-space movement VS added to the entity last tick, in blocks per tick, including
     * the decaying carry just after it left a deck. Null when there is none to report (VS
     * absent, or an entity VS doesn't track). This is a position offset, not velocity the
     * entity owns: hand it over as velocity when something leaves a moving deck, or it leaves
     * with none and simply drops.
     */
    @Nullable
    public static Vec3 carryPerTick(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        entity = body(entity);
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return null;
        try {
            return b.carryPerTick(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return null;
        }
    }

    /**
     * The ship-imposed motion to subtract from a velocity measured from position deltas, in m/s:
     * the carry while VS {@link #isCarried carries} the entity, else zero. What remains after
     * subtracting is the entity's own motion relative to the ship.
     */
    public static Vec3 carryMps(Entity entity) {
        if (!isCarried(entity)) return Vec3.ZERO;
        Vec3 perTick = carryPerTick(entity);
        return perTick == null ? Vec3.ZERO : perTick.scale(Units.MPS_PER_BPT);
    }

    /** Whether VS is carrying the entity with a ship right now (the test its dragger uses). */
    public static boolean isCarried(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        entity = body(entity);
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.isCarried(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /**
     * True on the tick the entity moved from one ship to another, which snaps its position:
     * treat that jump like a teleport, not like movement.
     */
    public static boolean changedShipLastTick(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.changedShipLastTick(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /** Ticks since the entity last stood on a ship: 0 while on one, MAX_VALUE if never. */
    public static int ticksSinceShip(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        entity = body(entity);
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return Integer.MAX_VALUE;
        try {
            return b.ticksSinceShip(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return Integer.MAX_VALUE;
        }
    }

    /**
     * Server: where on the ship that carries it (ship space) a player's own client last said it is, or null for anything
     * else. The player's world position on this side is the place its client drew it at, with the ship as that client had
     * it a few ticks ago, or that spot of the deck at this side's pose, whichever was written last: on a ship at 15 m/s
     * and a slow connection blocks apart, so a rider of a one-block cabin can stand outside its walls here. Its place on
     * the ship has no such lag: ask this for what is beside it.
     *
     * @since 0.1.167
     */
    @Nullable
    public static Vec3 reportedOnShip(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return null;
        try {
            return b.reportedOnShip(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return null;
        }
    }

    /**
     * Server: what stands for the place {@link #reportedOnShip} names until the player's client says the next, or null for
     * none. A client reports no place while its player rides, and VS keeps the last one from before: it shows the player
     * there to everybody else as soon as a ship carries it again.
     *
     * @since 0.1.170
     */
    public static void setReportedOnShip(Entity entity, @Nullable Vec3 place) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return;
        try {
            b.setReportedOnShip(entity, place);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
        }
    }

    /**
     * The (loaded) ship the entity is standing on, allowing {@code coyoteTicks} ticks since it
     * last stood on it. A bouncing vehicle isn't "standing" on every tick, so a small window
     * (a few ticks) stops the answer flickering between the ship and nothing. Found through
     * VS's own record, not the entity's position: a deck entity lives in world space while the
     * ship's blocks live far away in the shipyard.
     */
    @Nullable
    public static ShipRef standingOn(Entity entity, int coyoteTicks) {
        Objects.requireNonNull(entity, "entity");
        entity = body(entity);
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return null;
        long id;
        try {
            id = b.lastShipId(entity);
            if (id == ShipRef.NO_ID || b.ticksSinceShip(entity) > coyoteTicks) return null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return null;
        }
        return Ships.byId(entity.level(), id);
    }

    /**
     * The loaded ship with a block right under the entity's feet (probed in ship space, so it
     * works on any rotation), or null. Unlike {@link #standingOn} it doesn't rely on VS having
     * registered the entity, so it also answers on the server the moment something lands.
     */
    @Nullable
    public static ShipRef shipUnderfoot(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        AABB around = entity.getBoundingBox().inflate(2.0);
        for (ShipRef ship : Ships.intersecting(entity.level(), around)) {
            if (ship.isUnderfoot(entity)) return ship;
        }
        return null;
    }

    /**
     * Whether the entity is aboard {@code ship}: it (or what it rides) lives on the ship's blocks (a seat, a frame), is
     * seated on it, has stood on it within {@code coyoteTicks} ticks (VS's own record), has a block of it right under its
     * feet ({@link ShipRef#isUnderfoot}), or is within it ({@link ShipRef#isInside}: a cabin, a hold, a ladder, a jump on
     * the deck). Never by the ship's world box: a box of a turned or L-shaped hull holds much that is not on it, and
     * someone standing beside a ship is not aboard it. Only the ship itself, not the ships joined to it; ask each.
     *
     * @since 0.1.158
     */
    public static boolean isAboard(Entity entity, ShipRef ship, int coyoteTicks) {
        Objects.requireNonNull(entity, "entity");
        if (ship == null) return false;
        long id = ship.id();
        Entity body = body(entity);
        if (livesOn(entity, id) || body != entity && livesOn(body, id)) return true;
        ShipRef seat = mountedTo(entity);
        if (seat != null && seat.id() == id) return true;
        ShipRef stood = standingOn(entity, coyoteTicks);
        if (stood != null && stood.id() == id) return true;
        return ship.isUnderfoot(body) || ship.isInside(entity);
    }

    /**
     * The loaded ship the entity is aboard in the sense of {@link #isAboard}, or null: the one whose blocks it lives on,
     * else the one it is seated on, has stood on within {@code coyoteTicks} ticks, has under its feet, or is within.
     *
     * @since 0.1.158
     */
    @Nullable
    public static ShipRef aboard(Entity entity, int coyoteTicks) {
        Objects.requireNonNull(entity, "entity");
        Entity body = body(entity);
        ShipRef ship = livingOn(entity);
        if (ship == null && body != entity) ship = livingOn(body);
        if (ship == null) ship = mountedTo(entity);
        if (ship == null) ship = standingOn(entity, coyoteTicks);
        if (ship == null) ship = shipUnderfoot(body);
        if (ship != null) return ship;
        for (ShipRef near : Ships.intersecting(entity.level(), body.getBoundingBox().inflate(1.0))) {
            if (near.isInside(entity)) return near;
        }
        return null;
    }

    /** The ship whose shipyard the entity is in (on its blocks), or null. */
    @Nullable
    private static ShipRef livingOn(Entity entity) {
        return Ships.inShipyard(entity.level(), entity.blockPosition()) ? Ships.managing(entity.level(), entity.blockPosition()) : null;
    }

    private static boolean livesOn(Entity entity, long id) {
        ShipRef ship = livingOn(entity);
        return ship != null && ship.id() == id;
    }

    /**
     * The body VS carries for this entity: the entity itself, or the vehicle it ultimately rides.
     * VS never drags a passenger (its vehicle seats it), so a player in a car on a ship's deck has
     * no carry of its own though the deck carries it all the same; asked about the passenger,
     * {@link #isCarried}, {@link #carryPerTick}, {@link #carryMps}, {@link #ticksSinceShip} and
     * {@link #standingOn} answer for its vehicle (since 0.1.16). {@link #keepRiding},
     * {@link #releaseRiding} and {@link #letGo} still act on the entity given.
     */
    private static Entity body(Entity entity) {
        Entity root = entity.getRootVehicle();
        return root == null ? entity : root;
    }

    /** The yaw (degrees) VS turned the entity by last tick while carrying it; 0 otherwise. */
    public static double addedYawLastTick(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return 0.0;
        try {
            return b.addedYaw(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return 0.0;
        }
    }

    /**
     * Keeps VS treating the entity as a rider of {@code ship}, the way it treats anyone who has
     * just stood on its deck: VS moves and turns it with the ship at the end of every tick and
     * gives it the ship's motion when the registration lapses (call every tick you hold it).
     * The boarding impulse the registration would fire is cancelled, and VS's next wipe of the
     * registration on a collision mismatch is waived, since whatever holds the entity moves it
     * into and out of things. That waiver stays armed until VS uses it, so call
     * {@link #releaseRiding} when the hold ends. Call it on each side that simulates the entity.
     *
     * @return false if it couldn't be applied (VS absent, entity untracked)
     */
    public static boolean keepRiding(Entity entity, ShipRef ship) {
        return keepRiding(entity, ship.id());
    }

    /** As {@link #keepRiding(Entity, ShipRef)}, by ship id. */
    public static boolean keepRiding(Entity entity, long shipId) {
        if (shipId == ShipRef.NO_ID) return false;
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.keepRiding(entity, shipId);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /**
     * For a body getting off a vehicle that {@code ship} carries (from {@code EntityMountEvent}, before it has left the
     * vehicle): VS carries it with that ship from this tick on, as anyone who stands on the deck. By itself VS leaves it
     * out for a tick, and one that is still in the air until it lands, while the deck moves on under it. A body with
     * nothing of the ship under it is let go of a tick later with the ship's motion ({@link ShipCarry}). Call it on each
     * side.
     *
     * @return false if it couldn't be applied (VS absent, entity untracked)
     * @since 0.1.170
     */
    public static boolean stepOff(Entity entity, ShipRef ship) {
        Objects.requireNonNull(entity, "entity");
        if (ship.id() == ShipRef.NO_ID) return false;
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            if (!b.stepOff(entity, ship.id())) return false;
            PUT_DOWN.put(entity, entity.tickCount);
            return true;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /** The bodies put down on a ship ({@link #stepOff}), with their tick then. */
    private static final java.util.Map<Entity, Integer> PUT_DOWN = new com.google.common.collect.MapMaker().weakKeys().makeMap();

    /**
     * Whether the body was put down on a ship within its last {@code ticks} ticks ({@link #stepOff}): out of a seat or a
     * vehicle, or where the server put it. The ship carries it from then on, but nobody has measured that yet: whoever
     * reads its speed finds it standing still in the middle of a ship that isn't.
     *
     * @since 0.1.170
     */
    public static boolean putDownLately(Entity entity, int ticks) {
        Integer at = PUT_DOWN.get(entity);
        return at != null && entity.tickCount - at >= 0 && entity.tickCount - at <= ticks;
    }

    /**
     * Ends a {@link #keepRiding} hold: disarms the collision-wipe waiver it left armed, so the
     * first genuine mismatch after release is handled by VS as usual. The ship registration
     * itself is left to lapse on its own, which is what hands the entity the ship's motion.
     */
    public static void releaseRiding(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return;
        try {
            b.releaseRiding(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
        }
    }

    /**
     * Makes Valkyrien Skies stop carrying the entity with its ship now, rather than for up to
     * 25 ticks after it last stood on the deck (the window VS keeps dragging jumpers and
     * anything knocked off, turning them with a spinning ship all the while). On its next drag
     * pass VS instead gives the entity, as velocity, the motion the ship gave it over the last
     * tick, so it leaves with the deck's momentum and flies straight. Landing on a deck again
     * registers it again as usual (and VS takes that deck's motion back out of its velocity).
     * Call it on the side that simulates the entity: the server for mobs and items, the
     * player's own client for a player.
     *
     * @return true if VS was carrying the entity and has let go
     * @since 0.1.12
     */
    public static boolean letGo(Entity entity) {
        return letGo(entity, ShipRef.NO_ID, true);
    }

    /**
     * As {@link #letGo(Entity)}, but only if the ship carrying the entity is {@code ship}
     * ({@link ShipRef#NO_ID}: any). {@code keepMomentum} false drops VS's hand-off: for a body
     * whose new velocity was just set by whatever struck it (a hull hit), which the deck's
     * motion must not be added to.
     *
     * @since 0.1.12
     */
    public static boolean letGo(Entity entity, long ship, boolean keepMomentum) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.letGo(entity, ship, keepMomentum);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /** The ship the entity's vehicle (seat) is mounted on, or null. */
    @Nullable
    public static ShipRef mountedTo(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return null;
        try {
            return b.mountedTo(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return null;
        }
    }

    /**
     * Whether Valkyrien Skies draws this entity with a ship's render transform: seated on a ship
     * (a helm, a VS or Create seat), living in a shipyard, or riding something that does. VS then
     * turns the model with the ship; a GUI portrait of it (the inventory paper doll) must not
     * turn, which is what Camafy's own client hook uses this for. Client thread; false without
     * VS.
     *
     * @since 0.1.3
     */
    public static boolean drawnWithShipTransform(Entity entity, float partialTick) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.drawnWithShipTransform(entity, partialTick);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /**
     * How Valkyrien Skies draws an entity it draws with a ship's render transform ({@link #drawnWithShipTransform}):
     * VS's hook moves the pose to {@code origin} (world) and then turns and scales it by the ship's render rotation and
     * scaling, so whatever the dispatcher draws after it in that pose (the model, and vanilla's shadow) is turned with
     * the ship. {@code moved} is false when VS only turns the pose where vanilla put it (a rider of something living
     * in a shipyard): the origin is then the entity's own drawn position.
     *
     * @since 0.1.36
     */
    public record DrawnPose(Vec3 origin, org.joml.Quaternionf rotation, org.joml.Vector3f scale, boolean moved) {
    }

    /**
     * How Valkyrien Skies draws this entity with a ship's render transform this frame, or null when it doesn't (or
     * without VS). A seated rider's shadow is drawn from it ({@code client.render.ShipShadows}): vanilla's, drawn in
     * VS's turned pose, came out on its side and off to one side under a sideways seat. Client thread.
     *
     * @since 0.1.36
     */
    @Nullable
    public static DrawnPose drawnPose(Entity entity, float partialTick) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return null;
        try {
            return b.drawnPose(entity, partialTick);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return null;
        }
    }

    /** Whether VS's dragger will carry this kind of entity at all. */
    public static boolean isDraggable(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.isDraggable(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    /**
     * Whether the entity's box overlaps a ship whose chunks aren't all loaded, in which case
     * VS cancels its every move (it looks frozen). Diagnostic.
     */
    public static boolean isCollidingWithUnloadedShips(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.collidingWithUnloadedShips(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }

    // ---- ship-space interpolation (client) -------------------------------------------------

    /**
     * The entity's pending ship-space interpolation, as VS's movement packet handler stored it;
     * null without VS or for an untracked entity.
     */
    @Nullable
    public static ShipLerp lerp(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return null;
        try {
            return b.lerp(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return null;
        }
    }

    /** Drops any pending ship-space interpolation (e.g. when a vanilla movement packet arrives). */
    public static void cancelShipLerp(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return;
        try {
            b.setLerpSteps(entity, 0);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
        }
    }

    /**
     * One step of VS's own ship-space interpolation (what it does for living entities before
     * their AI step), for entities VS doesn't step itself.
     *
     * @return whether a step was pending and the ship was found
     */
    public static boolean stepShipLerp(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        VsBackend b = VsSupport.ready(VsSupport.ENTITIES);
        if (b == null) return false;
        try {
            return b.stepShipLerp(entity);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.ENTITIES, t);
            return false;
        }
    }
}
