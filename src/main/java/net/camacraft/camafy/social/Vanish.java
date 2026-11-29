package net.camacraft.camafy.social;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/**
 * Staff hidden from other players (0.1.134), as {@link Friends} is for friend lists: one mod keeps who is vanished
 * ({@link Provider}: CamaCraft Essentials' {@code /vanish}) and every mod that shows a player to others asks here first:
 * a friend's online notice and the friends list (CamaCraft Social's presence), join and leave lines, a server's player
 * counts, a game's roster, a hub's sidebar, a leaderboard of who is online. Without a provider nobody is vanished.
 * <pre>{@code
 * if (Vanish.isVanished(player)) return;                 // say nothing of them to others
 * if (!Vanish.canSee(viewer, target.getUUID())) skip();  // staff who may see vanished players still do
 * Vanish.listen((uuid, vanished) -> refresh(uuid));      // someone vanished (true) or showed again (false)
 * }</pre>
 * Answers never wait; a provider that throws is skipped, logged once. Server thread.
 */
public final class Vanish {
    /** Who is vanished: kept by one mod. Answers from memory, never waits. */
    public interface Provider {
        /** Whether the player (online on this server or not) is hidden from other players. */
        boolean isVanished(UUID player);

        /** Whether {@code viewer} sees vanished players anyway (staff with the provider's permission). False by default. */
        default boolean seesVanished(ServerPlayer viewer) {
            return false;
        }
    }

    private record Entry(ResourceLocation id, Provider provider) {}

    private static volatile Entry provider;
    private static final List<BiConsumer<UUID, Boolean>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean warned;

    private Vanish() {}

    /** Registers who is vanished (one per server: a later registration replaces an earlier one). At mod construction. */
    public static void register(ResourceLocation id, Provider p) {
        if (id == null || p == null) return;
        Entry before = provider;
        provider = new Entry(id, p);
        if (before != null && !before.id.equals(id)) Camafy.LOGGER.warn("[Camafy] vanish: {} replaces {}", id, before.id);
    }

    /** Whether a mod keeps vanished players on this server. */
    public static boolean available() {
        return provider != null;
    }

    /** The provider's id, or null. */
    @Nullable
    public static ResourceLocation providerId() {
        Entry e = provider;
        return e == null ? null : e.id;
    }

    /** Whether the player is hidden from other players. */
    public static boolean isVanished(@Nullable UUID player) {
        Entry e = provider;
        if (e == null || player == null) return false;
        try {
            return e.provider.isVanished(player);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return false;
        }
    }

    /** Whether the entity is a vanished player. */
    public static boolean isVanished(@Nullable Entity entity) {
        return entity instanceof ServerPlayer p && isVanished(p.getUUID());
    }

    /** Whether {@code viewer} may be shown {@code target}: always themselves, anyone not vanished, and vanished players to staff who see them. */
    public static boolean canSee(@Nullable ServerPlayer viewer, @Nullable UUID target) {
        if (target == null) return false;
        if (!isVanished(target)) return true;
        if (viewer == null) return false;
        if (viewer.getUUID().equals(target)) return true;
        Entry e = provider;
        if (e == null) return true;
        try {
            return e.provider.seesVanished(viewer);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return false;
        }
    }

    /** Hears that a player vanished ({@code true}) or showed again ({@code false}), on the server thread. */
    public static void listen(BiConsumer<UUID, Boolean> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    /** The provider calls this when a player vanishes or shows again (server thread). */
    public static void changed(UUID player, boolean vanished) {
        if (player == null) return;
        for (BiConsumer<UUID, Boolean> l : LISTENERS) {
            try {
                l.accept(player, vanished);
            } catch (RuntimeException ex) {
                Camafy.LOGGER.warn("[Camafy] vanish: a listener failed for {}", player, ex);
            }
        }
    }

    private static void fail(Entry e, RuntimeException ex) {
        if (warned) return;
        warned = true;
        Camafy.LOGGER.warn("[Camafy] vanish: {} failed; nobody counts as vanished while it fails", e.id, ex);
    }
}
