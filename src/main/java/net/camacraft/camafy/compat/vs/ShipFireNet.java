package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@link ShipFire}'s channel, {@code camafy:shipfire} (optional on both sides, clientbound only): the ships of a
 * player's level that are on fire, each with its burning parts (the block a part started at, its radius now and
 * how fast it grows, so a client can let it grow between two messages), sent when that set changes and every second
 * while it isn't empty.
 *
 * @since 0.1.28 (protocol 2 since 0.1.33: burning parts)
 */
public final class ShipFireNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("shipfire"), "2");
    /** Ships sent in one message at most, and burning parts per ship. */
    private static final int MAX_SHIPS = 4096, MAX_PARTS = 16;

    /**
     * One burning ship: {@code whole}, all of it burns; {@code coat}, its fuel coat burns (on every solid block, not
     * only its flammable ones); else its burning parts, each a block (shipyard), a radius in blocks and a growth in
     * blocks a tick.
     */
    public record Ship(long id, boolean whole, boolean coat, long[] blocks, float[] radii, float[] rates) {}

    @Nullable
    private static volatile Consumer<List<Ship>> clientSink;

    private ShipFireNet() {}

    /** Called once by Camafy's client half: what a client does with the burning ships it is sent. */
    public static void setClientSink(Consumer<List<Ship>> sink) {
        clientSink = sink;
    }

    static void register() {
        NET.clientbound(Burning.class, Burning::encode, Burning::decode, Burning::handle);
    }

    static void send(ServerPlayer player, Burning message) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, message);
    }

    /** All of the level's burning ships (replacing whatever the client had). */
    public record Burning(List<Ship> ships) {
        static void encode(Burning msg, FriendlyByteBuf buf) {
            int n = Math.min(msg.ships.size(), MAX_SHIPS);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                Ship ship = msg.ships.get(i);
                buf.writeLong(ship.id);
                buf.writeByte((ship.whole ? 1 : 0) | (ship.coat ? 2 : 0));
                int parts = Math.min(ship.blocks.length, MAX_PARTS);
                buf.writeVarInt(parts);
                for (int k = 0; k < parts; k++) {
                    buf.writeLong(ship.blocks[k]);
                    buf.writeFloat(ship.radii[k]);
                    buf.writeFloat(ship.rates[k]);
                }
            }
        }

        static Burning decode(FriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), MAX_SHIPS);
            List<Ship> ships = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                long id = buf.readLong();
                int flags = buf.readByte();
                int parts = Math.min(buf.readVarInt(), MAX_PARTS);
                long[] blocks = new long[parts];
                float[] radii = new float[parts], rates = new float[parts];
                for (int k = 0; k < parts; k++) {
                    blocks[k] = buf.readLong();
                    radii[k] = buf.readFloat();
                    rates[k] = buf.readFloat();
                }
                ships.add(new Ship(id, (flags & 1) != 0, (flags & 2) != 0, blocks, radii, rates));
            }
            return new Burning(ships);
        }

        static void handle(Burning msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                Consumer<List<Ship>> sink = clientSink;
                if (sink != null) sink.accept(msg.ships);
            });
        }
    }
}
