package net.camacraft.camafy.portal;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:portals}: the colours of dyed nether portals, from the server to the clients. Clientbound only and
 * optional on both sides (a client without it is sent nothing and draws every portal purple; the dye itself is a block
 * use the server sees for itself, so nothing goes the other way). Two messages: {@link Replace} (every dyed portal
 * block of the player's dimension, at log-in, on a change of dimension and after a respawn) and {@link Change} (blocks
 * dyed one colour, or cleared, as it happens). Both name their dimension, so a message that arrives after the player
 * left it is dropped.
 *
 * @since 0.1.128
 */
public final class PortalNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("portals"), "1");
    /** At most this many dyed blocks per dimension, and so in one message. */
    public static final int MAX_BLOCKS = 16384;
    private static final int MAX_DIMENSION = 256;

    private static boolean registered;

    private PortalNet() {}

    static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Replace.class, Replace::encode, Replace::decode, Replace::handle);
        NET.clientbound(Change.class, Change::encode, Change::decode, Change::handle);
    }

    private static String cut(String text) {
        return text.length() <= MAX_DIMENSION ? text : text.substring(0, MAX_DIMENSION);
    }

    private static int count(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_BLOCKS) throw new IllegalArgumentException("camafy:portals: " + n + " blocks in one message");
        return n;
    }

    /** Every dyed portal block of a dimension; what the client held before goes. */
    public record Replace(String dimension, long[] positions, byte[] dyes) {
        static void encode(Replace m, FriendlyByteBuf buf) {
            buf.writeUtf(cut(m.dimension), MAX_DIMENSION);
            int n = Math.min(MAX_BLOCKS, Math.min(m.positions.length, m.dyes.length));
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                buf.writeLong(m.positions[i]);
                buf.writeByte(m.dyes[i]);
            }
        }

        static Replace decode(FriendlyByteBuf buf) {
            String dimension = buf.readUtf(MAX_DIMENSION);
            int n = count(buf);
            long[] positions = new long[n];
            byte[] dyes = new byte[n];
            for (int i = 0; i < n; i++) {
                positions[i] = buf.readLong();
                dyes[i] = buf.readByte();
            }
            return new Replace(dimension, positions, dyes);
        }

        static void handle(Replace m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.portal.DyedPortalsClient.onReplace(m.dimension, m.positions, m.dyes));
        }
    }

    /** These blocks of a dimension take a dye ({@code dye} 0 to 15), or lose theirs ({@code dye} -1). */
    public record Change(String dimension, byte dye, long[] positions) {
        static void encode(Change m, FriendlyByteBuf buf) {
            buf.writeUtf(cut(m.dimension), MAX_DIMENSION);
            buf.writeByte(m.dye);
            int n = Math.min(MAX_BLOCKS, m.positions.length);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) buf.writeLong(m.positions[i]);
        }

        static Change decode(FriendlyByteBuf buf) {
            String dimension = buf.readUtf(MAX_DIMENSION);
            byte dye = buf.readByte();
            int n = count(buf);
            long[] positions = new long[n];
            for (int i = 0; i < n; i++) positions[i] = buf.readLong();
            return new Change(dimension, dye, positions);
        }

        static void handle(Change m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.portal.DyedPortalsClient.onChange(m.dimension, m.dye, m.positions));
        }
    }
}
