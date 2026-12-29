package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.compat.gravity.FrameKind;
import net.camacraft.camafy.compat.gravity.Gravity;
import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.camacraft.camafy.tick.TickRates;
import net.camacraft.camafy.util.math.Units;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.util.EntityDragger;
import org.valkyrienskies.mod.common.util.EntityDraggingInformation;
import org.valkyrienskies.mod.common.util.IEntityDraggingInformationProvider;

/**
 * {@link ShipCarry}'s hands on Valkyrien Skies 2.4.11's dragging record ({@code EntityDraggingInformation}), called from
 * Camafy's mixins: {@code EntityShipStandMixin} (after VS may have counted a body as standing on a ship) and
 * {@code EntityDraggerCarryMixin} (before VS's drag pass).
 */
public final class ShipCarryVs {
    private ShipCarryVs() {}

    /** The dragging record of a body VS tracks; null for one it doesn't. */
    @Nullable
    public static EntityDraggingInformation info(Entity entity) {
        return entity instanceof IEntityDraggingInformationProvider p ? p.getDraggingInformation() : null;
    }

    /**
     * After VS's own code ran (a body's base tick, its move): if VS counted the body as standing on a ship just now and
     * no block of that ship holds it up, VS's word is taken back. A body on the ground then stands on no ship (VS would
     * have said so for the world's ground; another ship holding it counts it itself); one in the air keeps what it had,
     * its carry going on until it leaves the deck. A body that steps from the deck onto another one aboard (a boat) still
     * stands on that ship.
     *
     * <p>What stopped a move can lie beside the body by the time it ends: a car's roof or the rim of a boat stops the way down,
     * and the way sideways then leads off it. Judged by the end alone, that step took the body off its ship, and the ship went
     * on without it. So where the move began counts as well. The next base tick finds that body in the air with the ground flag
     * of that move, and on a client VS counts whoever is less than a block or so over a ship as standing on it there: a base
     * tick knows nothing new of what holds a body up, and leaves everything as it was.
     *
     * @param began the body's box as the move began in which VS's code ran; null where that was its base tick
     */
    public static void afterStand(Entity entity, @Nullable Long before, int ticksBefore, boolean impulseBefore, @Nullable AABB began) {
        EntityDraggingInformation info = info(entity);
        if (info == null) return;
        if (ShipCarry.ignoresShips(entity)) {
            letGoOfSpectator(info);
            return;
        }
        if (!ShipCarry.enabled()) return;
        if (before != null && wordHolds(entity, info)) {
            // what the server's copy of the player ran into is where the client was, not where it is
            if (!before.equals(info.getLastShipStoodOn())) giveBack(info, before, ticksBefore, impulseBefore);
            return;
        }
        Long now = info.getLastShipStoodOn();
        if (now == null) {
            if (began != null && before != null) stoppedByAnotherBody(entity, info, before, ticksBefore, impulseBefore, began);
            return;
        }
        if (info.getTicksSinceStoodOnShip() != 0) return;
        if (now.equals(before) && ticksBefore == 0) return; // counted already this tick, and kept then
        // a glider never stands on a ship, whoever else steers it (WallJump's claim at a wall it brushes)
        boolean gliding = ShipCarry.gliding(entity);
        if (!gliding && ShipCarry.leftAlone(entity)) return;
        Level level = entity.level();
        if (!gliding && (stands(entity, entity.getBoundingBox(), ShipRef.of(level, now)) || began != null && stands(entity, began, ShipRef.of(level, now)))) return;
        ShipCarry.noteRejectedStand();
        // on the ground by this side's own judgement: a body moved from elsewhere carries no ground flag of ours (0.1.158)
        if (began != null && ShipCarry.onGround(entity)) {
            info.setLastShipStoodOn(null);
        } else {
            info.setLastShipStoodOn(before);
            info.setTicksSinceStoodOnShip(ticksBefore);
            info.setShouldImpulseMovement(impulseBefore);
        }
    }

