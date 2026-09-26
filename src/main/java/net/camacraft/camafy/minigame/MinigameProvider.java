package net.camacraft.camafy.minigame;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A minigame that another mod can host. The provider owns the game itself (MKW: the grid, the
 * starting lights, laps and placings); the host owns everything around it (lobby, countdown, join
 * signs, spectators, rewards). So there is one handover each way: {@link #begin} when the host's
 * match goes live and {@link #end} when it stops.
 *
 * <p>For one match, all on the server thread:
 * <ol>
 *   <li>{@link #begin} once, with the players in place. If it returns a reason, the session never
 *       started and nothing else is called for it.</li>
 *   <li>While it runs: {@link #result} is polled (and asked once more with {@code timeUp} when the
 *       host's time limit expires), and {@link #playerLeft} is called as participants leave.</li>
 *   <li>Then exactly one of: {@link #recordStats} followed by {@link #end} with
 *       {@link EndReason#COMPLETED}, while the players are still present; or {@link #end} with
 *       {@link EndReason#CANCELLED}, by which time some or all of them may already be gone.</li>
 * </ol>
 *
 * <p>{@link #preset}, {@link #placeholders}, {@link #modifiers} and {@link #refuseModifier} may be
 * called at any time, including before any session exists.
 */
public interface MinigameProvider {
    /** Lowercase {@code [a-z0-9_]}. Hosts use it as the game type staff choose (MKW: {@code race}). */
    String id();

    /** Human-readable name for messages and menus. */
    String displayName();

    /** What the host should pre-fill when staff create a game of this type. */
    MinigamePreset preset();

    /**
     * Starts the game for the session's players.
     *
     * @return null once the game is running, or a short reason it could not start, which the
     *         host shows to the players. A provider that fails must clean up before returning: no
     *         {@link #end} follows, because a failed start may have found another session's game
     *         in its way and must not tear that one down.
     */
    String begin(MinigameSession session);

    /** Stops the game and undoes what {@link #begin} set up. Called once per started session. */
    void end(MinigameSession session, EndReason reason);

    /**
     * A participant left while the session was live. They are still in the world when this runs,
     * so the provider can take back whatever it gave them.
     */
    default void playerLeft(MinigameSession session, ServerPlayer player) {}

    /**
     * Whether the game is decided. Polled by the host rather than pushed, because deciding a
     * winner is the provider's rule (MKW waits for the whole field to finish) while ending the
     * match is the host's job.
     *
     * @param timeUp true when the host's time limit has run out: return the best result there is,
     *               since the match ends either way (as a draw if this returns null)
     * @return the result, or null to keep playing
     */
    MinigameResult result(MinigameSession session, boolean timeUp);

    /**
     * Adds this game's stats for its players, just before a completed session ends. Keys are
     * namespaced ({@code mkw.wins}) so they can't collide with the host's broader ones.
     */
    default void recordStats(MinigameSession session, StatSink stats) {}

    /**
     * {@code %key%} values for scoreboards and chat, by key: lowercase, no percent signs, and
     * prefixed with the mod's namespace ({@code mkw_position}), since every provider and the host
     * share one key space.
     */
    default Map<String, Placeholder> placeholders() {
        return Map.of();
    }

    /** Match modifiers this mod adds to the host's pool, usable in every hosted game. */
    default List<MinigameModifier> modifiers() {
        return List.of();
    }

    /**
     * Vetoes a modifier this game can't honestly run (a kart race has no use for one-hit-kill).
     * Hosts ask when a player activates one, before any game of this type has started, because
     * that is the only moment a refusal costs the player nothing: a bought modifier is charged
     * when the match starts. Refusing is kinder than a modifier that silently does nothing.
     *
     * @param modifierId the host's or another provider's modifier id
     * @return null to allow it, or the reason shown to the player
     */
    default String refuseModifier(String modifierId) {
        return null;
    }

    enum EndReason {
        /** The host declared a result; {@link #recordStats} has just run. */
        COMPLETED,
        /** Stopped with no result: by staff, by a reset, by everyone leaving, or by the server stopping. */
        CANCELLED
    }

    @FunctionalInterface
    interface Placeholder {
        /**
         * @param session the live session of this provider in the asking game, or null (no match
         *                running, or a game of another type)
         * @param player  the viewer, or null for game-wide text
         * @return the value, never null. Prefer {@code "-"} to {@code ""} so "Position: -" reads as
         *         "not started" rather than a broken line.
         */
        String value(MinigameSession session, ServerPlayer player);
    }

    @FunctionalInterface
    interface StatSink {
        /** Adds {@code amount} to the player's cumulative {@code key}. */
        void add(UUID player, String key, double amount);
    }
}
