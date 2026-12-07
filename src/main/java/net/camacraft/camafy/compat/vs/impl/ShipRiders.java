package net.camacraft.camafy.compat.vs.impl;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.core.api.world.ShipWorld;
import org.valkyrienskies.mod.common.util.EntityDraggingInformation;

/**
 * The typed side of {@code compat.genesis.GenesisRiders}: what Valkyrien Skies 2.4.11 knows about an entity standing on a
 * ship (its dragging record) and a ship's poses, for a ship that is being moved between worlds. A ship in transit is
 * looked up in every dimension ({@link #ship}), unlike {@link VsTyped#any}. Ships pass as {@code Object} so the caller
 * loads without VS; only loaded with VS present itself.
 */
public final class ShipRiders {
    /** How far a ship's pose may move in one tick and still count as the same world (anything larger is the jump between worlds). */
    private static final double SAME_WORLD_STEP = 256.0;

    private ShipRiders() {
    }

    /** The ship with this id wherever it is, loaded or not, or null. */
    @Nullable
    public static Object ship(ServerLevel anyLevel, long id) {
        ShipWorld world = VsTyped.shipWorld(anyLevel);
        if (world == null) return null;
        Ship ship = world.getLoadedShips().getById(id);
        return ship != null ? ship : world.getAllShips().getById(id);
    }

    /** The ship VS is carrying the entity with right now (standing on its deck, not seated), or {@code Long.MIN_VALUE}. */
    public static long carriedBy(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null || !info.isEntityBeingDraggedByAShip()) return Long.MIN_VALUE;
        Long id = info.getLastShipStoodOn();
        return id == null ? Long.MIN_VALUE : id;
    }

    /**
     * VS stops carrying the entity now and hands it no motion: its ship is about to jump to another world, and the carry
     * (new pose over the old) would throw the entity by the whole distance between the worlds.
     */
    public static void stopCarrying(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return;
        info.setLastShipStoodOn(null);
        info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        info.setAddedMovementLastTick(new Vector3d());
        info.setAddedYawRotLastTick(0.0);
    }

    /** VS carries the entity with {@code shipId} from now on, as if it had just stood on its deck (no boarding impulse). */
    public static void carry(Entity entity, long shipId) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return;
        info.setAddedMovementLastTick(new Vector3d());
        info.setAddedYawRotLastTick(0.0);
        Long current = info.getLastShipStoodOn();
        if (current == null || current != shipId) info.setLastShipStoodOn(shipId);
        info.setTicksSinceStoodOnShip(0);
    }

    /** A world point in the ship's own space, against last tick's pose (the pose the entities standing on it were carried by). */
    public static Vector3d localOf(Object ship, Vec3 world) {
        return ((Ship) ship).getPrevTickTransform().getWorldToShip().transformPosition(new Vector3d(world.x, world.y, world.z));
    }

    /** A ship-space point in the world, against this tick's pose. */
    public static Vector3d worldOf(Object ship, Vector3dc local) {
        return ((Ship) ship).getTransform().getShipToWorld().transformPosition(new Vector3d(local));
    }

    /**
     * Where a ship-space point will be once the ship stands at {@code newPos} turned by {@code rotation} at {@code scale}
     * (VS's own transform: translate, rotate, scale, less the ship's centre of mass in its own space).
     */
    public static Vector3d predictedWorld(Object ship, Vector3dc local, Vector3dc newPos, Quaterniondc rotation, double scale) {
        Vector3dc inShip = ((Ship) ship).getTransform().getPositionInShip();
        return new Matrix4d().translate(newPos).rotate(rotation).scale(scale).translate(-inShip.x(), -inShip.y(), -inShip.z())
                .transformPosition(new Vector3d(local));
    }

    /**
     * Whether the ship has arrived in {@code level}: its claim is there and both its poses (this tick's and last tick's)
     * are in that world, so the carry VS works out between them is a step, not the jump between the worlds.
     */
    public static boolean arrived(Object shipObject, ServerLevel level) {
        Ship ship = (Ship) shipObject;
        if (!VsTyped.inDimension(ship, level)) return false;
        ShipTransform now = ship.getTransform(), before = ship.getPrevTickTransform();
        if (now.getPositionInWorld().distance(before.getPositionInWorld()) > SAME_WORLD_STEP) return false;
        return Math.abs(now.getShipToWorldScaling().x() - before.getShipToWorldScaling().x()) < 1.0E-6;
    }

    /** The ship's velocity, m/s in the world, or zero for a ship that reports none. */
    public static Vec3 velocity(Object ship) {
        if (ship instanceof LoadedServerShip server) {
            Vector3dc v = server.getVelocity();
            if (v != null && v.isFinite()) return new Vec3(v.x(), v.y(), v.z());
        }
        return Vec3.ZERO;
    }
}
