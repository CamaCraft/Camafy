package net.camacraft.camafy.weather;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The base wind of a dimension, before weather cells add to it. A weather mod registers one with
 * {@link Wind#setBaseProvider}; without one the base wind is calm.
 *
 * <p>Camafy doesn't sync the base wind: it must come out the same on the client and the server,
 * so compute it only from what both sides know (the dimension, the position,
 * {@link Level#getGameTime()}, {@link Level#getDayTime()}, and your own synced state), never from
 * a server-only random source or the world seed.
 */
@FunctionalInterface
public interface WindProvider {
    WindProvider CALM = (level, x, y, z) -> Vec3.ZERO;

    /** The base wind at a point, metres (blocks) per second. */
    Vec3 at(Level level, double x, double y, double z);
}
