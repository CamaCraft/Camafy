package net.camacraft.camafy.weather;

import net.minecraft.world.phys.Vec3;

/**
 * A weather type's contribution to the wind, per cell. It is evaluated on both sides from the
 * synced cell, so keep it a pure function of its arguments. The presets scale with the cell's
 * intensity at the point, so wind fades in and out with the cell and dies away at its edge.
 */
@FunctionalInterface
public interface CellWind {
    /**
     * The wind this cell adds at a point, metres (blocks) per second.
     *
     * @param intensity the cell's intensity at the point (fade × strength × edge falloff), above 0
     */
    Vec3 at(WeatherCell cell, double x, double y, double z, float intensity);

    /** A steady wind blowing toward {@code degrees} (Minecraft yaw: 0 south, 90 west, 180 north, 270 east). */
    static CellWind uniform(double metresPerSecond, double degrees) {
        double rad = Math.toRadians(degrees);
        double vx = -Math.sin(rad) * metresPerSecond, vz = Math.cos(rad) * metresPerSecond;
        return (cell, x, y, z, intensity) -> new Vec3(vx * intensity, 0.0, vz * intensity);
    }

    /** Wind along the cell's own drift (a storm pushing its weather ahead of it). Calm while it stands still. */
    static CellWind alongDrift(double metresPerSecond) {
        return (cell, x, y, z, intensity) -> {
            double vx = cell.velocityX(), vz = cell.velocityZ();
            double len = Math.sqrt(vx * vx + vz * vz);
            if (len < 1.0E-6) return Vec3.ZERO;
            double s = metresPerSecond * intensity / len;
            return new Vec3(vx * s, 0.0, vz * s);
        };
    }

    /** Wind blowing out from the centre, rising toward the edge (a storm's gust front, a sandstorm's wall). */
    static CellWind outflow(double metresPerSecond) {
        return (cell, x, y, z, intensity) -> {
            double dx = x - cell.x(), dz = z - cell.z();
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < 1.0E-6) return Vec3.ZERO;
            double s = metresPerSecond * intensity * Math.min(1.0, d / cell.radius()) / d;
            return new Vec3(dx * s, 0.0, dz * s);
        };
    }

    /**
     * Wind circling the centre (counter-clockwise seen from above), fastest at half the radius, with
     * an optional pull toward the centre (a cyclone; a tornado with a small radius).
     */
    static CellWind vortex(double tangentialMetresPerSecond, double inflowMetresPerSecond) {
        return (cell, x, y, z, intensity) -> {
            double dx = x - cell.x(), dz = z - cell.z();
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < 1.0E-6) return Vec3.ZERO;
            double u = d / cell.radius();
            double profile = Math.max(0.0, 4.0 * u * (1.0 - u));
            double t = tangentialMetresPerSecond * intensity * profile / d;
            double in = inflowMetresPerSecond * intensity * profile / d;
            return new Vec3(-dz * t - dx * in, 0.0, dx * t - dz * in);
        };
    }
}
