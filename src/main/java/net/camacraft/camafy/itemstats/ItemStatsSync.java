package net.camacraft.camafy.itemstats;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:itemstats} (0.1.134, patch {@code item_stats}): the server's item stat rules to a client, at login and
 * after every change (the whole list as JSON: it is small), so the client's tooltips, its mining speed and its "right
 * tool" agree with the server. Clientbound only; optional on both sides: a client without the channel sees the items'
 * own numbers in its tooltips while the server's rules still decide what happens. Protocol 1.
 */
public final class ItemStatsSync {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("itemstats"), "1");
    /** The rules as JSON, at most this many characters on the wire. */
    private static final int MAX_CHARS = 1 << 20;
    private static boolean registered;

    private ItemStatsSync() {}

    static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(RulesMessage.class, RulesMessage::encode, RulesMessage::decode, RulesMessage::handle);
    }

    /** The rules to one player, if their client has the channel. */
    public static void send(ServerPlayer player) {
        if (!registered || !NET.hasChannel(player)) return;
        NET.toPlayer(player, new RulesMessage(ItemStats.rules().toJsonText()));
    }

    public static void sendAll(MinecraftServer server) {
        if (server.getPlayerList() == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) send(player);
    }

    /** The rules as JSON text. */
    public record RulesMessage(String json) {
        static void encode(RulesMessage message, FriendlyByteBuf buf) {
            buf.writeUtf(message.json, MAX_CHARS);
        }

        static RulesMessage decode(FriendlyByteBuf buf) {
            return new RulesMessage(buf.readUtf(MAX_CHARS));
        }

        static void handle(RulesMessage message, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.itemstats.ItemStatsClient.onRules(message.json));
        }
    }
}
