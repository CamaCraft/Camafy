package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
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
     * its carry going on until it leaves the deck.
     */
    public static void afterStand(Entity entity, @Nullable Long before, int ticksBefore, boolean impulseBefore) {
        EntityDraggingInformation info = info(entity);
        if (info == null) return;
        if (ShipCarry.ignoresShips(entity)) {
            letGoOfSpectator(info);
            return;
        }
        if (!ShipCarry.enabled()) return;
        Long now = info.getLastShipStoodOn();
        if (now == null || info.getTicksSinceStoodOnShip() != 0) return;
        if (now.equals(before) && ticksBefore == 0) return; // counted already this tick, and kept then
        // a glider never stands on a ship, whoever else steers it (WallJump's claim at a wall it brushes)
        boolean gliding = ShipCarry.gliding(entity);
        if (!gliding && ShipCarry.leftAlone(entity)) return;
        Level level = entity.level();
        if (!gliding && ShipCarry.standsOn(entity, ShipRef.of(level, now))) return;
        ShipCarry.noteRejectedStand();
        // on the ground by this side's own judgement: a body moved from elsewhere carries no ground flag of ours (0.1.158)
        if (ShipCarry.onGround(entity)) {
            info.setLastShipStoodOn(null);
        } else {
            info.setLastShipStoodOn(before);
            info.setTicksSinceStoodOnShip(ticksBefore);
            info.setShouldImpulseMovement(impulseBefore);
        }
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
            if (info.getMountedToEntity() || !EntityDragger.isDraggable(entity) || !gliding && ShipCarry.leftAlone(entity)) continue;
            ShipRef ship = ShipRef.of(entity.level(), id);
            if (!ship.exists() || !gliding && ShipCarry.overDeck(entity, ship)) continue;
            if (!ShipCarry.nearShip(entity, ship)) {
                // nowhere near the ship (teleported, sent through a portal): no hand-off of the ship's motion
                info.setAddedMovementLastTick(new org.joml.Vector3d());
                ShipCarry.released(entity, id, Vec3.ZERO);
            } else {
                Vector3dc m = info.getAddedMovementLastTick();
                startSpin(entity, info);
                ShipCarry.released(entity, id, new Vec3(m.x(), m.y(), m.z()));
            }
            info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        }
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
     * have carried it had it stood on it all through the tick. Its velocity is left alone (it is the body's own, in the
     * world).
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
            }
        } finally {
            pending.clear();
        }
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
        // (a tick in which VS's physics didn't move the ship, under lag, turned it by nothing at all)
        double avg = judge.camafy$carryYawAvg();
        if (Double.isFinite(avg) && Math.abs(avg) > 0.01 && (rate == 0.0 || Math.signum(avg) == Math.signum(rate))) rate = avg;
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
