package net.camacraft.camafy.social;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The mod that keeps players' friends and block lists (CamaCraft Social: network-wide, on the shared storage),
 * registered with {@link Friends#register}. Every answer is what this server knows now and never waits: a player
 * online here is known for sure; one who isn't may be known from the storage's cache, or not at all (then: not
 * friends, not blocked). Server thread. Since 0.1.123.
 */
public interface FriendProvider {
    /** Whether {@code a} and {@code b} are friends. */
    boolean areFriends(UUID a, UUID b);

    /** Whether {@code owner} blocks {@code other}: {@code other}'s whispers, friend requests and invites are refused. */
    boolean isBlocked(UUID owner, UUID other);

    /** {@code owner}'s friends, as known now. */
    Collection<UUID> friendsOf(UUID owner);

    /**
     * Takes friendships and blocks kept somewhere else (another mod's old per-server list) into this provider's store,
     * keeping what is there already. Completes (never exceptionally) once it is written, with what was taken.
     *
     * @param source      who hands them over, for the log ({@code gamestart})
     * @param friendships pairs of friends (either order; a pair given twice counts once)
     * @param blocks      {@link Friends.Link#a()} blocks {@link Friends.Link#b()}
     * @param names       the last known names, where known
     */
    default CompletableFuture<Friends.ImportResult> importFriends(String source, List<Friends.Link> friendships, List<Friends.Link> blocks,
                                                                  Map<UUID, String> names) {
        return CompletableFuture.completedFuture(new Friends.ImportResult(false, 0, 0, 0, "this friend list takes no imports"));
    }
}
