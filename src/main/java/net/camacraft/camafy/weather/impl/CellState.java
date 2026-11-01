package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.CellProfile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** One cell as sent to a client: everything the client needs to draw it and move it in step. */
public record CellState(long id, int revision, ResourceLocation type, CellProfile profile,
                        double x, double z, double vx, double vz, double radius, double radiusRate, float falloff,
                        float strength, float strengthTarget, float strengthRate, float fade, boolean ending, int age, long seed,
                        @Nullable CompoundTag data) {

    static CellState of(CellImpl c) {
        return new CellState(c.id, c.revision, c.typeId, c.profile, c.x, c.z, c.vx, c.vz, c.radius, c.radiusRate, c.falloff,
                c.strength, c.strengthTarget, c.strengthRate, c.fade, c.ending, c.age, c.seed, c.data.isEmpty() ? null : c.data.copy());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarLong(id);
        buf.writeVarInt(revision);
        buf.writeResourceLocation(type);
        profile.write(buf);
        buf.writeDouble(x);
        buf.writeDouble(z);
        buf.writeDouble(vx);
        buf.writeDouble(vz);
        buf.writeDouble(radius);
        buf.writeDouble(radiusRate);
        buf.writeFloat(falloff);
        buf.writeFloat(strength);
        buf.writeFloat(strengthTarget);
        buf.writeFloat(strengthRate);
        buf.writeFloat(fade);
        buf.writeBoolean(ending);
        buf.writeVarInt(age);
        buf.writeLong(seed);
        buf.writeNbt(data);
    }

    public static CellState read(FriendlyByteBuf buf) {
        return new CellState(buf.readVarLong(), buf.readVarInt(), buf.readResourceLocation(), CellProfile.read(buf),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readVarInt(), buf.readLong(), buf.readNbt());
    }
}
