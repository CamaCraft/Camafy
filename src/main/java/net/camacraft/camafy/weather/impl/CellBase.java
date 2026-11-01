package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.CellProfile;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * The state and per-tick motion both sides share, so the client moves and fades a cell exactly as
 * the server does between updates.
 */
public abstract class CellBase implements WeatherCell {
    public final long id;
    public final ResourceLocation typeId;
    public @Nullable WeatherType type;
    public CellProfile profile;
    public double x, z, prevX, prevZ, vx, vz, radius;
    /** How the radius changes each tick (0: it doesn't), and the radius before this tick's step. */
    public double radiusRate, prevRadius;
    public float falloff, strength, fade, prevFade;
    /** The strength the cell moves toward each tick by {@code strengthRate} (a rate of 0: it stands where it is). */
    public float strengthTarget, strengthRate;
    public boolean ending;
    public int age;
    public long seed;
    public CompoundTag data = new CompoundTag();

    /** The bucket square last indexed (see {@link CellIndex}); empty until indexed. */
    int spanMinX = 1, spanMaxX = 0, spanMinZ = 1, spanMaxZ = 0;

    protected CellBase(long id, ResourceLocation typeId, @Nullable WeatherType type, CellProfile profile) {
        this.id = id;
        this.typeId = typeId;
        this.type = type;
        this.profile = profile;
    }

    /** One tick: drift (unless frozen), age, and move the fade envelope toward its target. */
    public void step(boolean frozen) {
        prevX = x;
        prevZ = z;
        prevFade = fade;
        prevRadius = radius;
        if (!frozen) {
            x += vx;
            z += vz;
            if (radiusRate != 0.0) radius = Math.max(1.0, radius + radiusRate);
        }
        // a strength on its way to a target finishes the change it was given, frozen or not (as the fade envelope does)
        if (strengthRate > 0.0F && strength != strengthTarget) {
            strength = strength < strengthTarget ? Math.min(strengthTarget, strength + strengthRate) : Math.max(strengthTarget, strength - strengthRate);
        }
        age++;
        fade = ending ? fade - profile.fadeOutPerTick() : fade + profile.fadeInPerTick();
        // Snap the ends, so float steps can't leave a cell a hair short of full or of gone.
        if (fade < 1.0E-4F) fade = 0.0F;
        else if (fade > 1.0F - 1.0E-4F) fade = 1.0F;
    }

    /** Recomputes the bucket square; true if it changed (the index must be rebuilt). */
    public boolean spanChanged() {
        int a = spanMinX, b = spanMaxX, c = spanMinZ, d = spanMaxZ;
        updateSpan();
        return a != spanMinX || b != spanMaxX || c != spanMinZ || d != spanMaxZ;
    }

    void updateSpan() {
        // A margin of two ticks' drift and growth keeps interpolated (client) positions inside the indexed square.
        double m = radius + 2.0 * (Math.abs(vx) + Math.abs(vz) + Math.abs(radiusRate)) + 1.0;
        spanMinX = Mth.floor(x - m) >> CellIndex.SHIFT;
        spanMaxX = Mth.floor(x + m) >> CellIndex.SHIFT;
        spanMinZ = Mth.floor(z - m) >> CellIndex.SHIFT;
        spanMaxZ = Mth.floor(z + m) >> CellIndex.SHIFT;
    }

    @Override public long id() { return id; }
    @Override public ResourceLocation typeId() { return typeId; }
    @Override public @Nullable WeatherType type() { return type; }
    @Override public CellProfile profile() { return profile; }
    @Override public double x() { return x; }
    @Override public double z() { return z; }
    @Override public double x(float partialTick) { return partialTick >= 1.0F ? x : Mth.lerp(partialTick, prevX, x); }
    @Override public double z(float partialTick) { return partialTick >= 1.0F ? z : Mth.lerp(partialTick, prevZ, z); }
    @Override public double velocityX() { return vx; }
    @Override public double velocityZ() { return vz; }
    @Override public double radius() { return radius; }
    @Override public double radiusRate() { return radiusRate; }
    @Override public double radius(float partialTick) { return partialTick >= 1.0F ? radius : Mth.lerp(partialTick, prevRadius, radius); }
    @Override public float falloff() { return falloff; }
    @Override public float strength() { return strength; }
    @Override public float strengthTarget() { return strengthRate > 0.0F ? strengthTarget : strength; }
    @Override public float strengthRate() { return strengthRate; }
    @Override public float fade() { return fade; }
    @Override public boolean ending() { return ending; }
    @Override public int age() { return age; }
    @Override public long seed() { return seed; }
    @Override public CompoundTag data() { return data; }

    @Override
    public float intensityAt(double px, double py, double pz, float partialTick) {
        if (py < profile.minY() || py >= (double) profile.maxY() + 1.0) return 0.0F;
        float f = partialTick >= 1.0F ? fade : Mth.lerp(partialTick, prevFade, fade);
        if (f <= 0.0F) return 0.0F;
        return (float) WeatherCell.edgeFactor(px - x(partialTick), pz - z(partialTick), radius(partialTick), falloff) * strength * f;
    }

    @Override
    public String toString() {
        return typeId + "#" + id + String.format(java.util.Locale.ROOT, "(%.1f, %.1f r=%.1f)", x, z, radius);
    }
}
