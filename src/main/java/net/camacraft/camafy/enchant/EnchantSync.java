package net.camacraft.camafy.enchant;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:enchantments}: the enchantment rules to a client, at login and after a reload, so its anvil preview,
 * JEI and creative tabs agree with the server. Optional on both sides (a client without Camafy gets nothing and the
 * server's rules still hold for it). Protocol 1 (0.1.109).
 */
public final class EnchantSync {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("enchantments"), "1");
    private static final int MAX_CHARS = 1 << 18;
    private static boolean registered;

    private EnchantSync() {
    }

    static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(RulesMessage.class, RulesMessage::encode, RulesMessage::decode, RulesMessage::handle);
    }

    public static void send(ServerPlayer player) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, new RulesMessage(EnchantControl.enabled() ? EnchantControl.rules().toJsonText() : EnchantRules.EMPTY.toJsonText()));
    }

    public static void sendAll(MinecraftServer server) {
        if (server.getPlayerList() == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) send(player);
    }

    public record RulesMessage(String json) {
        static void encode(RulesMessage message, FriendlyByteBuf buf) {
            buf.writeUtf(message.json, MAX_CHARS);
        }

        static RulesMessage decode(FriendlyByteBuf buf) {
            return new RulesMessage(buf.readUtf(MAX_CHARS));
        }

        static void handle(RulesMessage message, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.enchant.EnchantClient.onRules(message.json));
        }
    }
}
