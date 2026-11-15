package net.camacraft.camafy.economy.travel;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@code camafy:travel} (0.1.107): what each trip of a travel menu that is open costs, from the server to the client
 * that opened it, so the menu can show the price beside each destination and grey out the ones the player can't pay
 * for. The server decides every price (an economy mod such as CamaCraft Economy, which knows its own rates) and sends
 * them once as the menu opens; the client only draws them. Today the one menu is Waystones' list
 * ({@code mixin.client.waystones.WaystoneButtonPriceMixin}), keyed by the waystone's id.
 *
 * <p>Optional on both sides (protocol 1): a client without Camafy gets nothing, and a client on a server whose economy
 * sends nothing draws the menu as its mod does. Switch for the drawing: {@code -Dcamafy.waystonesPrices=false}.
 */
public final class TravelQuotes {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("travel"), "1");
    /** The most destinations one message carries (a server lists far fewer). */
    public static final int MAX_ENTRIES = 1024;
    private static boolean registered;

    private TravelQuotes() {}

    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Quotes.class, Quotes::encode, Quotes::decode, Quotes::handle);
    }

    /**
     * Tells a player what each destination of the menu {@code containerId} costs, and their balance. A destination
     * that is not in {@code prices} is drawn without a price. Server thread; nothing is sent to a client without the
     * channel.
     */
    public static void send(ServerPlayer player, int containerId, Map<UUID, Long> prices, long balance, String currencyPlural) {
        if (player == null || !NET.hasChannel(player)) return;
        Map<UUID, Long> kept = new LinkedHashMap<>();
        for (Map.Entry<UUID, Long> e : prices.entrySet()) {
            if (kept.size() >= MAX_ENTRIES) break;
            if (e.getKey() != null && e.getValue() != null && e.getValue() >= 0) kept.put(e.getKey(), e.getValue());
        }
        NET.toPlayer(player, new Quotes(containerId, kept, Math.max(0, balance), currencyPlural == null ? "" : currencyPlural));
    }

    /** The prices of one open menu: its container id, a price per destination, the player's balance and the currency's name. */
    public record Quotes(int containerId, Map<UUID, Long> prices, long balance, String currencyPlural) {
        static void encode(Quotes q, FriendlyByteBuf buf) {
            buf.writeVarInt(q.containerId);
            buf.writeVarLong(Math.max(0, q.balance));
            buf.writeUtf(q.currencyPlural, 64);
            buf.writeVarInt(q.prices.size());
            for (Map.Entry<UUID, Long> e : q.prices.entrySet()) {
                buf.writeUUID(e.getKey());
                buf.writeVarLong(Math.max(0, e.getValue()));
            }
        }

        static Quotes decode(FriendlyByteBuf buf) {
            int container = buf.readVarInt();
            long balance = buf.readVarLong();
            String currency = buf.readUtf(64);
            int n = Math.min(buf.readVarInt(), MAX_ENTRIES);
            Map<UUID, Long> prices = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) prices.put(buf.readUUID(), Math.max(0, buf.readVarLong()));
            return new Quotes(container, prices, Math.max(0, balance), currency);
        }

        static void handle(Quotes q, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.economy.TravelQuotesClient.accept(q));
        }
    }
}
