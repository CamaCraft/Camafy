package net.camacraft.camafy.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** {@link FriendlyByteBuf} helpers for types vanilla doesn't write, and for enums that must never disconnect. */
public final class Codecs {
    private Codecs() {}

    public static void writeVec3(FriendlyByteBuf buf, Vec3 v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    public static Vec3 readVec3(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    /** Float precision is plenty for directions and velocities. */
    public static void writeVec3f(FriendlyByteBuf buf, Vec3 v) {
        buf.writeFloat((float) v.x);
        buf.writeFloat((float) v.y);
        buf.writeFloat((float) v.z);
    }

    public static Vec3 readVec3f(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public static void writeQuaternion(FriendlyByteBuf buf, Quaternionf q) {
        buf.writeFloat(q.x);
        buf.writeFloat(q.y);
        buf.writeFloat(q.z);
        buf.writeFloat(q.w);
    }

    public static Quaternionf readQuaternion(FriendlyByteBuf buf) {
        return new Quaternionf(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public static <E extends Enum<E>> void writeEnum(FriendlyByteBuf buf, E value) {
        buf.writeVarInt(value.ordinal());
    }

    /** Reads an enum written by {@link #writeEnum}; an out-of-range ordinal gives {@code fallback}. */
    public static <E extends Enum<E>> E readEnum(FriendlyByteBuf buf, E[] values, E fallback) {
        int ordinal = buf.readVarInt();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : fallback;
    }
}
