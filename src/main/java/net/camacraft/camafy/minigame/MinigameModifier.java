package net.camacraft.camafy.minigame;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Set;

/**
 * A match modifier a provider adds to the host's pool (Game Start calls them components: MKW's
 * No Items, Turbo Start and Item Frenzy). The host sells, activates and removes it; this only says
 * what it does.
 *
 * <p>A modifier can be switched on in any hosted game, not only its provider's, so {@code session}
 * is the live minigame session of the game it is running in, or null when that game isn't a
 * Camafy minigame. Where a modifier can't apply it should do nothing rather than invent an
 * equivalent; where it would be pointless, its provider should refuse it instead
 * ({@link MinigameProvider#refuseModifier}).
 *
 * <p>One instance serves every game at once, so any state it keeps must be per game or reset in
 * {@link #remove}.
 */
public interface MinigameModifier {
    /** Unique across the host's whole pool, so prefixed with the mod's namespace ({@code mkw_no_items}). */
    String id();

    String name();

    String description();

    /** Modifier ids that can't run alongside this one. */
    default Set<String> conflicts() {
        return Set.of();
    }

    /**
     * A participant starts the match; hosts may call it again when a player respawns. Hosts apply
     * modifiers while setting the match up, which can be before {@link MinigameProvider#begin}
     * (Game Start does exactly that), so {@code session} can still be null here even in the
     * provider's own game, and anything {@code begin} hands out (a kart) may not exist yet. An
     * effect that needs the game running belongs in {@link #tick}.
     */
    default void apply(MinigameSession session, ServerPlayer player) {}

    /** Undoes {@link #apply}: the match ended, the player left, or the modifier was removed. */
    default void remove(MinigameSession session, ServerPlayer player) {}

    /** Every server tick while the match runs, with the participants who are online. */
    default void tick(MinigameSession session, List<ServerPlayer> players) {}
}
