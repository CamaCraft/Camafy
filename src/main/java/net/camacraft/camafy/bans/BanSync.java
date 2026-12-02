package net.camacraft.camafy.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * {@code camafy:bans}: the whole ban list to a client, on login and after every change (it is small), with whether
 * the bans are bypassed for that player ({@link BanBypass}, 0.1.114) and the groups a permission lets them past
 * ({@link BanGroupBypass}, 0.1.141: after the flag; a client before it reads the flag and stops). Optional on
 * both sides: a client without Camafy gets nothing and the server's rules still hold for it; a client with Camafy on a
 * server without it has no bans. Protocol 1 (0.1.70).
 */
public final class BanSync {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("bans"), "1");
    /** The list as JSON, at most this many characters on the wire (a megabyte: thousands of entries). */
    private static final int MAX_CHARS = 1 << 20;
    private static boolean registered;

    private BanSync() {
    }

    static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(ListMessage.class, ListMessage::encode, ListMessage::decode, ListMessage::handle);
    }

    /** The list to one player, if their client has the channel. */
    public static void send(ServerPlayer player) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, new ListMessage(ItemBans.current().toJsonText(), BanBypass.has(player.getUUID()),
                List.copyOf(BanGroupBypass.groupsOf(player.getUUID()))));
    }

    public static void sendAll(MinecraftServer server) {
        if (server.getPlayerList() == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) send(player);
    }

    /** The list as JSON text, whether the bans are bypassed for the player it goes to, and the groups they bypass. */
    public record ListMessage(String json, boolean bypass, List<String> groups) {
        /** Groups a message carries at most. */
        static final int MAX_GROUPS = 256;

        static void encode(ListMessage message, FriendlyByteBuf buf) {
            buf.writeUtf(message.json, MAX_CHARS);
            buf.writeBoolean(message.bypass);
            int n = Math.min(MAX_GROUPS, message.groups.size());
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) buf.writeUtf(message.groups.get(i), 64);
        }

        static ListMessage decode(FriendlyByteBuf buf) {
            String json = buf.readUtf(MAX_CHARS);
            boolean bypass = buf.isReadable() && buf.readBoolean(); // a 0.1.113 server sends no flag
            List<String> groups = new ArrayList<>();
            if (buf.isReadable()) { // a server before 0.1.141 sends no groups
                int n = Math.min(MAX_GROUPS, buf.readVarInt());
                for (int i = 0; i < n; i++) groups.add(buf.readUtf(64));
            }
            return new ListMessage(json, bypass, groups);
        }

        static void handle(ListMessage message, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.bans.BansClient.onList(message.json, message.bypass, message.groups));
        }
    }
}
