package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.world.entity.Entity;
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
        if (entity.onGround()) {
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
        for (Entity entity : entities) {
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
                ShipCarry.released(entity, id, new Vec3(m.x(), m.y(), m.z()));
            }
            info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        }
    }
}
