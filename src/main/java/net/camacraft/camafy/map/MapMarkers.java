package net.camacraft.camafy.map;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Places a server shows on players' maps (0.1.136): each a marker of a group (a mod's own, {@code camaeconomy:shops}),
 * drawn on the client as one of Xaero's third-party waypoints (on the minimap, the world map and in the world; never
 * saved into the player's own waypoint sets: {@code client.compat.xaero.XaeroWaypoints}), in the marker's world only.
 * A server sends a group whole ({@link #show}: what the player should see of it now, replacing what was there);
 * {@link #clear} empties it. The client keeps a group until it is replaced or cleared, or the player leaves the server;
 * a marker Xaero can't take yet (no minimap session at the login) is placed as soon as it can.
 *
 * <p>Channel {@code camafy:markers}, clientbound, optional on both sides: a client without it is sent nothing
 * ({@link #has}). Library code: nothing is sent until a mod shows a group.
 */
public final class MapMarkers {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("markers"), "1");
    public static final int MAX_MARKERS = 512;
    private static boolean registered;

    /**
     * One place: an id unique in its group, the world ({@code minecraft:overworld}), the block, the name Xaero shows,
     * one or two letters for its mark, and a colour (matched to the nearest of Xaero's).
     */
    public record Marker(String id, String dimension, int x, int y, int z, String name, String initials, int color) {
        public Marker {
            id = cut(id, 64);
            dimension = cut(dimension, 128);
            name = cut(name, 64);
            initials = cut(initials == null || initials.isEmpty() ? "?" : initials, 2);
        }
    }

    private MapMarkers() {}

    /** Called once from Camafy's mod constructor, on either side. */
    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Group.class, Group::encode, Group::decode, Group::handle);
    }

    /** Whether the player's client has the channel (Camafy 0.1.136 or newer). */
    public static boolean has(@Nullable ServerPlayer player) {
        return player != null && !player.hasDisconnected() && NET.hasChannel(player);
    }

    /** Shows the player a group's markers, replacing what the group showed before (at most {@value #MAX_MARKERS}). */
    public static boolean show(ServerPlayer player, ResourceLocation group, List<Marker> markers) {
        if (!has(player)) return false;
        List<Marker> list = markers.size() > MAX_MARKERS ? List.copyOf(markers.subList(0, MAX_MARKERS)) : List.copyOf(markers);
        NET.toPlayer(player, new Group(group, list));
        return true;
    }

    /** Takes a group's markers off the player's maps. */
    public static boolean clear(ServerPlayer player, ResourceLocation group) {
        return show(player, group, List.of());
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** The message: a group and its markers (none: the group is cleared). */
    public record Group(ResourceLocation group, List<Marker> markers) {
        static void encode(Group m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.group);
            buf.writeVarInt(m.markers.size());
            for (Marker k : m.markers) {
                buf.writeUtf(k.id(), 64);
                buf.writeUtf(k.dimension(), 128);
                buf.writeInt(k.x());
                buf.writeInt(k.y());
                buf.writeInt(k.z());
                buf.writeUtf(k.name(), 64);
                buf.writeUtf(k.initials(), 2);
                buf.writeInt(k.color());
            }
        }

        static Group decode(FriendlyByteBuf buf) {
            ResourceLocation group = buf.readResourceLocation();
            int n = Math.min(MAX_MARKERS, buf.readVarInt());
            List<Marker> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new Marker(buf.readUtf(64), buf.readUtf(128), buf.readInt(), buf.readInt(), buf.readInt(), buf.readUtf(64), buf.readUtf(2), buf.readInt()));
            }
            return new Group(group, list);
        }

        static void handle(Group m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.map.MapMarkersClient.received(m.group, m.markers));
        }
    }
}
