package net.camacraft.camafy.client.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipLerp;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * Boats, minecarts and other vehicles on a ship, as a client shows them (patch {@code vs_vehicles_aboard}). Valkyrien Skies
 * 2.4.11 glides mobs in the ship's frame. Anything else it first sets back to where the last frame drew it, up to a tick's
 * way behind, and has it glide forward again by its own means: on a fast ship an empty boat shook by a block, and whoever
 * stood on it fell off. The heading it hands on is the one in the ship's axes, taken for one in the world, and the pitch is
 * converted to degrees twice.
 *
 * <p>Here the vehicle stays where it is, and glides with its heading in the world. A glide whose goal stays put in the world
 * (a minecart's) has it moved along with the ship ({@link GlidesAboard}).
 */
public final class ShipGlide {
    private ShipGlide() {}

    /** What Valkyrien Skies asks for with the place of a body that isn't a mob. */
    public static void begin(Entity entity, double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
        ShipLerp lerp = isKart(entity) ? null : ShipEntities.lerp(entity);
        ShipRef ship = lerp == null || Double.isNaN(lerp.lerpYawOnShip()) ? null : Ships.byId(entity.level(), lerp.shipId());
        double inTheWorld = ship == null ? Double.NaN : ship.yawToWorld(lerp.lerpYawOnShip());
        if (Double.isNaN(inTheWorld)) {
            entity.lerpTo(x, y, z, yaw, pitch, steps, teleport);
            return;
        }
        entity.lerpTo(x, y, z, (float) inTheWorld, (float) Math.toRadians(pitch), steps, teleport);
        if (entity instanceof GlidesAboard vehicle && lerp.lerpPositionOnShip() != null) {
            vehicle.camafy$glideAboard(lerp.shipId(), lerp.lerpPositionOnShip(), lerp.lerpYawOnShip());
        }
    }

    /** MKW Mobility moves Automobility's karts in the ship's frame itself, and knows them by what Valkyrien Skies hands on. */
    private static boolean isKart(Entity entity) {
        return ModPresence.isLoaded("mkwmobility") && EntityType.getKey(entity.getType()).getNamespace().equals("automobility");
    }
}
