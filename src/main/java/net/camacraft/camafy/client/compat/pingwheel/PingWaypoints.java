package net.camacraft.camafy.client.compat.pingwheel;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.compat.xaero.XaeroWaypoints;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ping Wheel's pings on Xaero's maps (0.1.164, patch {@code ping_wheel_waypoints}): every ping the client holds in the
 * world it is in is a waypoint on the minimap and the World Map for as long as Ping Wheel shows its marker, named after
 * the player who pinged and in the nearest of Xaero's colours to their team's (white without a team).
 *
 * <p>Read once a client tick from Ping Wheel's own list ({@code PingManager.PING_REPO}), so who gets a ping stays Ping
 * Wheel's and the server's decision (channels, {@code ping_wheel_circle}, a match's rules), a ping on a mob or an item
 * moves as Ping Wheel moves it, and the waypoint goes when the ping does: its time is up, the same player's next
 * ping takes its place, the player changes dimension or leaves. The waypoints are on a third-party list of Camafy's own
 * ({@link XaeroWaypoints}, origin {@code camafy:pings}), which Xaero never writes to the player's waypoint files.
 *
 * <p>Xaero's own mark in the world is not drawn for them ({@code mixin.client.pingwheel.XaeroWorldPingMixin}), since Ping
 * Wheel's marker is already there. By reflection on Ping Wheel 1.12; anything not where it was leaves the maps
 * as they were, logged once. {@code -Dcamafy.pingWaypoints=false} leaves it out. Client thread only.
 */
public final class PingWaypoints {
    public static final String PATCH = "ping_wheel_waypoints";
    /** Camafy's list for pings on Xaero's maps. */
    public static final ResourceLocation ORIGIN = Camafy.id("pings");
    private static final int WHITE = 0xFFFFFF;

    private static List<?> pings;
    private static Field author, sequence, dimension, position;
    private static Method playerInfo, teamColor, expired;

    /** The ids on Xaero's list now. */
    private static final Set<String> SHOWN = new HashSet<>();
    private static long hiddenInWorld;

    private PingWaypoints() {}

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH) || "false".equalsIgnoreCase(System.getProperty("camafy.pingWaypoints"))) return;
        if (!ModList.get().isLoaded("pingwheel") || !bind()) return;
        forge.addListener(PingWaypoints::onClientTick);
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> clear());
    }

    private static boolean bind() {
        try {
            Class<?> data = Class.forName("nx.pingwheel.common.core.PingData");
            Class<?> view = Class.forName("nx.pingwheel.common.core.PingView");
            pings = (List<?>) Class.forName("nx.pingwheel.common.core.PingManager").getField("PING_REPO").get(null);
            author = data.getField("authorId");
            sequence = data.getField("sequence");
            dimension = data.getField("dimension");
            position = data.getDeclaredField("pos");
            position.setAccessible(true);
            playerInfo = view.getMethod("getPlayerInfo");
            teamColor = view.getMethod("getTeamColor");
            expired = view.getMethod("isExpired");
            return pings != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] Ping Wheel is not the 1.12 this was written for ({}): its pings are not shown on Xaero's maps", e.toString());
            return false;
        }
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || pings == null || (pings.isEmpty() && SHOWN.isEmpty())) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            clear();
            return;
        }
        if (!XaeroWaypoints.available()) return;
        Set<String> now = new HashSet<>();
        try {
            int here = level.dimension().location().hashCode(); // how Ping Wheel names a dimension
            for (Object ping : pings) {
                if (dimension.getInt(ping) != here || (Boolean) expired.invoke(ping)) continue;
                Vec3 at = (Vec3) position.get(ping);
                if (at == null) continue;
                at = Ships.toWorld(level, at);
                UUID who = (UUID) author.get(ping);
                String id = who + ":" + sequence.getInt(ping);
                PlayerInfo info = (PlayerInfo) playerInfo.invoke(ping);
                String name = info == null ? "Ping" : info.getProfile().getName();
                int color = (Integer) teamColor.invoke(ping) & 0xFFFFFF;
                if (XaeroWaypoints.put(ORIGIN, id, level.dimension(), Mth.floor(at.x), Mth.floor(at.y), Mth.floor(at.z), name, initial(name), color)) now.add(id);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] Ping Wheel's pings can't be read in this build: they are not shown on Xaero's maps", e);
            pings = null;
            clear();
            return;
        }
        for (String id : SHOWN) if (!now.contains(id)) XaeroWaypoints.remove(ORIGIN, id);
        SHOWN.clear();
        SHOWN.addAll(now);
    }

    private static void clear() {
        if (SHOWN.isEmpty()) return;
        SHOWN.clear();
        XaeroWaypoints.clear(ORIGIN);
    }

    private static String initial(String name) {
        return name.isEmpty() ? "P" : String.valueOf(Character.toUpperCase(name.charAt(0)));
    }

    /** Whether a waypoint of Xaero's is a ping's, whose mark in the world Ping Wheel draws. */
    public static boolean drawnByPingWheel(@Nullable Object waypoint) {
        if (SHOWN.isEmpty() || !ORIGIN.equals(XaeroWaypoints.originOf(waypoint))) return false;
        hiddenInWorld++;
        return true;
    }

    /** How often Xaero was kept from drawing a ping's mark in the world in this session (for tests). */
    public static long hiddenInWorld() {
        return hiddenInWorld;
    }

    /** The ids of the pings on Xaero's list now (for tests). */
    public static Set<String> shown() {
        return Set.copyOf(SHOWN);
    }
}
