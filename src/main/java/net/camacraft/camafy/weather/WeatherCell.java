package net.camacraft.camafy.weather;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * One local weather: a type over a circular area of the world (every height, or a band of heights),
 * with an intensity that falls off toward the edge, a lifetime with fade-in and fade-out, and an
 * optional drift. Cells are server-authoritative; clients get the ones near them and move and fade
 * them in step between updates.
 *
 * <p>This read-only view is what both sides share (the server's live cells implement
 * {@link ServerWeatherCell}, which adds the controls). Positions are world block coordinates;
 * velocities are blocks per tick.
 */
public interface WeatherCell {
    /** Unique within its dimension for the life of the world. */
    long id();

    ResourceLocation typeId();

    /** The registered type, or null on a client whose mods don't register it (server-only weather mods). */
    @Nullable WeatherType type();

    /** The vanilla-facing properties (from the type, or as synced when the client lacks the type). */
    CellProfile profile();

    /** Centre, X. */
    double x();

    /** Centre, Z. */
    double z();

    /** Centre X between the last tick and this one (the client's render position). The server returns {@link #x()}. */
    default double x(float partialTick) {
        return x();
    }

    /** Centre Z between the last tick and this one. The server returns {@link #z()}. */
    default double z(float partialTick) {
        return z();
    }

    /** Drift, blocks per tick (zero while the {@code doWeatherCycle} gamerule is off). */
    double velocityX();

    double velocityZ();

    double radius();

    /**
     * How the radius changes each tick, blocks per tick: positive while the cell grows, negative while
     * it shrinks, 0 for a cell that keeps its size (the default). Both sides step it, so a client sees
     * a cell grow smoothly between updates ({@link ServerWeatherCell#setRadiusRate}).
     *
     * @since 0.1.16
     */
    default double radiusRate() {
        return 0.0;
    }

    /**
     * The radius between the last tick and this one (the client's render radius). The server returns
     * {@link #radius()}.
     *
     * @since 0.1.16
     */
    default double radius(float partialTick) {
        return radius();
    }

    /** The outer fraction of the radius over which intensity falls from full to zero. */
    float falloff();

    /** Peak intensity, 0 to 1 (a storm's severity). */
    float strength();

    /** The fade envelope, 0 to 1: rises after the cell starts, falls after it ends. */
    float fade();

    /** Whether the cell has ended and is fading out. */
    boolean ending();

    /** Ticks since the cell started. */
    int age();

    /** A random seed fixed for the cell's life (for deterministic visuals on every client). */
    long seed();

    /** Extra data the type keeps with the cell (saved and synced). Treat as read-only on the client. */
    CompoundTag data();

    /** {@link #strength()} × {@link #fade()}: the intensity at the cell's core right now. */
    default float peakIntensity() {
        return strength() * fade();
    }

    /**
     * The strength the cell is moving toward, and how much it moves a tick (0: it stands at its strength). Both sides
     * move it, so a stage's ramp costs one update.
     *
     * @since 0.1.60
     */
    default float strengthTarget() {
        return strength();
    }

    /** @since 0.1.60 */
    default float strengthRate() {
        return 0.0F;
    }

    /**
     * The intensity of what falls at the centre, 0 to 1: the plain intensity with the strength taken through the
     * profile's precipitation floor ({@link CellProfile#precipitationScale}). Nothing below the floor: an overcast cell.
     *
     * @since 0.1.60
     */
    default float peakPrecipitationIntensity() {
        return profile().precipitationScale(strength()) * fade();
    }

    /**
     * The intensity of what falls at a point (see {@link #peakPrecipitationIntensity}): what the rain level, the
     * precipitation drawn and the effects of the precipitation itself read. Equal to {@link #intensityAt} for a type
     * with no floor.
     *
     * @since 0.1.60
     */
    default float precipitationIntensityAt(double x, double y, double z, float partialTick) {
        float s = strength();
        if (s <= 0.0F) return 0.0F;
        float i = intensityAt(x, y, z, partialTick);
        return i <= 0.0F ? 0.0F : i * (profile().precipitationScale(s) / s);
    }

    /** @since 0.1.60 */
    default float precipitationIntensityAt(double x, double y, double z) {
        return precipitationIntensityAt(x, y, z, 1.0F);
    }

    /**
     * The intensity of the cell's ambience at a point (its darkening, its cover), 0 to 1: the plain intensity with the
     * strength taken through the profile's ambience floor ({@link CellProfile#ambienceScale}), so an overcast cell is
     * already grey. Equal to {@link #intensityAt} for a type with no floor.
     *
     * @since 0.1.60
     */
    default float ambienceIntensityAt(double x, double y, double z, float partialTick) {
        float s = strength();
        if (s <= 0.0F) return 0.0F;
        float i = intensityAt(x, y, z, partialTick);
        return i <= 0.0F ? 0.0F : i * (profile().ambienceScale(s) / s);
    }

    /** Intensity at a point, 0 to 1: fade × strength × edge falloff, 0 outside the cell. */
    default float intensityAt(double x, double y, double z) {
        return intensityAt(x, y, z, 1.0F);
    }

    /** As {@link #intensityAt(double, double, double)}, at an interpolated position on the client. */
    default float intensityAt(double x, double y, double z, float partialTick) {
        CellProfile p = profile();
        if (y < p.minY() || y >= (double) p.maxY() + 1.0) return 0.0F;
        return (float) edgeFactor(x - x(partialTick), z - z(partialTick), radius(partialTick), falloff()) * peakIntensity();
    }

    /** How far {@code (x, z)} is inside the edge (negative outside), in blocks. */
    default double insideBy(double x, double z) {
        double dx = x - x(), dz = z - z();
        return radius() - Math.sqrt(dx * dx + dz * dz);
    }

    /** Whether the point is inside the cell's area and heights, whatever its fade (a cell still fading in covers its area). */
    default boolean covers(double x, double y, double z) {
        CellProfile p = profile();
        return y >= p.minY() && y < (double) p.maxY() + 1.0 && containsColumn(x, z);
    }

    /** Whether the cell's area contains the column {@code (x, z)}. */
    default boolean containsColumn(double x, double z) {
        double dx = x - x(), dz = z - z();
        double r = radius();
        return dx * dx + dz * dz < r * r;
    }

    /**
     * The edge falloff alone, 0 to 1: 1 inside the core, a smoothstep down to 0 across the outer
     * {@code falloff} fraction of the radius, 0 outside.
     */
    static double edgeFactor(double dx, double dz, double radius, float falloff) {
        double d2 = dx * dx + dz * dz;
        if (d2 >= radius * radius) return 0.0;
        double edge = radius * Mth.clamp(falloff, 0.0F, 1.0F);
        double inner = radius - edge;
        if (d2 <= inner * inner) return 1.0;
        double t = (radius - Math.sqrt(d2)) / edge;
        return t * t * (3.0 - 2.0 * t);
    }
}
