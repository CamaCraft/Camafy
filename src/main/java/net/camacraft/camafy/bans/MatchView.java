package net.camacraft.camafy.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * {@code camafy:matchview}: a per-player view of the item world for JEI. While a view is set, the player's JEI shows
 * only the items in it (a minigame's kits, shop, loot and crafts), on top of the item bans; {@link #clear} gives the
 * whole list back. Optional on both sides: a client without the channel sees everything, a server without it never
 * sends. One list per message, replacing the last; protocol 1. Since 0.1.82.
 */
public final class MatchView {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("matchview"), "1");
    private static final int MAX_ITEMS = 16384;
    private static boolean registered;

    private MatchView() {
    }

    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(ViewMessage.class, ViewMessage::encode, ViewMessage::decode, ViewMessage::handle);
    }

    /** The items this player's JEI should show, and nothing else, until cleared. An empty collection clears. */
    public static void send(ServerPlayer player, Collection<ResourceLocation> items) {
        if (!NET.hasChannel(player)) return;
        List<String> ids = new ArrayList<>(Math.min(items.size(), MAX_ITEMS));
        for (ResourceLocation id : items) {
            if (ids.size() >= MAX_ITEMS) break;
            ids.add(id.toString());
        }
        NET.toPlayer(player, new ViewMessage(!ids.isEmpty(), ids));
    }

    /** The whole item list back. */
    public static void clear(ServerPlayer player) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, new ViewMessage(false, List.of()));
    }

    public record ViewMessage(boolean active, List<String> items) {
        static void encode(ViewMessage m, FriendlyByteBuf buf) {
            buf.writeBoolean(m.active);
            buf.writeVarInt(m.items.size());
            for (String id : m.items) buf.writeUtf(id, 256);
        }

        static ViewMessage decode(FriendlyByteBuf buf) {
            boolean active = buf.readBoolean();
            int n = Math.min(buf.readVarInt(), MAX_ITEMS);
            List<String> items = new ArrayList<>(n);
            for (int i = 0; i < n; i++) items.add(buf.readUtf(256));
            return new ViewMessage(active, items);
        }

        static void handle(ViewMessage m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.bans.MatchViewClient.onView(m.active, m.items));
        }
    }
}
