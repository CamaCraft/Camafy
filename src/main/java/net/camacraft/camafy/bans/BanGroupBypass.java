package net.camacraft.camafy.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

/**
 * Players past some groups of bans by permission (0.1.141): {@code camafy.itembans.bypass.<group>} lets a player past
 * that group's bans, {@code camafy.itembans.bypass.all} past every group's (a permissions mod's wildcard
 * {@code camafy.itembans.bypass.*} does the same). Nobody holds them by default, operators neither: only a permissions
 * mod gives them (LuckPerms: {@code /lp group gunsmith permission set camafy.itembans.bypass.guns true}). For such a
 * player the bans of those groups are as if they weren't there, on the server (inventory, pickups, use, placing) and on
 * their client (JEI, the creative tabs), which hears the groups with the list ({@link BanSync}). A recipe ban stays
 * for everyone: the recipe lookups are the server's, not a player's.
 *
 * <p>Cheap: the groups a player bypasses are read from the permissions at login, after the list changes and every
 * {@link #REFRESH_TICKS} ticks, never per check; a check asks one mask from a map, and nothing at all while nobody
 * bypasses a group. The nodes of the groups in the file are made known to Forge when the file is read, before a server
 * starts ({@link #registerNodes}); a group added while the server runs gets its own node at the next start, and
 * {@code bypass.all} covers it until then.</p>
 *
 * @since 0.1.141
 */
public final class BanGroupBypass {
    /** How often the permissions are read again for every player online (five seconds). */
    public static final int REFRESH_TICKS = 100;
    /** Above any operator's level: the node's own answer is no, so only a permissions mod gives it. */
    public static final int LEVEL = 5;

    /** Per player, the groups they bypass (server: every such player online; client: its own player). */
    private static final Map<UUID, Set<String>> GROUPS = new ConcurrentHashMap<>();
    /** Per player, their mask for one list (recomputed when the list or their groups change). */
    private static final Map<UUID, Cached> MASKS = new ConcurrentHashMap<>();
    /** A stand-in for the permissions mod: (player, full node name) -> holds it (tests). */
    private static volatile @Nullable BiPredicate<UUID, String> answer;

    private record Cached(BanList list, Set<String> groups, long mask) {
    }

    private BanGroupBypass() {
    }

    /** The permission name of a group's bypass, without the {@code camafy.} in front. */
    public static String node(String group) {
        return "itembans.bypass." + group;
    }

    /** Makes the nodes of every group of the list (and {@code bypass.all}) known, so a starting server registers them. */
    public static void registerNodes(BanList list) {
        Permissions.entry(Camafy.MODID, node(BanGroup.ALL), LEVEL);
        for (String g : list.groupIds()) Permissions.entry(Camafy.MODID, node(g), LEVEL);
    }

    /** A stand-in for the permissions mod (tests), null for the real one. */
    public static void answer(@Nullable BiPredicate<UUID, String> stand) {
        answer = stand;
    }

    // ---- the checks -------------------------------------------------------------------------------------------------

    /** The groups this player bypasses, as bits of {@code list} ({@link BanList#groupBit}); 0 for none. Either side. */
    public static long mask(@Nullable Player player, BanList list) {
        if (player == null || GROUPS.isEmpty()) return 0L;
        UUID id = player.getUUID();
        Set<String> groups = GROUPS.get(id);
        if (groups == null || groups.isEmpty()) return 0L;
        Cached c = MASKS.get(id);
        if (c != null && c.list == list && c.groups == groups) return c.mask;
        long m = 0L;
        for (String g : groups) {
            if (g.equals(BanGroup.ALL)) return everything(id, list, groups);
            m |= list.groupBit(g);
        }
        MASKS.put(id, new Cached(list, groups, m));
        return m;
    }

    private static long everything(UUID id, BanList list, Set<String> groups) {
        MASKS.put(id, new Cached(list, groups, -1L));
        return -1L;
    }

    /** The groups this player bypasses (empty for none); {@code all} stands for every group. */
    public static Set<String> groupsOf(UUID player) {
        Set<String> g = GROUPS.get(player);
        return g == null ? Set.of() : Collections.unmodifiableSet(g);
    }

    // ---- the server -------------------------------------------------------------------------------------------------

    /** Reads every online player's groups again; a player whose groups changed is sent the list. */
    public static void refresh(MinecraftServer server) {
        if (server.getPlayerList() == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) refresh(p, true);
    }

    /**
     * Reads one player's groups from the permissions. When they changed and {@code tell}, the player's client is sent
     * the list again (with the groups) and, for a group they lost, their inventory is swept. True when they changed.
     */
    public static boolean refresh(ServerPlayer player, boolean tell) {
        BanList list = ItemBans.current();
        Set<String> now = new LinkedHashSet<>();
        if (holds(player, BanGroup.ALL)) {
            now.add(BanGroup.ALL);
        } else {
            for (String g : list.groupIds()) if (holds(player, g)) now.add(g);
        }
        UUID id = player.getUUID();
        Set<String> before = GROUPS.getOrDefault(id, Set.of());
        if (before.equals(now)) return false;
        if (now.isEmpty()) GROUPS.remove(id);
        else GROUPS.put(id, Collections.unmodifiableSet(now));
        MASKS.remove(id);
        Camafy.LOGGER.info("[Camafy] item bans: {} bypasses the groups {}", player.getGameProfile().getName(), now.isEmpty() ? "[] (none)" : now);
        if (tell) {
            BanSync.send(player);
            boolean lost = false;
            for (String g : before) if (!now.contains(g)) lost = true;
            if (lost) BanEnforcement.sweepPlayer(player);
        }
        return true;
    }

    private static boolean holds(ServerPlayer player, String group) {
        BiPredicate<UUID, String> stand = answer;
        if (stand != null) return stand.test(player.getUUID(), Camafy.MODID + "." + node(group));
        return Permissions.has(player, Camafy.MODID, node(group), LEVEL);
    }

    // ---- the client -------------------------------------------------------------------------------------------------

    /** The server's word on this client's own player (with each list). */
    public static void setLocal(UUID player, @Nullable Set<String> groups) {
        MASKS.remove(player);
        if (groups == null || groups.isEmpty()) GROUPS.remove(player);
        else GROUPS.put(player, Collections.unmodifiableSet(new LinkedHashSet<>(groups)));
    }

    /** A player left, or this client's session ended. */
    public static void forget(UUID player) {
        GROUPS.remove(player);
        MASKS.remove(player);
    }

    /** The server stopped. */
    public static void clear() {
        GROUPS.clear();
        MASKS.clear();
    }

    /** How many players bypass some group now (the tests). */
    public static int count() {
        return GROUPS.size();
    }
}
