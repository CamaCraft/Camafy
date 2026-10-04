package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@link ShipFire}'s channel, {@code camafy:shipfire} (optional on both sides, clientbound only): the ships of a
 * player's level that are on fire, sent when that set changes and every two seconds while it isn't empty.
 *
 * @since 0.1.28
 */
public final class ShipFireNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("shipfire"), "1");
    /** Ids sent in one message at most. */
    private static final int MAX_IDS = 4096;

    @Nullable
    private static volatile Consumer<long[]> clientSink;

    private ShipFireNet() {}

    /** Called once by Camafy's client half: what a client does with the burning ships it is sent. */
    public static void setClientSink(Consumer<long[]> sink) {
        clientSink = sink;
    }

    static void register() {
        NET.clientbound(Burning.class, Burning::encode, Burning::decode, Burning::handle);
    }

    static void sendBurning(ServerPlayer player, long[] ids) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, new Burning(ids));
    }

    /** All of the level's burning ships (replacing whatever the client had). */
    public record Burning(long[] ids) {
        static void encode(Burning msg, FriendlyByteBuf buf) {
            int n = Math.min(msg.ids.length, MAX_IDS);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) buf.writeLong(msg.ids[i]);
        }

        static Burning decode(FriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), MAX_IDS);
            long[] ids = new long[n];
            for (int i = 0; i < n; i++) ids[i] = buf.readLong();
            return new Burning(ids);
        }

        static void handle(Burning msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                Consumer<long[]> sink = clientSink;
                if (sink != null) sink.accept(msg.ids);
            });
        }
    }
}