    /**
     * VS takes a body off its ship when anything but a ship cuts its move short. That is meant for the world's blocks: a
     * ship drags nobody through them. Another body does it too: a boat with somebody on it, a player on that boat. Both
     * were then let go of and shot off with the ship's speed. Where no world block touches the body, it gets its ship back
     * ({@link ShipCarry#bodiesAboardHoldEachOther}).
     */
    private static void stoppedByAnotherBody(Entity entity, EntityDraggingInformation info, long before, int ticksBefore, boolean impulseBefore,
                                             AABB began) {
        if (!ShipCarry.bodiesAboardHoldEachOther() || ticksBefore >= EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES) return;
        // a rider held by the ship's own plating too: upright on a level deck it collides as anybody does, and VS judges it
        if (ShipCarry.gliding(entity) || ShipCarry.steeredElsewhere(entity)) return;
        ShipRef ship = ShipRef.of(entity.level(), before);
        if (!ship.exists() || ShipCarry.touchesWorldBlock(entity)) return;
        boolean onBody = standsOnBodyAboard(entity, entity.getBoundingBox(), before) || standsOnBodyAboard(entity, began, before);
        boolean stands = onBody || ShipCarry.standsOn(entity, entity.getBoundingBox(), ship) || ShipCarry.standsOn(entity, began, ship);
        if (!stands && ShipCarry.onGround(entity)) return; // on a body that is on no ship
        giveBack(info, before, stands ? 0 : ticksBefore, impulseBefore);
        if (onBody && entity instanceof ShipStandJudge judge) judge.camafy$setOnBodyAboard(true);
        // VS takes a vehicle's riders off along with it
        for (Entity rider : entity.getPassengers()) {
            EntityDraggingInformation riding = info(rider);
            if (riding != null && riding.getLastShipStoodOn() == null) giveBack(riding, before, stands ? 0 : ticksBefore, false);
        }
        ShipCarry.noteKeptAgainstBody();
    }

    /** A body on a deck rises by no more than this from tick to tick while its ship starts, climbs or brakes (blocks). */
    private static final double RISE = 0.1;

