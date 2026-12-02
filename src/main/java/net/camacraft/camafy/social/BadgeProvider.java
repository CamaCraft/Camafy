package net.camacraft.camafy.social;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Who keeps the badges (0.1.140): their definitions, who holds which and since when, and how many hold each. One mod
 * registers it with {@link Badges#register} (CamaCraft Social: network-wide on Camafy's shared storage); every other mod
 * asks {@link Badges}. Answers never wait on the server thread: {@link #cached} answers from what is held for players
 * online here, the rest are futures.
 *
 * @since 0.1.140
 */
public interface BadgeProvider {

    /** Every badge this server knows, in the order a profile shows them. An immutable snapshot; any thread. */
    List<Badges.Badge> badges();

    /** What a player holds, read from where the badges are kept (an offline player's too). Never completes exceptionally. */
    CompletableFuture<Badges.Holdings> of(UUID player);

    /** What a player online here holds, as last read; null when it isn't held here (offline, or not read yet). */
    Badges.Holdings cached(UUID player);

    /** Gives a badge ({@code by}: who or what gave it, shown to staff). Never completes exceptionally. */
    CompletableFuture<Badges.Result> give(UUID player, String badge, String by);

    /** Takes a badge back. Never completes exceptionally. */
    CompletableFuture<Badges.Result> take(UUID player, String badge, String by);

    /** How many players hold each badge, and how many have ever joined. May be a moment old. Never completes exceptionally. */
    CompletableFuture<Badges.Stats> stats();

    /** Sets the badge a player shows beside their name (null: none); only a badge they hold. Never completes exceptionally. */
    CompletableFuture<Badges.Result> showcase(UUID player, String badge);

    /**
     * Changes one of a player's counters (purchases, votes, gifts, a minigame level): adds {@code n}, sets it to {@code n},
     * or raises it to at least {@code n}; badges whose rule counts it are given in the same change. Never completes
     * exceptionally. A keeper without counters answers that it has none.
     */
    default CompletableFuture<Badges.Result> count(UUID player, String counter, Badges.Count how, long n, String by) {
        return CompletableFuture.completedFuture(Badges.Result.failed("this badge keeper keeps no counters"));
    }

    /** A player's counter (0 when never counted, -1 when it can't be read). Never completes exceptionally. */
    default CompletableFuture<Long> counter(UUID player, String counter) {
        return CompletableFuture.completedFuture(-1L);
    }
}
