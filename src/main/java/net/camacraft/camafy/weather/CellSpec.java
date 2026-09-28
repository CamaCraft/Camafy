package net.camacraft.camafy.weather;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * A request for a new cell ({@link Weathers#spawn}). Anything left unset is sampled from the type:
 * radius, duration, strength, drift.
 * <pre>{@code
 * Weathers.spawn(level, CellSpec.of(STORM).at(x, z).radius(120).duration(6000));
 * }</pre>
 */
public final class CellSpec {
    final WeatherType type;
    double x, z;
    boolean positioned;
    @Nullable Double radius;
    @Nullable Integer duration;
    @Nullable Float strength;
    @Nullable Double velocityX, velocityZ;
    boolean fullIntensity;
    @Nullable CompoundTag data;

    private CellSpec(WeatherType type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    public static CellSpec of(WeatherType type) {
        return new CellSpec(type);
    }

    public WeatherType type() {
        return type;
    }

    /** The centre (required). */
    public CellSpec at(double x, double z) {
        this.x = x;
        this.z = z;
        this.positioned = true;
        return this;
    }

    public CellSpec radius(double blocks) {
        if (!(blocks > 0)) throw new IllegalArgumentException("radius must be > 0");
        this.radius = blocks;
        return this;
    }

    /** Lifetime in ticks, or {@code -1} to last until ended. */
    public CellSpec duration(int ticks) {
        this.duration = ticks;
        return this;
    }

    public CellSpec strength(float strength) {
        this.strength = strength;
        return this;
    }

    /** Drift, blocks per tick (default: the type's drift rule). */
    public CellSpec velocity(double vx, double vz) {
        this.velocityX = vx;
        this.velocityZ = vz;
        return this;
    }

    /** Start at full intensity instead of fading in. */
    public CellSpec fullIntensity() {
        this.fullIntensity = true;
        return this;
    }

    public CellSpec data(CompoundTag data) {
        this.data = data.copy();
        return this;
    }

    // ---- what was asked for (read by Camafy when it starts the cell) ----

    public boolean hasPosition() { return positioned; }
    public double x() { return x; }
    public double z() { return z; }
    public @Nullable Double requestedRadius() { return radius; }
    public @Nullable Integer requestedDuration() { return duration; }
    public @Nullable Float requestedStrength() { return strength; }
    public @Nullable Double requestedVelocityX() { return velocityX; }
    public @Nullable Double requestedVelocityZ() { return velocityZ; }
    public boolean startsAtFullIntensity() { return fullIntensity; }
    public @Nullable CompoundTag requestedData() { return data; }
}
