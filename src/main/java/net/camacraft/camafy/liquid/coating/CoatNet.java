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
 * it lasts. Clients only draw with it (the drips); what a coat does is the server's.
 *
 * @since 0.1.33
 */
public final class CoatNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("coat"), "1");

    /** What a client does with a coat it is sent; set by Camafy's client half (client.liquid.CoatDrips). */
    public interface ClientSink {
        /** {@code liquid} is the liquid's id, "" for no coat any more. */
        void coat(int entityId, String liquid, int ticks, int maxTicks);
    }

    @Nullable
    private static volatile ClientSink clientSink;

    private CoatNet() {}

    /** Called once by the client half. */
    public static void setClientSink(ClientSink sink) {
        clientSink = sink;
    }

    static void register() {
        NET.clientbound(Coat.class, Coat::encode, Coat::decode, Coat::handle);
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
