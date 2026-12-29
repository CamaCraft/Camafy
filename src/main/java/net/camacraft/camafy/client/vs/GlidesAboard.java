package net.camacraft.camafy.client.vs;

import net.minecraft.world.phys.Vec3;

/** A vehicle that glides to where the server last said it is, in the world. On a ship that place moves on with the ship. */
public interface GlidesAboard {
    /**
     * The glide just begun goes to {@code spot} of the ship, wherever the ship takes it meanwhile.
     *
     * @param yaw the heading there, in the ship's axes (as Valkyrien Skies keeps it: radians)
     */
    void camafy$glideAboard(long ship, Vec3 spot, double yaw);
}
