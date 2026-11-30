package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@link ShipPaths}' channel, {@code camafy:shippath} (optional on both sides): the jump of a {@code restart} path told to
 * the players on and around its ship before it happens, so their clients let go of the ship first ({@link Release},
 * clientbound), and each client's word that it has ({@link Released}, serverbound: a ship id the server holds against
 * the jump it is waiting for, nothing else taken from it).
 *
 * @since 0.1.138
 */
public final class ShipPathNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("shippath"), "1");

    @Nullable
    private static volatile Consumer<Release> clientSink;

    private ShipPathNet() {}

    /** Called once by Camafy's client half: what a client does when a ship it may stand on is about to jump. */
    public static void setClientSink(Consumer<Release> sink) {
        clientSink = sink;
    }

    static void register() {
        NET.clientbound(Release.class, Release::encode, Release::decode, Release::handle);
        NET.serverbound(Released.class, Released::encode, Released::decode, Released::handle);
    }

    /** Whether this player's client hears the channel (a fake player or a client without it is never waited for). */
    static boolean canTell(ServerPlayer player) {
        return NET.hasChannel(player);
    }

    static void tell(ServerPlayer player, Release message) {
        NET.toPlayer(player, message);
    }

    /** Client: the answer to a {@link Release}. */
    public static void answer(long shipId) {
        NET.toServer(new Released(shipId));
    }

    /**
     * A ship is about to jump from {@code from} to {@code to} (world positions of its centre): every body this client
     * moves lets go of it until the client has seen the jump, and the client answers {@link Released}. {@code radius}
     * is how far from {@code from} the ship's blocks reach, for the bodies drawn standing on it.
     */
    public record Release(long shipId, Vec3 from, Vec3 to, float radius) {
        static void encode(Release msg, FriendlyByteBuf buf) {
            buf.writeLong(msg.shipId);
            buf.writeDouble(msg.from.x);
            buf.writeDouble(msg.from.y);
            buf.writeDouble(msg.from.z);
            buf.writeDouble(msg.to.x);
            buf.writeDouble(msg.to.y);
            buf.writeDouble(msg.to.z);
            buf.writeFloat(msg.radius);
        }

        static Release decode(FriendlyByteBuf buf) {
            long id = buf.readLong();
            Vec3 from = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3 to = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            float radius = buf.readFloat();
            return new Release(id, from, to, Float.isFinite(radius) ? Math.max(0.0F, Math.min(radius, 512.0F)) : 16.0F);
        }

        static void handle(Release msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                if (!finite(msg.from) || !finite(msg.to)) return;
                Consumer<Release> sink = clientSink;
                if (sink != null) sink.accept(msg);
            });
        }
    }

    /** A client has let go of the ship named. */
    public record Released(long shipId) {
        static void encode(Released msg, FriendlyByteBuf buf) {
            buf.writeLong(msg.shipId);
        }

        static Released decode(FriendlyByteBuf buf) {
            return new Released(buf.readLong());
        }

        static void handle(Released msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> ShipPathJump.answered(player, msg.shipId));
        }
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
