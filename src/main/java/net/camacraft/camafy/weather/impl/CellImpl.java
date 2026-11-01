package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.ServerWeatherCell;
import net.camacraft.camafy.weather.WeatherEvent;
import net.camacraft.camafy.weather.WeatherType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/** A live cell on the server. */
public final class CellImpl extends CellBase implements ServerWeatherCell {
    final LevelWeather owner;
    int remaining;
    /** Bumped on every change clients can't predict; a player is sent the cell when it differs from what they have. */
    int revision;
    boolean removed;
    /** Camafy never re-aims this cell's drift along the wind (a mod moves it with others). */
    boolean driftLocked;

    CellImpl(LevelWeather owner, long id, WeatherType type) {
        super(id, type.id(), type, type.profile());
        this.owner = owner;
    }

    @Override public ServerLevel level() { return owner.level; }
    @Override public WeatherType type() { return type; }
    @Override public int remaining() { return remaining; }

    @Override
    public void setRemaining(int ticks) {
        this.remaining = ticks;
    }

    @Override
    public void end() {
        owner.end(this, WeatherEvent.Cause.API);
    }

    @Override
    public void remove() {
        owner.remove(this, WeatherEvent.Cause.API);
    }

    @Override
    public void moveTo(double x, double z) {
        this.x = this.prevX = x;
        this.z = this.prevZ = z;
        owner.reindex = true;
        markChanged();
    }

    @Override
    public void setVelocity(double vx, double vz) {
        this.vx = vx;
        this.vz = vz;
        owner.reindex = true;
        markChanged();
    }

    @Override
    public void setRadius(double radius) {
        if (!(radius > 0)) throw new IllegalArgumentException("radius must be > 0");
        this.radius = this.prevRadius = radius;
        owner.reindex = true;
        markChanged();
    }

    @Override
    public void setRadiusRate(double blocksPerTick) {
        if (Double.isNaN(blocksPerTick)) throw new IllegalArgumentException("radius rate must be a number");
        if (this.radiusRate == blocksPerTick) return;
        this.radiusRate = blocksPerTick;
        owner.reindex = true;
        markChanged();
    }

    @Override
    public boolean isDriftLocked() {
        return driftLocked;
    }

    @Override
    public void setDriftLocked(boolean locked) {
        if (driftLocked == locked) return;
        driftLocked = locked;
        owner.setDirty();
    }

    @Override
    public void setStrength(float strength) {
        this.strength = Mth.clamp(strength, 0, 1);
        this.strengthRate = 0.0F;
        markChanged();
    }

    @Override
    public void setStrengthTarget(float target, float perTick) {
        target = Mth.clamp(target, 0, 1);
        if (perTick <= 0.0F || Math.abs(target - strength) < 1.0E-5F) {
            setStrength(target);
            return;
        }
        if (strengthRate == perTick && strengthTarget == target) return;
        this.strengthTarget = target;
        this.strengthRate = perTick;
        markChanged();
    }

    @Override
    public void setFade(float fade) {
        this.fade = this.prevFade = Mth.clamp(fade, 0, 1);
        markChanged();
    }

    @Override
    public CompoundTag data() {
        return data;
    }

    @Override
    public void markChanged() {
        revision++;
        owner.changed = true;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Id", id);
        tag.putString("Type", typeId.toString());
        tag.putDouble("X", x);
        tag.putDouble("Z", z);
        tag.putDouble("VX", vx);
        tag.putDouble("VZ", vz);
        tag.putDouble("Radius", radius);
        if (radiusRate != 0.0) tag.putDouble("RadiusRate", radiusRate);
        if (driftLocked) tag.putBoolean("DriftLocked", true);
        tag.putFloat("Falloff", falloff);
        tag.putFloat("Strength", strength);
        if (strengthRate > 0.0F) {
            tag.putFloat("StrengthTarget", strengthTarget);
            tag.putFloat("StrengthRate", strengthRate);
        }
        tag.putFloat("Fade", fade);
        tag.putBoolean("Ending", ending);
        tag.putInt("Age", age);
        tag.putInt("Remaining", remaining);
        tag.putLong("Seed", seed);
        if (!data.isEmpty()) tag.put("Data", data.copy());
        return tag;
    }

    static CellImpl load(LevelWeather owner, WeatherType type, CompoundTag tag) {
        CellImpl c = new CellImpl(owner, tag.getLong("Id"), type);
        c.x = c.prevX = tag.getDouble("X");
        c.z = c.prevZ = tag.getDouble("Z");
        c.vx = tag.getDouble("VX");
        c.vz = tag.getDouble("VZ");
        c.radius = c.prevRadius = Math.max(1.0, tag.getDouble("Radius"));
        c.radiusRate = tag.getDouble("RadiusRate");
        c.driftLocked = tag.getBoolean("DriftLocked");
        c.falloff = tag.getFloat("Falloff");
        c.strength = tag.getFloat("Strength");
        c.strengthTarget = tag.getFloat("StrengthTarget");
        c.strengthRate = tag.getFloat("StrengthRate");
        c.fade = c.prevFade = tag.getFloat("Fade");
        c.ending = tag.getBoolean("Ending");
        c.age = tag.getInt("Age");
        c.remaining = tag.getInt("Remaining");
        c.seed = tag.getLong("Seed");
        c.data = tag.getCompound("Data");
        return c;
    }

    static ResourceLocation savedType(CompoundTag tag) {
        return ResourceLocation.tryParse(tag.getString("Type"));
    }
}
