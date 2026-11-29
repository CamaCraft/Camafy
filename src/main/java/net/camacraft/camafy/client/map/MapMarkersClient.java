package net.camacraft.camafy.client.map;

import net.camacraft.camafy.client.compat.xaero.XaeroWaypoints;
import net.camacraft.camafy.map.MapMarkers;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The client of {@link MapMarkers} (0.1.136): each group's markers put on Xaero's lists as third-party waypoints of the
 * group's origin (its id), so Xaero's minimap, world map and in-world marks show them in their own world. What Xaero
 * can't take yet is tried again once a second; a group replaced takes away the markers it no longer has; everything is
 * taken off when the player leaves the server. Without Xaero's Minimap nothing is drawn. Since 0.1.137 a group's
 * waypoints are the server's ({@link XaeroWaypoints#fixed}): not in Xaero's waypoint menus, never deleted or disabled
 * there. Client thread.
 */
public final class MapMarkersClient {
    /** Every group's markers as the server sent them, and which of them are on Xaero's lists. */
    private static final Map<ResourceLocation, Map<String, MapMarkers.Marker>> GROUPS = new HashMap<>();
    private static final Map<ResourceLocation, Set<String>> PLACED = new HashMap<>();
    private static int ticks;

    private MapMarkersClient() {}

    public static void init(IEventBus forge) {
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END || GROUPS.isEmpty() || ++ticks % 20 != 0) return;
            placeMissing();
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> clearAll());
    }

    /** A group as the server sent it. */
    public static void received(ResourceLocation group, List<MapMarkers.Marker> markers) {
        // the server's markers: kept out of Xaero's waypoint menus and never deleted or disabled there (0.1.137)
        XaeroWaypoints.fixed(group);
        Map<String, MapMarkers.Marker> next = new HashMap<>();
        for (MapMarkers.Marker m : markers) next.put(m.id(), m);
        Set<String> placed = PLACED.computeIfAbsent(group, g -> new HashSet<>());
        for (String id : new HashSet<>(placed)) {
            MapMarkers.Marker now = next.get(id);
            MapMarkers.Marker was = GROUPS.getOrDefault(group, Map.of()).get(id);
            if (now == null || !now.equals(was)) {
                XaeroWaypoints.remove(group, id);
                placed.remove(id);
            }
        }
        if (next.isEmpty()) {
            GROUPS.remove(group);
            PLACED.remove(group);
            XaeroWaypoints.clear(group);
            return;
        }
        GROUPS.put(group, next);
        placeMissing();
    }

    private static void placeMissing() {
        if (Minecraft.getInstance().level == null || !XaeroWaypoints.available()) return;
        for (Map.Entry<ResourceLocation, Map<String, MapMarkers.Marker>> g : GROUPS.entrySet()) {
            Set<String> placed = PLACED.computeIfAbsent(g.getKey(), k -> new HashSet<>());
            for (MapMarkers.Marker m : g.getValue().values()) {
                if (placed.contains(m.id())) continue;
                ResourceKey<Level> dim = XaeroWaypoints.dimension(m.dimension());
                if (dim == null) continue;
                if (XaeroWaypoints.put(g.getKey(), m.id(), dim, m.x(), m.y(), m.z(), m.name(), m.initials(), m.color())) placed.add(m.id());
            }
        }
    }

    private static void clearAll() {
        for (ResourceLocation g : GROUPS.keySet()) XaeroWaypoints.clear(g);
        GROUPS.clear();
        PLACED.clear();
    }

    /** What the client has of a group: the markers and how many are on Xaero's lists (tests, the harness). */
    public static String describe(ResourceLocation group) {
        Map<String, MapMarkers.Marker> m = GROUPS.getOrDefault(group, Map.of());
        return m.size() + " marker(s), " + PLACED.getOrDefault(group, Set.of()).size() + " on Xaero's lists";
    }

    /** Where one marker is on Xaero's own list ("x y z"), or null. */
    public static String whereOnXaero(ResourceLocation group, String id) {
        return XaeroWaypoints.where(group, id);
    }
}
