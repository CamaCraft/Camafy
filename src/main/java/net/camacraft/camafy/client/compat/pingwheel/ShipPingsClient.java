package net.camacraft.camafy.client.compat.pingwheel;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.pingwheel.ShipPings;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The client's half of {@link ShipPings}: which point of a ship the player's own ping hit goes to the server ahead of the
 * ping, and a ping that is on a ship is put where that point is on every frame, before Ping Wheel works out where on the
 * screen it goes ({@code mixin.client.pingships.PingViewShipMixin}). Everything else that reads the ping's place (its
 * distance, Camafy's waypoint on Xaero's maps) follows by itself. When the ship is gone or no longer loaded the ping
 * stays where it last was. Client thread only.
 */
public final class ShipPingsClient {
    /** A ping by who made it and its number. */
    private record Key(UUID author, int sequence) {
    }

    private record OnShip(int dimension, Vec3 world, Vec3 onShip, long at) {
    }

    private static final String TO_SERVER = "nx.pingwheel.common.network.PingLocationC2SPacket";
    private static final long KEPT_MS = 10 * 60_000L;
    private static final Map<Key, OnShip> SHOWN = new HashMap<>();
    @Nullable
    private static BlockHitResult lastHit;
    private static Method sentPos, sentSequence, sentEntity;
    private static Field author, sequence, dimension, position;
    private static boolean broken;
    private static long moved;

    private ShipPingsClient() {
    }

    public static void init(IEventBus forge) {
        if (!Patches.isOn(ShipPings.PATCH) || !ModPresence.isLoaded("pingwheel")) return;
        ShipPings.setClientSink(ShipPingsClient::shown);
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            SHOWN.clear();
            lastHit = null;
        });
    }

    // ---- the player's own ping --------------------------------------------------------------------------------------

    /** What Ping Wheel's look for the pinged place found ({@code Raycast.traceDirectional}). */
    public static void traced(@Nullable HitResult hit) {
        lastHit = hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    /** Ping Wheel is about to send {@code packet} to the server. */
    public static void sending(Object packet) {
        BlockHitResult hit = lastHit;
        lastHit = null;
        if (hit == null || broken || packet == null || !ShipPings.on() || !TO_SERVER.equals(packet.getClass().getName())) return;
        ClientLevel level = Minecraft.getInstance().level;
        var connection = Minecraft.getInstance().getConnection();
        if (level == null || connection == null) return;
        try {
            if (sentPos == null) {
                Class<?> c = packet.getClass();
                sentSequence = c.getMethod("sequence");
                sentEntity = c.getMethod("entity");
                sentPos = c.getMethod("pos");
            }
            Vec3 world = (Vec3) sentPos.invoke(packet);
            if (sentEntity.invoke(packet) != null || !hit.getLocation().equals(world)) return;
            Vec3 onShip = pointOnShip(level, hit);
            if (onShip == null || !ShipPings.NET.raw().isRemotePresent(connection.getConnection())) return;
            ShipPings.NET.toServer(new ShipPings.OnShip((Integer) sentSequence.invoke(packet), world, onShip));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] Ping Wheel is not the 1.12 this was written for ({}): pings on ships stay where they are put", e.toString());
        }
    }

    /** The point of the ship a hit is at, in the shipyard, or null for a hit on no ship. A hit's place is in the world, its block in the shipyard. */
    @Nullable
    static Vec3 pointOnShip(ClientLevel level, BlockHitResult hit) {
        BlockPos block = hit.getBlockPos();
        if (!Ships.inShipyard(level, block)) return null;
        ShipRef ship = Ships.managing(level, block);
        Vec3 p = ship == null ? null : ship.toShip(hit.getLocation(), ShipRef.Pose.RENDER);
        if (p == null) return null;
        // on the block that was hit, whatever the two poses of a fast ship say
        return new Vec3(Mth.clamp(p.x, block.getX(), block.getX() + 1.0), Mth.clamp(p.y, block.getY(), block.getY() + 1.0),
                Mth.clamp(p.z, block.getZ(), block.getZ() + 1.0));
    }

    // ---- pings shown -----------------------------------------------------------------------------------------------

    private static void shown(ShipPings.ShownOnShip msg) {
        long now = System.currentTimeMillis();
        SHOWN.values().removeIf(s -> now - s.at > KEPT_MS);
        SHOWN.put(new Key(msg.author(), msg.sequence()), new OnShip(msg.dimension(), msg.world(), msg.onShip(), now));
    }

    /**
     * A frame is about to work out where {@code view} (Ping Wheel's {@code PingView}) is on the screen. {@code asSent}: the
     * place it came with. A player's next ping can have the same number (a correction): it is the ping on the ship only
     * when it came with the same place.
     */
    public static void frame(Object view, Vec3 asSent) {
        if (SHOWN.isEmpty() || broken) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        try {
            if (position == null) bind(view);
            UUID who = (UUID) author.get(view);
            OnShip on = who == null ? null : SHOWN.get(new Key(who, sequence.getInt(view)));
            if (on == null || !on.world.equals(asSent) || dimension.getInt(view) != level.dimension().location().hashCode()) return;
            ShipRef ship = Ships.managing(level, on.onShip.x, on.onShip.y, on.onShip.z);
            Vec3 at = ship == null ? null : ship.toWorld(on.onShip, ShipRef.Pose.RENDER);
            if (at == null) return;
            position.set(view, at);
            moved++;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] Ping Wheel is not the 1.12 this was written for ({}): pings on ships stay where they were put", e.toString());
        }
    }

    /** The place a ping holds now, or null. */
    @Nullable
    public static Vec3 placeOf(Object view) {
        try {
            if (position == null) bind(view);
            return (Vec3) position.get(view);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            return null;
        }
    }

    private static void bind(Object view) throws ReflectiveOperationException {
        Class<?> data = view.getClass().getSuperclass();
        author = data.getField("authorId");
        sequence = data.getField("sequence");
        dimension = data.getField("dimension");
        Field p = data.getDeclaredField("pos");
        p.setAccessible(true);
        position = p;
    }

    /** Frames in which a ping was moved with its ship (for the harness). */
    public static long moved() {
        return moved;
    }
}