    /**
     * A boat on a deck rises by a hair as its ship starts or climbs, and into whoever stands on it. The game holds nobody up
     * with what they are inside of: they sank through the boat onto the deck. Before its next move such a body is put back
     * on top. Asked for a body whose last move another one aboard held up, on the side that moves it.
     */
    public static void backOnTop(Entity entity) {
        if (!ShipCarry.bodiesAboardHoldEachOther() || !ShipCarry.simulatedHere(entity) || entity.isPassenger() || entity.noPhysics) return;
        ShipRef ship = ShipEntities.standingOn(entity, EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        if (ship == null) return;
        AABB box = entity.getBoundingBox();
        double lift = 0;
        for (Entity other : entity.level().getEntities(entity, box, entity::canCollideWith)) {
            double inside = other.getBoundingBox().maxY - box.minY;
            if (inside > lift && inside <= RISE && ShipEntities.isAboard(other, ship, EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES)) lift = inside;
        }
        if (lift > 0 && entity.level().noCollision(entity, box.move(0, lift, 0).deflate(1.0E-6))) {
            entity.setPos(entity.getX(), entity.getY() + lift, entity.getZ());
        }
    }

    private static void giveBack(EntityDraggingInformation info, long ship, int ticks, boolean impulse) {
        info.setLastShipStoodOn(ship);
        info.setTicksSinceStoodOnShip(ticks);
        info.setShouldImpulseMovement(impulse);
    }

    /**
     * A client sends its word on the ship right before its move, and some mods one more move without it before what they do.
     * Another one, and it is aboard no more.
     */
    private static final int WORD_AND_MOVE = 2, LEFT = WORD_AND_MOVE + 1;

    /** Ticks a client's last word holds. Aboard a moving ship it moves, and speaks, every tick; silent for longer, the server looks for itself. */
    private static final int WORD_TICKS = 10;

    /** And after one move without it: who stepped off onto land and stands still there sends no second one. */
    private static final int WORD_TICKS_MOVED = 2;

    /** How many blocks off the ship's own somebody boards it by their client's word, and stays aboard by it (a leap in weak gravity). */
    private static final double BOARDS_WITHIN = 4.0, ABOARD_WITHIN = 16.0;

    /** How many ticks of the ship's flight a client's move may be behind the place it named, besides twice the time its packets take (up to a second). */
    private static final double MOVE_TICKS = 10.0;
    private static final int MOVE_LATENCY = 1000;

    /**
     * Server: a player's client says it is aboard this ship (VS's {@code PacketPlayerShipMotion}, which VS has just taken
     * in). The client judges by the same rules with the player really in front of it, so its word holds for as long as it
     * comes with every move ({@link ShipCarry#goesByTheClientsWord}), and not longer than half a second. Not while the
     * server waits for an answer to a position it sent: the word is from before that. And not for a place away from the ship:
     * a client that was sent off it into the air names the ship once more before it lets go.
     */
    public static void told(ServerPlayer player, long shipId) {
        EntityDraggingInformation info = info(player);
        if (info == null || !(player instanceof ShipStandJudge judge)) return;
        Long ship = info.getLastShipStoodOn();
        boolean aboard = ship != null && ship == shipId && ShipCarry.goesByTheClientsWord() && !ShipCarry.ignoresShips(player)
                && !(player.connection instanceof AwaitsAnswer waits && waits.camafy$awaitsAnswer());
        boolean before = judge.camafy$movesSinceWord() != ShipStandJudge.NO_WORD;
        if (aboard && !isBy(ShipRef.of(player.level(), shipId), info.getServerRelativePlayerPosition(), before ? ABOARD_WITHIN : BOARDS_WITHIN)) {
            isOff(judge, info);
            return;
        }
        judge.camafy$setMovesSinceWord(aboard ? 0 : ShipStandJudge.NO_WORD);
        if (aboard && info.getTicksSinceStoodOnShip() > 0) info.setTicksSinceStoodOnShip(0);
    }

    /** The next drag pass lets go of the player. Valkyrien Skies counts who names another ship than before as standing on it, for 25 ticks. */
    private static void isOff(ShipStandJudge judge, @Nullable EntityDraggingInformation info) {
        judge.camafy$setMovesSinceWord(LEFT);
        if (info != null && info.getTicksSinceStoodOnShip() < 1) info.setTicksSinceStoodOnShip(1);
    }

    private static boolean isBy(ShipRef ship, @Nullable Vector3dc place, double within) {
        net.minecraft.world.level.levelgen.structure.BoundingBox blocks = place != null && ship.exists() ? ship.shipyardBlocks() : null;
        return blocks != null && AABB.of(blocks).inflate(within / ship.scale()).contains(place.x(), place.y(), place.z());
    }

    /**
     * Server: a move of a player's client, to {@code to} (null: it only turned). The one right after its word has to lead to
     * the place it named, give or take the ship's flight while both were under way: nobody is aboard from somewhere else.
     */
    public static void moved(ServerPlayer player, @Nullable Vec3 to) {
        if (!(player instanceof ShipStandJudge judge) || judge.camafy$movesSinceWord() == ShipStandJudge.NO_WORD) return;
        if (judge.camafy$movesSinceWord() == 0 && to != null && leadsElsewhere(player, to)) {
            isOff(judge, info(player));
        } else judge.camafy$setMovesSinceWord(judge.camafy$movesSinceWord() + 1);
    }

    private static boolean leadsElsewhere(ServerPlayer player, Vec3 to) {
        EntityDraggingInformation info = info(player);
        Vector3dc place = info == null || info.getLastShipStoodOn() == null ? null : info.getServerRelativePlayerPosition();
        if (place == null) return false;
        ShipRef ship = ShipRef.of(player.level(), info.getLastShipStoodOn());
        Vec3 there = ship.toWorld(new Vec3(place.x(), place.y(), place.z()));
        if (there == null) return false;
        double far = ABOARD_WITHIN + (MOVE_TICKS + Math.min(player.latency, MOVE_LATENCY) / 25.0) * ship.travelPerTick(there);
        return there.distanceToSqr(to) > far * far;
    }

    /** Server: the player's client used an item, and sent a move of its own ahead of that. */
    public static void broughtAMove(ServerPlayer player) {
        if (player instanceof ShipStandJudge judge && judge.camafy$movesSinceWord() != ShipStandJudge.NO_WORD) {
            judge.camafy$setMovesSinceWord(Math.max(0, judge.camafy$movesSinceWord() - 1));
        }
    }

    /** Server: the player is somewhere else by the server's word; their client's last one is void. */
    public static void sentAway(ServerPlayer player) {
        if (player instanceof ShipStandJudge judge) judge.camafy$setMovesSinceWord(ShipStandJudge.NO_WORD);
    }

    private static boolean wordHolds(Entity entity, EntityDraggingInformation info) {
        return entity instanceof ServerPlayer && entity instanceof ShipStandJudge judge && judge.camafy$movesSinceWord() <= WORD_AND_MOVE
                && info.getTicksSinceStoodOnShip() <= (judge.camafy$movesSinceWord() < WORD_AND_MOVE ? WORD_TICKS : WORD_TICKS_MOVED)
                && !entity.isPassenger() && ShipCarry.goesByTheClientsWord();
    }

    /** Whether {@code entity} is a player whose client spoke of the ship and moves on without a word of it, or named a place away from it. */
    private static boolean hasLeft(Entity entity) {
        return entity instanceof ServerPlayer && entity instanceof ShipStandJudge judge && judge.camafy$movesSinceWord() > WORD_AND_MOVE
                && judge.camafy$movesSinceWord() != ShipStandJudge.NO_WORD;
    }

    /** Whether the ship, or another body it carries, holds {@code entity} up where its box is {@code box}. */
    private static boolean stands(Entity entity, AABB box, ShipRef ship) {
        return ShipCarry.standsOn(entity, box, ship) || standsOnBodyAboard(entity, box, ship.id());
    }

    /** Whether {@code entity} stands on another body (a boat, a shulker) that the ship carries. */
    private static boolean standsOnBodyAboard(Entity entity, AABB box, long ship) {
        if (!ShipCarry.bodiesAboardHoldEachOther()) return false;
        AABB under = new AABB(box.minX, box.minY - 0.08, box.minZ, box.maxX, box.minY + 0.02, box.maxZ);
        for (Entity other : entity.level().getEntities(entity, under, entity::canCollideWith)) {
            EntityDraggingInformation info = info(other);
            Long on = info == null ? null : info.getLastShipStoodOn();
            if (on != null && on == ship && info.getTicksSinceStoodOnShip() < EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES) return true;
        }
        return false;
    }

    /**
     * Whether nothing keeps a player from the place its client names but bodies its own ship carries: the boat it stands on, a
     * car beside it. The game refuses a move into anything the player wasn't in before. On a ship that starts or climbs the
     * server has that boat a hair higher or further ahead than the client had, so it refused every move, over and over, and
     * the ship flew out from under the player.
     *
     * @param before the player's box as the move began
     */
    public static boolean blockedByBodiesAboardOnly(ServerPlayer player, LevelReader level, AABB before, double x, double y, double z) {
        if (!ShipCarry.bodiesAboardHoldEachOther()) return false;
        ShipRef ship = ShipEntities.standingOn(player, EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        if (ship == null) return false;
        AABB there = player.getBoundingBox().move(x - player.getX(), y - player.getY(), z - player.getZ()).deflate(1.0E-5);
        VoxelShape was = Shapes.create(before.deflate(1.0E-5));
        for (VoxelShape block : level.getBlockCollisions(player, there)) {
            if (!Shapes.joinIsNotEmpty(block, was, BooleanOp.AND)) return false;
        }
        for (Entity other : player.level().getEntities(player, there.inflate(1.0E-7), EntitySelector.NO_SPECTATORS.and(player::canCollideWith))) {
            if (!ShipEntities.isAboard(other, ship, EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES)) return false;
        }
        return true;
    }

    /**
     * A spectator stands on no ship: VS's record of the ship it stood on, the carry window and the motion it would hand
     * over are cleared, so VS's drag pass neither moves nor pushes it ({@link ShipCarry#ignoresShips}).
     */
    private static void letGoOfSpectator(EntityDraggingInformation info) {
        if (info.getLastShipStoodOn() == null && info.getAddedMovementLastTick().lengthSquared() == 0.0) return;
        info.setLastShipStoodOn(null);
        info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        info.setAddedMovementLastTick(new org.joml.Vector3d());
        info.setAddedYawRotLastTick(0.0);
    }

    /**
     * Before VS's drag pass: a carried body that didn't stand on its ship this tick and has no block of it under it any
     * more is let go of now. Its carry window is closed, so the same pass hands it the motion the ship gave it last
     * tick (VS's own hand-off) instead of moving it with the ship.
     */
    public static void beforeDrag(Iterable<? extends Entity> entities) {
        boolean carry = ShipCarry.enabled();
        boolean steps = ShipCarry.stepsTurnWithTheDeck();
        java.util.List<Step> pending = STEPS.get();
        pending.clear();
        for (Entity entity : entities) {
            if (entity instanceof ShipStandJudge judge) {
                if (judge.camafy$spinLeft() > 0) spinTick(entity, judge);
                // (seated, a client says nothing of ships: whoever gets up is judged afresh)
                if (entity.isPassenger()) judge.camafy$setMovesSinceWord(ShipStandJudge.NO_WORD);
                noteCarryYaw(entity, judge);
            }
            if (steps) noteStep(entity, pending);
            if (!carry && !entity.isSpectator()) continue;
            EntityDraggingInformation info = info(entity);
            if (info == null) continue;
            if (ShipCarry.ignoresShips(entity)) {
                letGoOfSpectator(info);
                continue;
            }
            if (!carry) continue;
            Long id = info.getLastShipStoodOn();
            if (id == null) continue;
            int ticks = info.getTicksSinceStoodOnShip();
            if (ticks < 1 || ticks >= EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES) continue;
            // a body that took off and opened its elytra over the deck is let go of at once (carried on, VS's client
            // tells the server it is on the ground and the glide ends)
            boolean gliding = ShipCarry.gliding(entity);
            if (info.getMountedToEntity() || !EntityDragger.isDraggable(entity)) continue;
            boolean left = hasLeft(entity);
            if (!gliding && ShipCarry.leftAlone(entity)) {
                if (!left) continue;
                // VS's window has run out on their client, and every word began it anew here
                sentAway((ServerPlayer) entity);
                info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
                continue;
            }
            if (wordHolds(entity, info)) continue;
            ShipRef ship = ShipRef.of(entity.level(), id);
            if (!ship.exists() || !gliding && !left && ShipCarry.overDeck(entity, ship)) continue;
            if (left) sentAway((ServerPlayer) entity);
            Vector3dc m = info.getAddedMovementLastTick();
            if (!ShipCarry.nearShip(entity, ship, m.length())) {
                // nowhere near the ship (teleported, sent through a portal): no hand-off of the ship's motion
                info.setAddedMovementLastTick(new org.joml.Vector3d());
                ShipCarry.released(entity, id, Vec3.ZERO);
            } else {
                startSpin(entity, info);
                Vector3dc kept = deckMotion(entity, ship, m);
                if (kept != m) info.setAddedMovementLastTick(kept);
                ShipCarry.released(entity, id, new Vec3(kept.x(), kept.y(), kept.z()));
                handToDriver(entity, info, kept);
            }
            // whoever comes down on a lower deck of the same ship has that ship's speed now and boards it anew: VS takes the
            // deck's motion back out of a body only where the ship isn't the one it stood on last (for players Full Stop does
            // it, for what another mod moves that mod)
            if (!(entity instanceof Player) && !PhysicsOwnership.claimed(entity, PhysicsAspect.MOTION)) info.setLastShipStoodOn(null);
            info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        }
    }

    /**
     * What a leaving body keeps of the deck's motion: VS's last step of it, or, where that was next to nothing, a tick of
     * the ship's velocity at the body. The physics runs beside the game, and a tick in which it had nothing new left the
     * ship where it was: who stepped off in that one stopped dead.
     *
     * @since 0.1.170
     */
    private static Vector3dc deckMotion(Entity entity, ShipRef ship, Vector3dc step) {
        Vec3 v = TickRates.of(entity.level()).runsNormally() ? ship.velocityAt(entity.position()) : null;
        if (v == null) return step;
        Vec3 tick = v.scale(1.0 / Units.TICKS_PER_SECOND);
        return Double.isFinite(tick.length()) && step.length() < STILL_TICK * tick.length() ? new org.joml.Vector3d(tick.x, tick.y, tick.z) : step;
    }

    /** A step under this share of a tick of the ship's velocity is one of a tick without any physics frame. */
    private static final double STILL_TICK = 0.25;

    /**
     * A boat or a mount its rider drives off a deck gets the ship's motion on that rider's client, which moves it. VS hands
     * it over on the server alone, and that reached the client ticks later, in place of the speed the vehicle had by then.
     * What another mod moves (a kart) that mod looks after.
     */
    private static void handToDriver(Entity entity, EntityDraggingInformation info, Vector3dc m) {
        if (entity instanceof Player || PhysicsOwnership.claimed(entity, PhysicsAspect.MOTION)) return;
        if (entity.level().isClientSide) {
            if (!entity.isControlledByLocalInstance()) return;
            entity.push(m.x(), m.y(), m.z());
        } else if (!(entity.getControllingPassenger() instanceof Player)) {
            return;
        }
        info.setAddedMovementLastTick(new org.joml.Vector3d());
    }

    /** A carried body's own step this tick, noted before VS's drag pass: the body, its ship, where it was then. */
    private record Step(Entity entity, long shipId, double x, double y, double z) {}

    /** Per thread: the client's and the integrated server's drag passes run on their own threads. */
    private static final ThreadLocal<java.util.List<Step>> STEPS = ThreadLocal.withInitial(java.util.ArrayList::new);

    /** A step longer than this (blocks) is no step (a teleport, a respawn): left alone. */
    private static final double MAX_STEP = 4.0;

    /**
     * Before VS's drag pass ({@link ShipCarry#stepsTurnWithTheDeck}): notes each body VS is about to carry that this side
     * moves itself (on a client the bodies it controls, the local player above all; on a server every body but
     * players, whose moves come from their clients), with where it is now, after its own move of the tick.
     */
    private static void noteStep(Entity entity, java.util.List<Step> pending) {
        EntityDraggingInformation info = info(entity);
        if (info == null) return;
        Long id = info.getLastShipStoodOn();
        if (id == null || !info.isEntityBeingDraggedByAShip() || entity.getVehicle() != null || !EntityDragger.isDraggable(entity)) return;
        if (entity.level().isClientSide ? !entity.isControlledByLocalInstance() : entity instanceof Player) return;
        if (ShipCarry.leftAlone(entity) || ShipCarry.ignoresShips(entity)) return;
        pending.add(new Step(entity, id, entity.getX(), entity.getY(), entity.getZ()));
    }

    /**
     * After VS's drag pass: VS carried each noted body by the deck's motion at where the body was at the start of the
     * tick ({@code xo}: its matrix {@code T_now * T_prev^-1} applied there) and added that to where the body is, so the
     * body's own step of the tick, {@code w = now - xo}, kept its world direction while the deck turned under it. Here the
     * step is turned too, by the same matrix's turn: the body moves by {@code M w - w} more, ending where the deck would
     * have carried it had it stood on it all through the tick. What the step leaves for the next one is turned with it
     * ({@link #turnMomentum}).
     *
     * @since 0.1.43
     */
    public static void afterDrag() {
        java.util.List<Step> pending = STEPS.get();
        if (pending.isEmpty()) return;
        try {
            for (Step s : pending) {
                Entity e = s.entity();
                if (e.isRemoved()) continue;
                EntityDraggingInformation info = info(e);
                if (info == null || info.getLastShipStoodOn() == null || info.getLastShipStoodOn() != s.shipId()) continue;
                double wx = s.x() - e.xo, wy = s.y() - e.yo, wz = s.z() - e.zo;
                double w2 = wx * wx + wy * wy + wz * wz;
                if (!(w2 > 1.0e-10) || w2 > MAX_STEP * MAX_STEP) continue;
                org.valkyrienskies.core.api.ships.Ship ship = VsTyped.resolve(ShipRef.of(e.level(), s.shipId()));
                if (ship == null) continue;
                org.joml.Matrix4d m = new org.joml.Matrix4d(ship.getTransform().getShipToWorld()).mul(ship.getPrevTickTransform().getWorldToShip());
                org.joml.Vector3d turned = m.transformDirection(new org.joml.Vector3d(wx, wy, wz));
                double cx = turned.x - wx, cy = turned.y - wy, cz = turned.z - wz;
                if (!Double.isFinite(cx) || !Double.isFinite(cy) || !Double.isFinite(cz)) continue;
                if (cx * cx + cy * cy + cz * cz < 1.0e-12) continue;
                e.setPos(e.getX() + cx, e.getY() + cy, e.getZ() + cz);
                // ... and it is motion the ship added: VS's record of it says so too. VS draws a carried body between ticks
                // from that record (its pre-render takes the body's own step as now - added - xo and carries xo plus that
                // step with the ship's render pose), so with the old record the drawn body ended each tick a turned step away
                // from where it is and jumped there at the next tick; and VS hands the record on as the deck's motion when
                // it lets go, which is now the deck's motion where the body is, not where it was.
                Vector3dc added = info.getAddedMovementLastTick();
                if (added != null && added.isFinite()) {
                    info.setAddedMovementLastTick(new org.joml.Vector3d(added.x() + cx, added.y() + cy, added.z() + cz));
                }
                ShipCarry.noteStepTurned();
                turnMomentum(e, info, w2);
            }
        } finally {
            pending.clear();
        }
    }

    /**
     * What a body on the deck keeps of its step for the next one (its speed: the step less the ground's friction), turned
     * by the yaw VS turned its look by in the same pass. Left in the world's direction it pulled every step of a walk back
     * from where the player looks, by about 10 degrees on a deck at 30 RPM. Left as it is: the speed of a body in the air
     * (it keeps its heading in the world), a speed greater than the step (a knock or a throw since), that of a mount (it
     * goes where its rider looks, and VS turns no rider) and that of a body in a turned gravity frame.
     */
    private static void turnMomentum(Entity e, EntityDraggingInformation info, double step2) {
        if (!e.onGround() || e.getControllingPassenger() != null || !Gravity.isDefault(e, FrameKind.MOVEMENT)) return;
        Vec3 v = e.getDeltaMovement();
        double yaw = info.getAddedYawRotLastTick();
        if (!Double.isFinite(yaw) || v.x * v.x + v.z * v.z > step2 * 1.0001) return;
        e.setDeltaMovement(v.yRot((float) -Math.toRadians(yaw)));
    }

    /** The share of the latest step in the smoothed carry yaw (about the last ten steps). */
    private static final double CARRY_YAW_SHARE = 0.1;

    /**
     * Keeps a smoothed record of the yaw VS turned a carried body by in its last passes (VS's step on a client is uneven,
     * 2.46 and 3.53 degrees a tick in turn on a deck at 10 RPM, and how far a ship turns in a tick follows the tick rate,
     * so the ship's angular velocity can't stand in for it). Cleared when VS isn't carrying the body.
     */
    private static void noteCarryYaw(Entity entity, ShipStandJudge judge) {
        EntityDraggingInformation info = info(entity);
        if (info == null || info.getLastShipStoodOn() == null || !info.isEntityBeingDraggedByAShip()) {
            if (!Double.isNaN(judge.camafy$carryYawAvg())) judge.camafy$setCarryYawAvg(Double.NaN);
            return;
        }
        double last = info.getAddedYawRotLastTick();
        if (!Double.isFinite(last)) return;
        double avg = judge.camafy$carryYawAvg();
        judge.camafy$setCarryYawAvg(Double.isNaN(avg) ? last : avg + CARRY_YAW_SHARE * (last - avg));
    }

    /** The last ticks of a kept turn ease out over this many ticks. */
    private static final int SPIN_EASE_TICKS = 5;

    /**
     * A body let go of with the ship's momentum keeps the turn the ship gave it ({@link ShipCarry#keepsTheSpin}): the yaw VS
     * added to it in its last drag pass, {@link ShipCarry#spinTicks} more ticks of it. Called as the carry ends, both by
     * {@link #beforeDrag} (a body that left the deck) and by {@code ShipEntities.letGo} with the momentum kept (Full Stop's
     * jump release). Not for passengers, spectators, gliders or a player flying: nothing turned them.
     *
     * @since 0.1.43
     */
    public static void startSpin(Entity entity, EntityDraggingInformation info) {
        if (!ShipCarry.keepsTheSpin() || !(entity instanceof ShipStandJudge judge)) return;
        double rate = info.getAddedYawRotLastTick();
        if (!Double.isFinite(rate)) rate = 0.0;
        // the smoothed turn of its last carried ticks, where there is one the same way (VS's last step alone is uneven)
        // (a tick in which VS's physics didn't move the ship turned it by nothing but a rounding error, of either sign)
        double avg = judge.camafy$carryYawAvg();
        if (Double.isFinite(avg) && Math.abs(avg) > 0.01 && (Math.abs(rate) < 0.01 || Math.signum(avg) == Math.signum(rate))) rate = avg;
        if (Math.abs(rate) < 0.01) return;
        if (entity.isPassenger() || entity.isSpectator() || ShipCarry.gliding(entity)) return;
        if (entity instanceof Player p && p.getAbilities().flying) return;
        int ticks = ShipCarry.spinTicks();
        judge.camafy$setSpin(rate, ticks <= 0 ? Integer.MAX_VALUE : ticks);
        ShipCarry.noteSpinStarted();
    }

    /**
     * One tick of a kept turn: the body's facing turns by the rate (eased out over the last {@value #SPIN_EASE_TICKS}
     * ticks) where VS turned it while carrying it (its yaw, head and body), and the turn ends when the body lands, swims,
     * climbs, glides, sits, flies or is carried by a ship again. On the client only the bodies this client moves turn
     * here (the local player above all); the rest follow the server's packets, where the same turn runs.
     */
    private static void spinTick(Entity entity, ShipStandJudge judge) {
        EntityDraggingInformation info = info(entity);
        boolean carriedAgain = info != null && info.getLastShipStoodOn() != null
                && info.getTicksSinceStoodOnShip() < EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES;
        if (!ShipCarry.keepsTheSpin() || carriedAgain || entity.isRemoved() || entity.onGround() || entity.isInWaterOrBubble()
                || entity.isInLava() || entity.isPassenger() || entity.isSpectator() || ShipCarry.gliding(entity)
                || entity instanceof LivingEntity living && living.onClimbable()
                || entity instanceof Player p && p.getAbilities().flying) {
            judge.camafy$setSpin(0.0, 0);
            return;
        }
        int left = judge.camafy$spinLeft();
        double rate = judge.camafy$spinRate();
        boolean client = entity.level().isClientSide;
        if (!client || entity.isControlledByLocalInstance()) {
            double d = left <= SPIN_EASE_TICKS ? rate * left / (SPIN_EASE_TICKS + 1.0) : rate;
            if (client) {
                // the body this client moves: unwrapped, as VS turns it (and as its own mouse does)
                entity.setYRot((float) (entity.getYRot() + d));
                entity.setYHeadRot((float) (entity.getYHeadRot() + d));
                if (entity instanceof LivingEntity living) living.yBodyRot += (float) d;
            } else {
                entity.setYRot(Mth.wrapDegrees((float) (entity.getYRot() + d)));
                entity.setYHeadRot(Mth.wrapDegrees((float) (entity.getYHeadRot() + d)));
                if (entity instanceof LivingEntity living) living.yBodyRot = Mth.wrapDegrees(living.yBodyRot + (float) d);
            }
        }
        judge.camafy$setSpin(rate, left == Integer.MAX_VALUE ? left : left - 1);
    }
}
