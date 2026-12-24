package net.camacraft.camafy.compat.pingwheel;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.NetValidate;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * A ping on a Valkyrien Skies ship moves with the ship (0.1.167, patch {@code ping_wheel_ships}). Ping Wheel sends the
 * place a ping was put in the world, so a ping on a ship stayed in the air behind it.
 *
 * <p>The ping belongs to the point of the ship that was looked at, not to the ship: it is kept in the ship's own space
 * (the shipyard) and taken through the ship's transform on every frame, so on a big ship it stays on the very block it
 * was put on, on the side it was put on, while the ship moves and turns. A ping in the air beside a ship hits no block of
 * it and stays in the world.
 *
 * <p>Ping Wheel's own packets are left as they are. The pinging client tells the server, on a channel of Camafy's that
 * neither side has to have ({@code camafy:pings}), which point of a ship its ping hit ({@link OnShip}); the server
 * passes that on with the ping, to those players the ping itself goes to who have the ship loaded ({@link ShownOnShip}).
 * Whoever doesn't (too far off, or a client or server without this) has the ping where it was put in the world, as before.
 * Who gets a ping stays Ping Wheel's and {@link Pings}' decision: this hooks the one method both send through
 * ({@code mixin.pingships.PlatformNetworkShipPingMixin}).
 *
 * <p>The client's half is {@code client.compat.pingwheel.ShipPingsClient}. {@code -Dcamafy.pingsOnShips=false} leaves it out.
 */
public final class ShipPings {
    public static final String PATCH = "ping_wheel_ships";
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("pings"), "1");
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.pingsOnShips"));
    /** A point on a ship is taken for a ping only this near to it (the ship goes on moving while the packets travel). */
    private static final double NEAR = 128.0;
    private static final long KEPT_MS = 5_000L;
    private static final String TO_CLIENT = "nx.pingwheel.common.network.PingLocationS2CPacket";

    /** What the client does with a point on a ship (set by its half). */
    public interface ClientSink {
        void shown(ShownOnShip message);
    }

    /** A player's last ping on a ship. */
    private record Last(int sequence, Vec3 world, Vec3 onShip, ServerLevel level, long at) {
    }

    private static final Map<UUID, Last> LAST = new HashMap<>();
    @Nullable
    private static volatile ClientSink sink;
    @Nullable
    private static Method pos, sequence, dimension, author;
    private static boolean broken;
    private static int passedOn;

    private ShipPings() {
    }

    public static boolean on() {
        return !FORCED_OFF && !broken && Patches.isOn(PATCH) && ModPresence.isLoaded("pingwheel") && Ships.available();
    }

    public static void init() {
        NET.serverbound(OnShip.class, OnShip::encode, OnShip::decode, OnShip::handle);
        NET.clientbound(ShownOnShip.class, ShownOnShip::encode, ShownOnShip::decode, ShownOnShip::handle);
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> LAST.remove(e.getEntity().getUUID()));
    }

    public static void setClientSink(ClientSink clientSink) {
        sink = clientSink;
    }

    /** Points on ships passed on with a ping so far (for the harness). */
    public static int passedOn() {
        return passedOn;
    }

    // ---- server ----------------------------------------------------------------------------------------------------

    /** A client says which point of a ship its next ping hit: held against the ship as the server has it. */
    private static void received(ServerPlayer player, OnShip msg) {
        LAST.remove(player.getUUID());
        if (!on() || !NetValidate.isFinite(msg.world) || !NetValidate.isFinite(msg.onShip)) return;
        ServerLevel level = player.serverLevel();
        if (!Ships.inShipyard(level, msg.onShip.x, msg.onShip.y, msg.onShip.z)) return;
        ShipRef ship = Ships.managing(level, msg.onShip.x, msg.onShip.y, msg.onShip.z);
        Vec3 now = ship == null ? null : ship.toWorld(msg.onShip);
        if (now == null || now.distanceToSqr(msg.world) > NEAR * NEAR) return;
        LAST.put(player.getUUID(), new Last(msg.sequence, msg.world, msg.onShip, level, System.currentTimeMillis()));
    }

    /** Ping Wheel is about to send {@code packet} to {@code to}: the point on the ship goes ahead of a ping that has one. */
    public static void sending(Object packet, ServerPlayer to) {
        if (LAST.isEmpty() || broken || packet == null || !TO_CLIENT.equals(packet.getClass().getName())) return;
        try {
            if (author == null) {
                Class<?> c = packet.getClass();
                pos = c.getMethod("pos");
                sequence = c.getMethod("sequence");
                dimension = c.getMethod("dimension");
                author = c.getMethod("author");
            }
            UUID who = (UUID) author.invoke(packet);
            Last last = who == null ? null : LAST.get(who);
            if (last == null) return;
            if (System.currentTimeMillis() - last.at > KEPT_MS) {
                LAST.remove(who);
                return;
            }
            // the very ping: the same number, put at the same place
            if ((Integer) sequence.invoke(packet) != last.sequence || !last.world.equals(pos.invoke(packet))) return;
            if (to.serverLevel() != last.level || !NET.hasChannel(to) || !watches(to, last)) return;
            NET.toPlayer(to, new ShownOnShip(who, last.sequence, (Integer) dimension.invoke(packet), last.world, last.onShip));
            passedOn++;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] Ping Wheel is not the 1.12 this was written for ({}): pings on ships stay where they were put", e.toString());
        }
    }

    /** Whether the player's client has the ship: Valkyrien Skies answers for ship chunks with those who watch the ship. */
    private static boolean watches(ServerPlayer player, Last last) {
        return last.level.getChunkSource().chunkMap.getPlayers(new ChunkPos(BlockPos.containing(last.onShip)), false).contains(player);
    }

    // ---- messages --------------------------------------------------------------------------------------------------

    private static void write(FriendlyByteBuf buf, Vec3 v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    private static Vec3 read(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    /** Client to server, right before a ping: the ping {@code sequence} at {@code world} hit {@code onShip} (shipyard). */
    public record OnShip(int sequence, Vec3 world, Vec3 onShip) {
        static void encode(OnShip msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.sequence);
            write(buf, msg.world);
            write(buf, msg.onShip);
        }

        static OnShip decode(FriendlyByteBuf buf) {
            return new OnShip(buf.readVarInt(), read(buf), read(buf));
        }

        static void handle(OnShip msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> received(player, msg));
        }
    }

    /** Server to client, with a ping: {@code author}'s ping {@code sequence}, sent as being at {@code world}, is at {@code onShip}. */
    public record ShownOnShip(UUID author, int sequence, int dimension, Vec3 world, Vec3 onShip) {
        static void encode(ShownOnShip msg, FriendlyByteBuf buf) {
            buf.writeUUID(msg.author);
            buf.writeVarInt(msg.sequence);
            buf.writeInt(msg.dimension);
            write(buf, msg.world);
            write(buf, msg.onShip);
        }

        static ShownOnShip decode(FriendlyByteBuf buf) {
            return new ShownOnShip(buf.readUUID(), buf.readVarInt(), buf.readInt(), read(buf), read(buf));
        }

        static void handle(ShownOnShip msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSink s = sink;
                if (s != null) s.shown(msg);
            });
        }
    }
}
