package net.camacraft.camafy.field;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.NetValidate;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * {@code camafy:field}: the fields a server shows a client. Clientbound only, optional on both sides (a client without
 * the channel is never sent anything). Three messages: {@link Show} (one field, added or put in place of the one of the
 * same id), {@link Hide} (one field away by its id) and {@link Replace} (the whole set, sent at log-in and when the
 * player changes world, so the fields of a world the player left go with it).
 *
 * <p>What arrives is held to the same limits {@link Field} keeps: finite numbers inside the world's limits, at most
 * {@link #MAX_FIELDS} fields in one set.
 *
 * @since 0.1.100
 */
public final class FieldNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("field"), "1");
    /** A client keeps at most this many fields; a server sends no more to one player. */
    public static final int MAX_FIELDS = 64;
    private static final int MAX_DIMENSION = 256;
    private static final int MAX_STYLE = 32;
    /** A move takes at most a day of game time. */
    private static final int MAX_MOVE_TICKS = 20 * 60 * 60 * 24;

    private static boolean registered;

    private FieldNet() {}

    /** Called once from Camafy's mod constructor, on either side. */
    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Show.class, Show::encode, Show::decode, Show::handle);
        NET.clientbound(Hide.class, Hide::encode, Hide::decode, Hide::handle);
        NET.clientbound(Replace.class, Replace::encode, Replace::decode, Replace::handle);
    }

    // ------------------------------------------------------------------ the field on the wire

    private static final int MIN_Y = 1, MAX_Y = 2, TINT_INSIDE = 4, MOVE = 8;

    static void write(FriendlyByteBuf buf, Field f) {
        buf.writeUtf(f.id(), Field.MAX_ID);
        buf.writeUtf(cut(f.dimension(), MAX_DIMENSION), MAX_DIMENSION);
        buf.writeUtf(f.style().id(), MAX_STYLE);
        writeShape(buf, f.shape());
        int flags = (Double.isFinite(f.minY()) ? MIN_Y : 0) | (Double.isFinite(f.maxY()) ? MAX_Y : 0)
                | (f.tintInside() ? TINT_INSIDE : 0) | (f.move() != null ? MOVE : 0);
        buf.writeByte(flags);
        if ((flags & MIN_Y) != 0) buf.writeDouble(f.minY());
        if ((flags & MAX_Y) != 0) buf.writeDouble(f.maxY());
        buf.writeInt(f.color());
        buf.writeInt(f.tintColor());
        buf.writeFloat(f.tintStrength());
        if (f.move() != null) {
            writeShape(buf, f.move().to());
            buf.writeLong(f.move().startTick());
            buf.writeVarInt(Math.min(MAX_MOVE_TICKS, f.move().ticks()));
        }
    }

    static Field read(FriendlyByteBuf buf) {
        String id = buf.readUtf(Field.MAX_ID);
        String dimension = buf.readUtf(MAX_DIMENSION);
        Field.Style style = Field.Style.of(buf.readUtf(MAX_STYLE));
        Field.Shape shape = readShape(buf);
        int flags = buf.readUnsignedByte();
        double minY = (flags & MIN_Y) != 0 ? height(buf.readDouble(), Double.NEGATIVE_INFINITY) : Double.NEGATIVE_INFINITY;
        double maxY = (flags & MAX_Y) != 0 ? height(buf.readDouble(), Double.POSITIVE_INFINITY) : Double.POSITIVE_INFINITY;
        int color = buf.readInt();
        int tintColor = buf.readInt();
        float tintStrength = NetValidate.finiteClamp(buf.readFloat(), 0.0F, 1.0F, 0.0F);
        Field.Move move = null;
        if ((flags & MOVE) != 0) {
            Field.Shape to = readShape(buf);
            long start = buf.readLong();
            int ticks = Math.max(0, Math.min(MAX_MOVE_TICKS, buf.readVarInt()));
            move = new Field.Move(to, start, ticks);
        }
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, (flags & TINT_INSIDE) != 0, style, move);
    }

    private static void writeShape(FriendlyByteBuf buf, Field.Shape s) {
        buf.writeByte(s.kind().ordinal());
        buf.writeDouble(s.x());
        buf.writeDouble(s.z());
        buf.writeDouble(s.halfX());
        buf.writeDouble(s.halfZ());
    }

    private static Field.Shape readShape(FriendlyByteBuf buf) {
        Field.Kind[] kinds = Field.Kind.values();
        Field.Kind kind = kinds[Math.min(kinds.length - 1, buf.readUnsignedByte())];
        // the record's own constructor holds every number finite and inside the world's limits
        return new Field.Shape(kind, buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private static double height(double y, double fallback) {
        return Double.isFinite(y) ? Math.max(-1.0E5, Math.min(1.0E5, y)) : fallback;
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    // ------------------------------------------------------------------ messages

    /** One field, added or put in place of the one of the same id. */
    public record Show(Field field) {
        static void encode(Show m, FriendlyByteBuf buf) {
            write(buf, m.field);
        }

        static Show decode(FriendlyByteBuf buf) {
            return new Show(read(buf));
        }

        static void handle(Show m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.field.FieldsClient.onShow(m.field));
        }
    }

    /** One field away. */
    public record Hide(String id) {
        static void encode(Hide m, FriendlyByteBuf buf) {
            buf.writeUtf(m.id, Field.MAX_ID);
        }

        static Hide decode(FriendlyByteBuf buf) {
            return new Hide(buf.readUtf(Field.MAX_ID));
        }

        static void handle(Hide m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.field.FieldsClient.onHide(m.id));
        }
    }

    /** Every field the player has now: what the client held before goes. */
    public record Replace(List<Field> fields) {
        static void encode(Replace m, FriendlyByteBuf buf) {
            int n = Math.min(MAX_FIELDS, m.fields.size());
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) write(buf, m.fields.get(i));
        }

        static Replace decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_FIELDS) throw new IllegalArgumentException("camafy:field: " + n + " fields in one set");
            List<Field> fields = new ArrayList<>(n);
            for (int i = 0; i < n; i++) fields.add(read(buf));
            return new Replace(fields);
        }

        static void handle(Replace m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.field.FieldsClient.onReplace(m.fields));
        }
    }
}
