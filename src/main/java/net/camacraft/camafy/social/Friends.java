package net.camacraft.camafy.social;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Players' friends and block lists (0.1.123), as {@link net.camacraft.camafy.team.Teams} is for teams: one mod keeps
 * them ({@link FriendProvider}: CamaCraft Social, network-wide on the shared storage) and every other mod asks here
 * (Game Start: a party invite or a lobby invite refused by a block, friends kept on one team). With no provider
 * registered {@link #available()} is false, nobody is anybody's friend and nobody blocks anybody: a mod with a friend
 * list of its own keeps using it then.
 * <pre>{@code
 * if (Friends.available()) {
 *     if (Friends.isBlocked(target, inviter)) refuse();
 *     boolean sameTeam = Friends.areFriends(a, b);
 * }
 * Friends.listen(player -> refresh(player));   // a player's friends or blocks changed (server thread)
 * }</pre>
 * Answers never wait (see {@link FriendProvider}); a provider that throws is skipped, logged once. Server thread.
 */
public final class Friends {
    /** Two players: friends, or {@code a} blocking {@code b}. */
    public record Link(UUID a, UUID b) {}

    /** What an import took: friendships, blocks, and what was left out (a list full, a player unknown). */
    public record ImportResult(boolean ok, int friendships, int blocks, int skipped, String message) {}

    private record Entry(ResourceLocation id, FriendProvider provider) {}

    private static volatile Entry provider;
    private static final List<Consumer<UUID>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean warned;

    private Friends() {}

    /** Registers the friend list (one per server: a later registration replaces an earlier one). At mod construction. */
    public static void register(ResourceLocation id, FriendProvider p) {
        if (id == null || p == null) return;
        Entry before = provider;
        provider = new Entry(id, p);
        if (before != null && !before.id.equals(id)) Camafy.LOGGER.warn("[Camafy] friends: {} replaces {} as the friend list", id, before.id);
    }

    /** Whether a mod keeps the friend list on this server. */
    public static boolean available() {
        return provider != null;
    }

    /** The provider's id ({@code camasocial:friends}), or null. */
    @Nullable
    public static ResourceLocation providerId() {
        Entry e = provider;
        return e == null ? null : e.id;
    }

    public static boolean areFriends(UUID a, UUID b) {
        Entry e = provider;
        if (e == null || a == null || b == null || a.equals(b)) return false;
        try {
            return e.provider.areFriends(a, b);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return false;
        }
    }

    public static boolean isBlocked(UUID owner, UUID other) {
        Entry e = provider;
        if (e == null || owner == null || other == null || owner.equals(other)) return false;
        try {
            return e.provider.isBlocked(owner, other);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return false;
        }
    }

    public static Collection<UUID> friendsOf(UUID owner) {
        Entry e = provider;
        if (e == null || owner == null) return List.of();
        try {
            Collection<UUID> c = e.provider.friendsOf(owner);
            return c == null ? List.of() : c;
        } catch (RuntimeException ex) {
            fail(e, ex);
            return List.of();
        }
    }

    /** Hands friendships and blocks kept elsewhere to the provider ({@link FriendProvider#importFriends}). Never completes exceptionally. */
    public static CompletableFuture<ImportResult> importFriends(String source, List<Link> friendships, List<Link> blocks, Map<UUID, String> names) {
        Entry e = provider;
        if (e == null) return CompletableFuture.completedFuture(new ImportResult(false, 0, 0, 0, "no friend list is registered"));
        try {
            CompletableFuture<ImportResult> f = e.provider.importFriends(source, friendships, blocks, names);
            if (f == null) return CompletableFuture.completedFuture(new ImportResult(false, 0, 0, 0, "the friend list gave no answer"));
            return f.handle((r, ex) -> ex != null ? new ImportResult(false, 0, 0, 0, "the import failed: " + ex)
                    : r == null ? new ImportResult(false, 0, 0, 0, "the friend list gave no answer") : r);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(new ImportResult(false, 0, 0, 0, "the import failed: " + ex));
        }
    }

    /** Hears that a player's friends or blocks changed (on the server thread). */
    public static void listen(Consumer<UUID> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    /** For the provider: {@code player}'s friends or blocks changed, here or on another server. Any thread. */
    public static void changed(UUID player) {
        if (player == null || LISTENERS.isEmpty()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        Runnable tell = () -> {
            for (Consumer<UUID> l : LISTENERS) {
                try {
                    l.accept(player);
                } catch (RuntimeException ex) {
                    Camafy.LOGGER.warn("[Camafy] friends: a listener failed: {}", ex.toString());
                }
            }
        };
        if (server != null && !server.isSameThread()) server.execute(tell);
        else tell.run();
    }

    private static void fail(Entry e, RuntimeException ex) {
        if (warned) return;
        warned = true;
        Camafy.LOGGER.warn("[Camafy] friends: {} failed and is skipped (logged once): {}", e.id, ex.toString());
    }
}
