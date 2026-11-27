package net.camacraft.camafy.screen;

import io.netty.handler.codec.DecoderException;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * {@code camafy:screen}: screens the server defines, sent to a client that draws them, and what the client reports
 * back. Optional on both sides ({@link CamafyChannel#createOptional}): a client without it is never sent a screen
 * (the host gets the chest menu, or nothing), a client with it on a server without it never sees one. Protocol 2
 * (0.1.95; 2 since 0.1.116: the merchant screen buttons).
 *
 * <p>To a client: {@link Open} (a session, its version, the definition as JSON), {@link Update} (changes to elements
 * of the open screen), {@link Close}. From a client: {@link Event} (a submit or a change: the session, the version
 * the client had, the screen on display, the element, the values), {@link Navigate} (the client went to a carried
 * screen), {@link Closed}. Everything from a client is checked by {@link ServerScreens} against the session the server
 * keeps before anyone hears of it.
 */
public final class ScreenNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("screen"), "2");
    /** The most values one event may carry, and the longest text the protocol reads (an input's own limit is lower). */
    public static final int MAX_VALUES = 128;
    public static final int MAX_TEXT = 8192;
    public static final int MAX_UPDATE_BYTES = 65_536;

    public static final int KIND_SUBMIT = 0, KIND_CHANGE = 1;
    public static final int FLAG_RIGHT = 1, FLAG_SHIFT = 2;

    private static boolean registered;

    private ScreenNet() {}

    /** Called once from Camafy's mod constructor, on either side. */
    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Open.class, Open::encode, Open::decode, Open::handle);
        NET.clientbound(Update.class, Update::encode, Update::decode, Update::handle);
        NET.clientbound(Close.class, Close::encode, Close::decode, Close::handle);
        NET.serverbound(Event.class, Event::encode, Event::decode, Event::handle);
        NET.serverbound(Navigate.class, Navigate::encode, Navigate::decode, Navigate::handle);
        NET.serverbound(Closed.class, Closed::encode, Closed::decode, Closed::handle);
        NET.clientbound(MerchantButtonList.class, MerchantButtonList::encode, MerchantButtonList::decode, MerchantButtonList::handle);
        NET.serverbound(MerchantClick.class, MerchantClick::encode, MerchantClick::decode, MerchantClick::handle);
        // 0.1.132, last so the earlier messages keep their numbers: a client sends it only to a server whose screens
        // say they answer it (ScreenDef.BACK_KEY), so a server before 0.1.132 never gets it and the protocol stays 2
        NET.serverbound(Back.class, Back::encode, Back::decode, Back::handle);
    }

    // ------------------------------------------------------------- to a client

    /** A screen to show: the session it belongs to, its version and the definition's JSON (UTF-8). */
    public record Open(int session, int version, byte[] json) {
        static void encode(Open m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
            buf.writeVarInt(m.version);
            buf.writeByteArray(m.json);
        }

        static Open decode(FriendlyByteBuf buf) {
            return new Open(buf.readVarInt(), buf.readVarInt(), buf.readByteArray(ScreenDef.MAX_BYTES));
        }

        static void handle(Open m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.screen.ServerScreenClient.onOpen(m.session, m.version, m.json));
        }
    }

    /** Changes to the open screen: a JSON list of {@code {"id": <element>, <field>: <value>, ...}}, and the new version. */
    public record Update(int session, int version, byte[] json) {
        static void encode(Update m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
            buf.writeVarInt(m.version);
            buf.writeByteArray(m.json);
        }

        static Update decode(FriendlyByteBuf buf) {
            return new Update(buf.readVarInt(), buf.readVarInt(), buf.readByteArray(MAX_UPDATE_BYTES));
        }

        static void handle(Update m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.screen.ServerScreenClient.onUpdate(m.session, m.version, m.json));
        }
    }

    public record Close(int session) {
        static void encode(Close m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
        }

        static Close decode(FriendlyByteBuf buf) {
            return new Close(buf.readVarInt());
        }

        static void handle(Close m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.screen.ServerScreenClient.onClose(m.session));
        }
    }

    // ----------------------------------------------------------- from a client

    /**
     * A submit or a change. {@code values}: an input's id to a {@code String}, a {@code Boolean} or a {@code Double}.
     * The decoder reads at most {@link #MAX_VALUES} values and texts of {@link #MAX_TEXT} characters; anything longer
     * ends the read (the game then drops the connection), anything within it is judged by {@link ServerScreens}.
     */
    public record Event(int session, int version, String screen, String element, int kind, int flags, Map<String, Object> values) {
        static void encode(Event m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
            buf.writeVarInt(m.version);
            buf.writeUtf(m.screen, ScreenDef.MAX_ID);
            buf.writeUtf(m.element, ScreenDef.MAX_ID);
            buf.writeByte(m.kind);
            buf.writeByte(m.flags);
            int n = Math.min(MAX_VALUES, m.values.size());
            buf.writeVarInt(n);
            int i = 0;
            for (Map.Entry<String, Object> e : m.values.entrySet()) {
                if (i++ >= n) break;
                buf.writeUtf(e.getKey(), ScreenDef.MAX_ID);
                Object v = e.getValue();
                if (v instanceof Boolean b) {
                    buf.writeByte(1);
                    buf.writeBoolean(b);
                } else if (v instanceof Number d) {
                    buf.writeByte(2);
                    buf.writeDouble(d.doubleValue());
                } else {
                    buf.writeByte(0);
                    buf.writeUtf(String.valueOf(v), MAX_TEXT);
                }
            }
        }

        static Event decode(FriendlyByteBuf buf) {
            int session = buf.readVarInt(), version = buf.readVarInt();
            String screen = buf.readUtf(ScreenDef.MAX_ID), element = buf.readUtf(ScreenDef.MAX_ID);
            int kind = buf.readUnsignedByte(), flags = buf.readUnsignedByte();
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_VALUES) throw new DecoderException("a screen event with " + n + " values");
            Map<String, Object> values = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                String id = buf.readUtf(ScreenDef.MAX_ID);
                int type = buf.readUnsignedByte();
                Object v = switch (type) {
                    case 1 -> buf.readBoolean();
                    case 2 -> buf.readDouble();
                    default -> buf.readUtf(MAX_TEXT);
                };
                values.put(id, v);
            }
            return new Event(session, version, screen, element, kind, flags, values);
        }

        static void handle(Event m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> ServerScreens.received(player, m));
        }
    }

    /** The client went to a carried screen. */
    public record Navigate(int session, int version, String screen) {
        static void encode(Navigate m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
            buf.writeVarInt(m.version);
            buf.writeUtf(m.screen, ScreenDef.MAX_ID);
        }

        static Navigate decode(FriendlyByteBuf buf) {
            return new Navigate(buf.readVarInt(), buf.readVarInt(), buf.readUtf(ScreenDef.MAX_ID));
        }

        static void handle(Navigate m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> ServerScreens.navigated(player, m));
        }
    }

    /**
     * The player pressed Back on {@code screen} (0.1.132): to the carried screen before it (the client shows it at
     * once), or, with none, to the screen this session was opened from (the server opens it again).
     */
    public record Back(int session, int version, String screen) {
        static void encode(Back m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
            buf.writeVarInt(m.version);
            buf.writeUtf(m.screen, ScreenDef.MAX_ID);
        }

        static Back decode(FriendlyByteBuf buf) {
            return new Back(buf.readVarInt(), buf.readVarInt(), buf.readUtf(ScreenDef.MAX_ID));
        }

        static void handle(Back m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> ServerScreens.back(player, m));
        }
    }

    /** The screen of this session is gone from the client. */
    public record Closed(int session) {
        static void encode(Closed m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.session);
        }

        static Closed decode(FriendlyByteBuf buf) {
            return new Closed(buf.readVarInt());
        }

        static void handle(Closed m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> ServerScreens.closedByClient(player, m.session));
        }
    }

    // ------------------------------------------------- merchant screen buttons (0.1.116)

    /** One button the server adds to a trade menu's screen: its id, label and tooltip. */
    public record MerchantButton(String id, Component label, @Nullable Component tooltip) {}

    /** The buttons for the trade menu {@code containerId} the client just opened (at most {@link net.camacraft.camafy.screen.MerchantButtons#MAX_BUTTONS}). */
    public record MerchantButtonList(int containerId, List<MerchantButton> buttons) {
        static void encode(MerchantButtonList m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.containerId);
            int n = Math.min(net.camacraft.camafy.screen.MerchantButtons.MAX_BUTTONS, m.buttons.size());
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                MerchantButton b = m.buttons.get(i);
                buf.writeUtf(b.id, net.camacraft.camafy.screen.MerchantButtons.MAX_ID);
                buf.writeComponent(b.label);
                buf.writeBoolean(b.tooltip != null);
                if (b.tooltip != null) buf.writeComponent(b.tooltip);
            }
        }

        static MerchantButtonList decode(FriendlyByteBuf buf) {
            int containerId = buf.readVarInt();
            int n = buf.readVarInt();
            if (n < 0 || n > net.camacraft.camafy.screen.MerchantButtons.MAX_BUTTONS) throw new DecoderException("a merchant button list of " + n);
            List<MerchantButton> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String id = buf.readUtf(net.camacraft.camafy.screen.MerchantButtons.MAX_ID);
                Component label = buf.readComponent();
                Component tooltip = buf.readBoolean() ? buf.readComponent() : null;
                list.add(new MerchantButton(id, label, tooltip));
            }
            return new MerchantButtonList(containerId, list);
        }

        static void handle(MerchantButtonList m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.screen.MerchantButtonsClient.onButtons(m.containerId, m.buttons));
        }
    }

    /** The client clicked a merchant screen button: the trade menu it was on and the button's id, nothing else. */
    public record MerchantClick(int containerId, String id) {
        static void encode(MerchantClick m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.containerId);
            buf.writeUtf(m.id, net.camacraft.camafy.screen.MerchantButtons.MAX_ID);
        }

        static MerchantClick decode(FriendlyByteBuf buf) {
            return new MerchantClick(buf.readVarInt(), buf.readUtf(net.camacraft.camafy.screen.MerchantButtons.MAX_ID));
        }

        static void handle(MerchantClick m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> net.camacraft.camafy.screen.MerchantButtons.clicked(player, m.containerId, m.id));
        }
    }
}
