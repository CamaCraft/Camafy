package net.camacraft.camafy.minigame;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * How a match was decided: the winners, best first, or none for a draw. {@code reason} is shown to
 * the players ("First across the line").
 */
public record MinigameResult(List<UUID> winners, String reason) {
    public MinigameResult {
        winners = List.copyOf(winners);
        if (reason == null) reason = "";
    }

    public static MinigameResult win(UUID winner, String reason) {
        return new MinigameResult(List.of(winner), reason);
    }

    /** Joint winners, best first (a podium). */
    public static MinigameResult of(Collection<UUID> winners, String reason) {
        return new MinigameResult(List.copyOf(winners), reason);
    }

    public static MinigameResult draw(String reason) {
        return new MinigameResult(List.of(), reason);
    }

    public boolean isDraw() {
        return winners.isEmpty();
    }
}
