package net.camacraft.camafy.minigame.ui;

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
 * {@code camafy:matchui}: a match's interface to a client. Optional on both sides: a client without it is never sent
 * anything ({@link MatchUi#has}). Clientbound only since protocol 2 (0.1.95, which took the ability keys and the air
 * jump report out): {@link Setup} (whether a change of world clears), {@link WidgetMessage}, {@link Remove} (a widget
 * or a waypoint), {@link Banner}, {@link Feed}, {@link Hint}, {@link WaypointMessage}, {@link Clear}.
 */
public final class MatchUiNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("matchui"), "2");
    private static boolean registered;

    private MatchUiNet() {}

    /** Called once from Camafy's mod constructor, on either side. */
    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Setup.class, Setup::encode, Setup::decode, Setup::handle);
        NET.clientbound(WidgetMessage.class, WidgetMessage::encode, WidgetMessage::decode, WidgetMessage::handle);
        NET.clientbound(Remove.class, Remove::encode, Remove::decode, Remove::handle);
        NET.clientbound(Banner.class, Banner::encode, Banner::decode, Banner::handle);
        NET.clientbound(Feed.class, Feed::encode, Feed::decode, Feed::handle);
        NET.clientbound(Hint.class, Hint::encode, Hint::decode, Hint::handle);
        NET.clientbound(WaypointMessage.class, WaypointMessage::encode, WaypointMessage::decode, WaypointMessage::handle);
        NET.clientbound(Clear.class, Clear::encode, Clear::decode, Clear::handle);
    }

    private static String cut(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max);
    }

    private static void putText(FriendlyByteBuf buf, String text) {
        buf.writeUtf(cut(text, MatchUi.MAX_TEXT), MatchUi.MAX_TEXT);
    }

    private static String takeText(FriendlyByteBuf buf) {
        return buf.readUtf(MatchUi.MAX_TEXT);
    }

    private static void putId(FriendlyByteBuf buf, String id) {
        buf.writeUtf(cut(id, MatchUi.MAX_ID), MatchUi.MAX_ID);
    }

    private static String takeId(FriendlyByteBuf buf) {
        return buf.readUtf(MatchUi.MAX_ID);
    }

    private static <E extends Enum<E>> E pick(E[] values, int index) {
        return values[Math.max(0, Math.min(values.length - 1, index))];
    }

    // ------------------------------------------------------------- to a client

    public record Setup(boolean clearOnWorldChange) {
        static void encode(Setup m, FriendlyByteBuf buf) {
            buf.writeBoolean(m.clearOnWorldChange);
        }

        static Setup decode(FriendlyByteBuf buf) {
            return new Setup(buf.readBoolean());
        }

        static void handle(Setup m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onSetup(m));
        }
    }

    public record WidgetMessage(MatchUi.Widget widget) {
        static void encode(WidgetMessage m, FriendlyByteBuf buf) {
            MatchUi.Widget w = m.widget;
            putId(buf, w.id());
            buf.writeByte(w.kind().ordinal());
            buf.writeByte(w.anchor().ordinal());
            buf.writeShort(w.dx());
            buf.writeShort(w.dy());
            buf.writeFloat(w.scale());
            putText(buf, w.title());
            int lines = Math.min(w.lines().size(), MatchUi.MAX_LINES);
            buf.writeByte(lines);
            for (int i = 0; i < lines; i++) putText(buf, w.lines().get(i));
            buf.writeFloat(w.value());
            buf.writeFloat(w.max());
            buf.writeFloat(w.rate());
            buf.writeInt(w.color());
            buf.writeByte(w.flags());
            int entries = Math.min(w.entries().size(), MatchUi.MAX_ENTRIES);
            buf.writeByte(entries);
            for (int i = 0; i < entries; i++) {
                MatchUi.Entry e = w.entries().get(i);
                putText(buf, e.label());
                putText(buf, e.value());
                buf.writeInt(e.color());
                putId(buf, e.icon());
                buf.writeVarInt(Math.max(0, e.count()));
                buf.writeVarInt(Math.max(0, e.cooldownTicks()));
                buf.writeVarInt(Math.max(0, e.cooldownTotal()));
            }
        }

        static WidgetMessage decode(FriendlyByteBuf buf) {
            String id = takeId(buf);
            MatchUi.Kind kind = pick(MatchUi.Kind.values(), buf.readUnsignedByte());
            MatchUi.Anchor anchor = pick(MatchUi.Anchor.values(), buf.readUnsignedByte());
            int dx = buf.readShort(), dy = buf.readShort();
            float scale = NetValidate.finiteClamp(buf.readFloat(), 0.25F, 4.0F, 1.0F);
            String title = takeText(buf);
            int n = Math.min(buf.readUnsignedByte(), MatchUi.MAX_LINES);
            List<String> lines = new ArrayList<>(n);
            for (int i = 0; i < n; i++) lines.add(takeText(buf));
            float value = NetValidate.finiteOr(buf.readFloat(), 0.0F), max = NetValidate.finiteOr(buf.readFloat(), 0.0F);
            float rate = NetValidate.finiteClamp(buf.readFloat(), -100.0F, 100.0F, 0.0F);
            int color = buf.readInt();
            int flags = buf.readUnsignedByte();
            int count = Math.min(buf.readUnsignedByte(), MatchUi.MAX_ENTRIES);
            List<MatchUi.Entry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                entries.add(new MatchUi.Entry(takeText(buf), takeText(buf), buf.readInt(), takeId(buf), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
            }
            return new WidgetMessage(new MatchUi.Widget(id, kind, anchor, dx, dy, scale, title, lines, value, max, rate, color, flags, entries));
        }

        static void handle(WidgetMessage m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onWidget(m.widget));
        }
    }

    /** Takes a widget or a waypoint away by its id. */
    public record Remove(int what, String id) {
        public static final int WIDGET = 0, WAYPOINT = 1;

        static void encode(Remove m, FriendlyByteBuf buf) {
            buf.writeByte(m.what);
            putId(buf, m.id);
        }

        static Remove decode(FriendlyByteBuf buf) {
            return new Remove(buf.readUnsignedByte(), takeId(buf));
        }

        static void handle(Remove m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onRemove(m.what, m.id));
        }
    }

    public record Banner(String text, String subtitle, int ticks, int color) {
        static void encode(Banner m, FriendlyByteBuf buf) {
            putText(buf, m.text);
            putText(buf, m.subtitle);
            buf.writeVarInt(m.ticks);
            buf.writeInt(m.color);
        }

        static Banner decode(FriendlyByteBuf buf) {
            return new Banner(takeText(buf), takeText(buf), buf.readVarInt(), buf.readInt());
        }

        static void handle(Banner m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onBanner(m.text, m.subtitle, m.ticks, m.color));
        }
    }

    public record Feed(String widget, String line) {
        static void encode(Feed m, FriendlyByteBuf buf) {
            putId(buf, m.widget);
            putText(buf, m.line);
        }

        static Feed decode(FriendlyByteBuf buf) {
            return new Feed(takeId(buf), takeText(buf));
        }

        static void handle(Feed m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onFeed(m.widget, m.line));
        }
    }

    public record Hint(String text, int ticks) {
        static void encode(Hint m, FriendlyByteBuf buf) {
            putText(buf, m.text);
            buf.writeVarInt(m.ticks);
        }

        static Hint decode(FriendlyByteBuf buf) {
            return new Hint(takeText(buf), buf.readVarInt());
        }

        static void handle(Hint m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onHint(m.text, m.ticks));
        }
    }

    public record WaypointMessage(MatchUi.Waypoint waypoint) {
        static void encode(WaypointMessage m, FriendlyByteBuf buf) {
            MatchUi.Waypoint w = m.waypoint;
            putId(buf, w.id());
            putText(buf, w.dimension());
            buf.writeDouble(w.x());
            buf.writeDouble(w.y());
            buf.writeDouble(w.z());
            buf.writeVarInt(w.entityId() + 1);
            putText(buf, w.label());
            buf.writeInt(w.color());
            putId(buf, w.icon());
            buf.writeBoolean(w.distance());
            buf.writeVarInt(Math.max(0, w.ticks()));
        }

        static WaypointMessage decode(FriendlyByteBuf buf) {
            String id = takeId(buf), dimension = takeText(buf);
            double x = NetValidate.finiteOr(buf.readDouble(), 0), y = NetValidate.finiteOr(buf.readDouble(), 0), z = NetValidate.finiteOr(buf.readDouble(), 0);
            return new WaypointMessage(new MatchUi.Waypoint(id, dimension, x, y, z, buf.readVarInt() - 1, takeText(buf), buf.readInt(), takeId(buf),
                    buf.readBoolean(), buf.readVarInt()));
        }

        static void handle(WaypointMessage m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onWaypoint(m.waypoint));
        }
    }

    public record Clear() {
        static void encode(Clear m, FriendlyByteBuf buf) {
        }

        static Clear decode(FriendlyByteBuf buf) {
            return new Clear();
        }

        static void handle(Clear m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.minigame.MatchUiClient.onClear());
        }
    }
}
