package net.camacraft.camafy.compat.vs;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * An entity's pending ship-space interpolation, as VS's client packet handler stored it (see
 * {@link ShipEntities#lerp}). All positions are in the ship's space.
 *
 * @param shipId                 the ship the entity last stood on, or {@link ShipRef#NO_ID}
 * @param lerpPositionOnShip     where the packet says the entity should be, or null
 * @param lerpYawOnShip          the packet's yaw in the ship's axes, <b>radians</b> in VS's own
 *                               convention (see {@link ShipRef#yawToWorld}), NaN when absent
 * @param lerpSteps              interpolation steps left; 0 or less means none pending
 * @param relativePositionOnShip where the entity was on the ship before the packet, or null
 * @param carried                whether VS is carrying the entity at the moment
 */
public record ShipLerp(long shipId, @Nullable Vec3 lerpPositionOnShip, double lerpYawOnShip, int lerpSteps,
                       @Nullable Vec3 relativePositionOnShip, boolean carried) {

    /** Whether an interpolation step is pending. */
    public boolean pending() {
        return lerpSteps > 0;
    }
}
