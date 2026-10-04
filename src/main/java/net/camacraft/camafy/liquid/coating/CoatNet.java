package net.camacraft.camafy.liquid.coating;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * {@link Coatings}' channel, {@code camafy:coat} (optional on both sides, clientbound only): an entity's coat when
 * it gets one, changes liquid or loses it, when a player starts watching the entity, and every few seconds while
 * it lasts; and (protocol 2, since 0.1.35) a level's coated ships, all of them in one message, when one gets, loses
 * or changes its coat and every five seconds while any is coated. Clients only draw with it (the drips); what a
 * coat does is the server's.
 *
 * @since 0.1.33
 */
public final class CoatNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("coat"), "2");

    /** What a client does with a coat it is sent; set by Camafy's client half (client.liquid.CoatDrips). */
    public interface ClientSink {
        /** {@code liquid} is the liquid's id, "" for no coat any more. */
        void coat(int entityId, String liquid, int ticks, int maxTicks);
    }

    /**
     * What a client does with its level's ship coats (every coated ship; any ship not in them has none).
     *
     * @since 0.1.35
     */
    public interface ShipSink {
        void ships(long[] shipIds, String[] liquids, int[] ticks, int[] maxTicks);
    }

    @Nullable
    private static volatile ClientSink clientSink;
    @Nullable
    private static volatile ShipSink shipSink;

    private CoatNet() {}

    /** Called once by the client half. */
    public static void setClientSink(ClientSink sink) {
        clientSink = sink;
    }

    /**
     * Called once by the client half.
     *
     * @since 0.1.35
     */
    public static void setShipSink(ShipSink sink) {
        shipSink = sink;
    }

    static void register() {
        NET.clientbound(Coat.class, Coat::encode, Coat::decode, Coat::handle);
        NET.clientbound(ShipCoats.class, ShipCoats::encode, ShipCoats::decode, ShipCoats::handle);
    }

    static void sendShipsTo(ServerPlayer player, ShipCoats message) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, message);
    }

    /** A level's coated ships, each with its coat's liquid id, ticks left and full ticks. */
    public record ShipCoats(long[] shipIds, String[] liquids, int[] ticks, int[] maxTicks) {
        /** Ships sent at most in one message. */
        static final int MAX = 1024;

        static void encode(ShipCoats msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.shipIds.length);
            for (int i = 0; i < msg.shipIds.length; i++) {
                buf.writeLong(msg.shipIds[i]);
                buf.writeUtf(msg.liquids[i], 256);
                buf.writeVarInt(Math.max(0, msg.ticks[i]));
                buf.writeVarInt(Math.max(0, msg.maxTicks[i]));
            }
        }

        static ShipCoats decode(FriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), MAX);
            long[] ids = new long[n];
            String[] liquids = new String[n];
            int[] ticks = new int[n], max = new int[n];
            for (int i = 0; i < n; i++) {
                ids[i] = buf.readLong();
                liquids[i] = buf.readUtf(256);
                ticks[i] = buf.readVarInt();
                max[i] = buf.readVarInt();
            }
            return new ShipCoats(ids, liquids, ticks, max);
        }

        static void handle(ShipCoats msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ShipSink sink = shipSink;
                if (sink != null) sink.ships(msg.shipIds, msg.liquids, msg.ticks, msg.maxTicks);
            });
        }
    }

    static void send(Entity entity, String liquid, int ticks, int maxTicks) {
        NET.toTrackingAndSelf(entity, new Coat(entity.getId(), liquid, ticks, maxTicks));
    }

    static void sendTo(ServerPlayer player, Entity entity, String liquid, int ticks, int maxTicks) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, new Coat(entity.getId(), liquid, ticks, maxTicks));
    }

    /** One entity's coat (replacing whatever the client had for it). */
    public record Coat(int entityId, String liquid, int ticks, int maxTicks) {
        static void encode(Coat msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.entityId);
            buf.writeUtf(msg.liquid, 256);
            buf.writeVarInt(Math.max(0, msg.ticks));
            buf.writeVarInt(Math.max(0, msg.maxTicks));
        }

        static Coat decode(FriendlyByteBuf buf) {
            return new Coat(buf.readVarInt(), buf.readUtf(256), buf.readVarInt(), buf.readVarInt());
        }

        static void handle(Coat msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSink sink = clientSink;
                if (sink != null) sink.coat(msg.entityId, msg.liquid, msg.ticks, msg.maxTicks);
            });
        }
    }
}
