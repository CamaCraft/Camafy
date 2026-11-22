package net.camacraft.camafy.bans;

import net.camacraft.camafy.Camafy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staff who step past the item bans for a while (0.1.114). The pack keeps operators under the bans ({@code exempt.ops}
 * false: an operator sees the pack as players do), so a staff member who needs a banned item for a test or a build
 * turns the bans off for themselves alone: {@code /itemban bypass}, or taking an item from {@code /itemban menu} or
 * with {@code /itemban take}, which turn it on for them (the inventory sweep would take the item back within a
 * second otherwise). While it is on, {@link ItemBans#isBanned} answers false for that player for every kind: the
 * server leaves their inventory, pickups, uses and placing alone, and their client shows the banned items in JEI and
 * the creative tabs again (the state travels with the ban list on {@code camafy:bans}). It ends with
 * {@code /itemban bypass off} or when the server stops; a player who logs back in with it on is told. Nothing
 * changes for anyone else: the set holds only the players who asked.
 *
 * <p>Both sides keep the set: the server every bypassing player's id, a client only its own player's, as the server
 * told it (in single player the two are one set).</p>
 *
 * @since 0.1.114
 */
public final class BanBypass {
    private static final Set<UUID> ACTIVE = ConcurrentHashMap.newKeySet();

    private BanBypass() {
    }

    /** Whether the bans are off for this player (either side). */
    public static boolean applies(@Nullable Player player) {
        return player != null && !ACTIVE.isEmpty() && ACTIVE.contains(player.getUUID());
    }

    public static boolean has(UUID player) {
        return ACTIVE.contains(player);
    }

    /** {@code ItemEntity.thrower} (1.20.1 has its setter only). */
    private static @Nullable java.lang.reflect.Field thrower;
    private static boolean throwerLooked;

    /** Whether the player who dropped this item bypasses the bans (their drop is not taken off the ground). */
    public static boolean throwerBypasses(ItemEntity item) {
        if (ACTIVE.isEmpty()) return false;
        if (!throwerLooked) {
            throwerLooked = true;
            try {
                thrower = net.minecraftforge.fml.util.ObfuscationReflectionHelper.findField(ItemEntity.class, "f_31988_");
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] item bans: ItemEntity.thrower not found, a bypassing player's drops vanish like anyone's: {}", e.toString());
            }
        }
        if (thrower == null) return false;
        try {
            return thrower.get(item) instanceof UUID u && ACTIVE.contains(u);
        } catch (IllegalAccessException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Turns the bypass on or off for a player, tells their client (the list is sent again with the new state, so JEI
     * and the creative tabs follow) and logs it. Server thread. True when the state changed.
     */
    public static boolean set(ServerPlayer player, boolean on) {
        boolean changed = on ? ACTIVE.add(player.getUUID()) : ACTIVE.remove(player.getUUID());
        if (changed) {
            Camafy.LOGGER.info("[Camafy] item bans: {} {} the bans for themselves", player.getGameProfile().getName(), on ? "bypasses" : "no longer bypasses");
            BanSync.send(player);
            if (!on) BanEnforcement.sweepPlayer(player);
        }
        return changed;
    }

    /** The server's word on this client's own player, with each list it sends. Client side. */
    public static void setLocal(UUID player, boolean on) {
        if (on) ACTIVE.add(player);
        else ACTIVE.remove(player);
    }

    /** A player left (the server) or this client's session ended. */
    public static void forget(UUID player) {
        ACTIVE.remove(player);
    }

    /** The server stopped. */
    public static void clear() {
        ACTIVE.clear();
    }

    /** How many players bypass the bans now (the tests). */
    public static int count() {
        return ACTIVE.size();
    }
}
