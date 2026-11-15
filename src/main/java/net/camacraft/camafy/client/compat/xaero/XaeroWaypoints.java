package net.camacraft.camafy.client.compat.xaero;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Waypoints of a mod's own on Xaero's Minimap (and so on Xaero's World Map and in Xaero's in-world markers), through
 * Xaero's third-party waypoint lists (26.x: {@code xaero.hud.minimap.waypoint.thirdparty}). A third-party list belongs to
 * one mod (its origin id), is kept per world container (a dimension of the server the client is on) and is never written
 * to the player's own waypoint sets or to disk; Xaero itself fills one that way for Waystones. Reached by reflection, so
 * Camafy neither needs Xaero to build nor to run.
 *
 * <p>The way in is looked up once: Xaero's minimap module and its session, the session's world manager and dimension
 * helper, the container of a dimension, its third-party list for an origin, and the waypoint's constructor, colours and
 * purpose. When the minimap is missing, or anything of that is not where this was written to find it, the class says
 * so in one log line and stands down ({@link #available} false), and the caller draws its waypoints itself. Switch:
 * {@code -Dcamafy.xaeroWaypoints=false}.
 *
 * <p>Client thread only.
 *
 * @since 0.1.95
 */
public final class XaeroWaypoints {
    private static final boolean SWITCHED_ON = !"false".equals(System.getProperty("camafy.xaeroWaypoints"));

    private static boolean looked, works;
    private static Object minimapModule;
    private static Method currentSession, worldManager, dimensionHelper, autoRoot, directoryName, containerPath, pathResolve,
            addSubContainer, thirdPartyManager, listOf, listAdd, listRemove, listGet, clearOrigin, getX, getY, getZ, setX, setY, setZ,
            colorHex;
    private static Constructor<?> waypointNew;
    private static Object[] colors;
    private static Object purposeNormal;

    /** What this class put on Xaero's lists: origin and id to the list and the waypoint object. */
    private record Placed(Object list, Object waypoint, String name, String initials, int colorIndex) {}
    private static final Map<String, Placed> PLACED = new HashMap<>();

    private XaeroWaypoints() {}

    /** Whether Xaero's Minimap is there and its third-party waypoint lists can be reached. */
    public static boolean available() {
        if (!looked) look();
        return works;
    }

    private static void look() {
        looked = true;
        if (!SWITCHED_ON || !ModList.get().isLoaded("xaerominimap") && !ModList.get().isLoaded("xaerominimapfair")) return;
        try {
            Class<?> modules = Class.forName("xaero.hud.minimap.BuiltInHudModules");
            minimapModule = modules.getField("MINIMAP").get(null);
            currentSession = minimapModule.getClass().getMethod("getCurrentSession");
            Class<?> session = Class.forName("xaero.hud.minimap.module.MinimapSession");
            worldManager = session.getMethod("getWorldManager");
            dimensionHelper = session.getMethod("getDimensionHelper");
            autoRoot = Class.forName("xaero.hud.minimap.world.MinimapWorldManager").getMethod("getAutoRootContainer");
            directoryName = Class.forName("xaero.hud.minimap.world.MinimapDimensionHelper").getMethod("getDimensionDirectoryName", ResourceKey.class);
            Class<?> container = Class.forName("xaero.hud.minimap.world.container.MinimapWorldContainer");
            Class<?> path = Class.forName("xaero.hud.path.XaeroPath");
            containerPath = container.getMethod("getPath");
            pathResolve = path.getMethod("resolve", String.class);
            addSubContainer = container.getMethod("addSubContainer", path);
            thirdPartyManager = container.getMethod("getThirdPartyWaypointManager");
            Class<?> manager = Class.forName("xaero.hud.minimap.waypoint.thirdparty.ThirdPartyWaypointManager");
            listOf = manager.getMethod("get", ResourceLocation.class);
            clearOrigin = manager.getMethod("clearOrigin", ResourceLocation.class);
            Class<?> list = Class.forName("xaero.hud.minimap.waypoint.thirdparty.ThirdPartyWaypoints");
            Class<?> waypoint = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            listAdd = list.getMethod("add", String.class, waypoint);
            listRemove = list.getMethod("remove", String.class);
            listGet = list.getMethod("get", String.class);
            Class<?> color = Class.forName("xaero.hud.minimap.waypoint.WaypointColor");
            Class<?> purpose = Class.forName("xaero.hud.minimap.waypoint.WaypointPurpose");
            waypointNew = waypoint.getConstructor(int.class, int.class, int.class, String.class, String.class, color, purpose);
            colors = (Object[]) color.getMethod("values").invoke(null);
            colorHex = color.getMethod("getHex");
            purposeNormal = purpose.getField("NORMAL").get(null);
            getX = waypoint.getMethod("getX");
            getY = waypoint.getMethod("getY");
            getZ = waypoint.getMethod("getZ");
            setX = waypoint.getMethod("setX", int.class);
            setY = waypoint.getMethod("setY", int.class);
            setZ = waypoint.getMethod("setZ", int.class);
            works = colors.length > 0;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            works = false;
            Camafy.LOGGER.warn("[Camafy] Xaero's Minimap is not the 26.x this was written for ({}): match waypoints are drawn by Camafy instead", e.toString());
        }
    }

    private static String key(ResourceLocation origin, String id) {
        return origin + "|" + id;
    }

    /** The third-party list of an origin in the container of a dimension, or null while there is no minimap session. */
    @Nullable
    private static Object list(ResourceLocation origin, ResourceKey<Level> dimension) throws ReflectiveOperationException {
        Object session = currentSession.invoke(minimapModule);
        if (session == null) return null;
        Object root = autoRoot.invoke(worldManager.invoke(session));
        if (root == null) return null;
        String dir = (String) directoryName.invoke(dimensionHelper.invoke(session), dimension);
        Object container = addSubContainer.invoke(root, pathResolve.invoke(containerPath.invoke(root), dir));
        return container == null ? null : listOf.invoke(thirdPartyManager.invoke(container), origin);
    }

    /** The colour of Xaero's palette nearest to an RGB colour. */
    private static int colorIndex(int rgb) {
        int best = 0;
        long bestDistance = Long.MAX_VALUE;
        for (int i = 0; i < colors.length; i++) {
            int hex;
            try {
                hex = (Integer) colorHex.invoke(colors[i]);
            } catch (ReflectiveOperationException | RuntimeException e) {
                continue;
            }
            long dr = ((hex >> 16) & 0xFF) - ((rgb >> 16) & 0xFF), dg = ((hex >> 8) & 0xFF) - ((rgb >> 8) & 0xFF), db = (hex & 0xFF) - (rgb & 0xFF);
            long distance = 3 * dr * dr + 4 * dg * dg + 2 * db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    /**
     * Puts a waypoint of {@code origin} on Xaero's list for a dimension, or moves the one already there; a new name, initials
     * or colour replaces it. False when Xaero can't take it right now (no minimap session yet): the caller draws it itself.
     *
     * @param initials what Xaero writes in the waypoint's mark (one or two letters)
     * @param rgb      the colour, matched to the nearest of Xaero's sixteen and five
     */
    public static boolean put(ResourceLocation origin, String id, ResourceKey<Level> dimension, int x, int y, int z, String name, String initials, int rgb) {
        if (!available()) return false;
        String key = key(origin, id);
        try {
            int color = colorIndex(rgb & 0xFFFFFF);
            Placed placed = PLACED.get(key);
            Object list = list(origin, dimension);
            if (list == null) return false;
            if (placed != null && placed.list == list && placed.name.equals(name) && placed.initials.equals(initials) && placed.colorIndex == color
                    && listGet.invoke(list, id) == placed.waypoint) {
                Object w = placed.waypoint;
                if ((Integer) getX.invoke(w) != x) setX.invoke(w, x);
                if ((Integer) getY.invoke(w) != y) setY.invoke(w, y);
                if ((Integer) getZ.invoke(w) != z) setZ.invoke(w, z);
                return true;
            }
            if (placed != null && placed.list != list) listRemove.invoke(placed.list, id);
            Object waypoint = waypointNew.newInstance(x, y, z, name, initials, colors[color], purposeNormal);
            listAdd.invoke(list, id, waypoint);
            PLACED.put(key, new Placed(list, waypoint, name, initials, color));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            stopWorking(e);
            return false;
        }
    }

    /** Takes one of an origin's waypoints off Xaero's list. */
    public static void remove(ResourceLocation origin, String id) {
        Placed placed = PLACED.remove(key(origin, id));
        if (placed == null || !works) return;
        try {
            listRemove.invoke(placed.list, id);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            stopWorking(e);
        }
    }

    /** Takes every waypoint of an origin off Xaero's lists. */
    public static void clear(ResourceLocation origin) {
        String prefix = origin + "|";
        PLACED.entrySet().removeIf(e -> {
            if (!e.getKey().startsWith(prefix)) return false;
            if (works) {
                try {
                    listRemove.invoke(e.getValue().list, e.getKey().substring(prefix.length()));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                    stopWorking(ex);
                }
            }
            return true;
        });
    }

    /**
     * Where one of an origin's waypoints is on Xaero's own list ("x y z" as Xaero holds it), or null when Xaero's list
     * does not have it: read back from Xaero, for tests and for a look from outside.
     */
    @Nullable
    public static String where(ResourceLocation origin, String id) {
        Placed placed = PLACED.get(key(origin, id));
        if (placed == null || !works) return null;
        try {
            Object w = listGet.invoke(placed.list, id);
            if (w == null) return null;
            return getX.invoke(w) + " " + getY.invoke(w) + " " + getZ.invoke(w);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** A dimension's key from its id as text, or null for an empty or unreadable one. */
    @Nullable
    public static ResourceKey<Level> dimension(String id) {
        ResourceLocation location = id == null || id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return location == null ? null : ResourceKey.create(Registries.DIMENSION, location);
    }

    private static void stopWorking(Throwable e) {
        if (!works) return;
        works = false;
        PLACED.clear();
        Camafy.LOGGER.warn("[Camafy] Xaero's Minimap refused a waypoint ({}): match waypoints are drawn by Camafy from now on", e.toString());
    }
}
