package net.camacraft.camafy.chat;

import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.chat.filter.TextFilterMode;
import net.camacraft.camafy.chat.filter.WordFilter;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * The text filter each client runs for its own player (0.1.143; library code, inert until a mod registers a
 * {@link Provider}): the server's word lists ({@link WordFilter}, CamaCraft Social's chat filter file) go to every
 * client with Camafy at login and whenever they change ({@link #rulesChanged}), with the mode the player chose
 * ({@link TextFilterMode}: censor, swap, show; {@link #modeChanged} when they pick another). The client then rewrites
 * listed words where text is drawn: chat lines, sign text, name tags, tooltips, the tab list, books, server screens and
 * every other menu ({@code client.textfilter.ClientTextFilter}). The server keeps sending the plain text; whether it
 * also masks it before sending is the filter mod's own setting. Channel {@code camafy:textfilter}, clientbound,
 * optional on both sides. Server thread.
 */
public final class ClientTextFilters {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("textfilter"), "1");
    /** The most a filter file may take on the wire (a custom payload holds a mebibyte). */
    private static final int MAX_JSON = 900_000;

    /** The mod that keeps the lists and each player's choice (CamaCraft Social). */
    public interface Provider {
        /** The lists as a filter file ({@link WordFilter#toJson}), or null when clients are to filter nothing. */
        @Nullable
        JsonObject rules();

        /** The mode {@code player} chose, or the server's default for one who hasn't. */
        TextFilterMode modeOf(ServerPlayer player);
    }

    private record Entry(ResourceLocation id, Provider provider) {}

    private static volatile Entry provider;
    private static boolean registered;

    private ClientTextFilters() {}

    /** Called once from Camafy's constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(Rules.class, Rules::encode, Rules::decode, Rules::handle);
        NET.clientbound(Mode.class, Mode::encode, Mode::decode, Mode::handle);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) send(p, true, true);
        });
    }

    /** Registers the keeper of the lists (one per server: a later registration replaces an earlier one). At mod construction. */
    public static void register(ResourceLocation id, Provider p) {
        if (id == null || p == null) return;
        provider = new Entry(id, p);
    }

    /** Whether a mod keeps lists for clients. */
    public static boolean available() {
        return provider != null;
    }

    /** The lists changed (the file was read again, the filter switched on or off): every client with Camafy gets them. */
    public static void rulesChanged(@Nullable MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) send(p, true, false);
    }

    /** {@code player} chose another mode (or their choice was read): their client is told. */
    public static void modeChanged(ServerPlayer player) {
        if (player != null) send(player, false, true);
    }

    private static void send(ServerPlayer p, boolean rules, boolean mode) {
        Entry e = provider;
        if (e == null || !NET.hasChannel(p)) return;
        try {
            if (rules) {
                JsonObject o = e.provider.rules();
                String json = o == null ? "" : o.toString();
                if (json.length() > MAX_JSON) {
                    LogOnce.warn(Camafy.LOGGER, "camafy-textfilter-size", "[Camafy] the text filter's lists are too large to send to clients ({} chars): clients filter nothing", json.length());
                    json = "";
                }
                NET.toPlayer(p, new Rules(json));
            }
            if (mode) {
                TextFilterMode m = e.provider.modeOf(p);
                NET.toPlayer(p, new Mode(m == null ? TextFilterMode.CENSOR : m));
            }
        } catch (RuntimeException ex) {
            LogOnce.warn(Camafy.LOGGER, "camafy-textfilter-provider", "[Camafy] the text filter's keeper {} failed; clients get nothing (logged once): {}", e.id, ex.toString());
        }
    }

    /** The lists as a filter file's JSON ("" for none). */
    public record Rules(String json) {
        static void encode(Rules m, FriendlyByteBuf buf) {
            buf.writeUtf(m.json, MAX_JSON + 1);
        }

        static Rules decode(FriendlyByteBuf buf) {
            return new Rules(buf.readUtf(MAX_JSON + 1));
        }

        static void handle(Rules m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.textfilter.ClientTextFilter.acceptRules(m.json));
        }
    }

    /** The player's mode. */
    public record Mode(TextFilterMode mode) {
        static void encode(Mode m, FriendlyByteBuf buf) {
            buf.writeUtf(m.mode.id(), 16);
        }

        static Mode decode(FriendlyByteBuf buf) {
            TextFilterMode m = TextFilterMode.byId(buf.readUtf(16));
            return new Mode(m == null ? TextFilterMode.CENSOR : m);
        }

        static void handle(Mode m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.textfilter.ClientTextFilter.setMode(m.mode));
        }
    }
}
