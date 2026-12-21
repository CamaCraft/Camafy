package net.camacraft.camafy.minigame;

import org.jetbrains.annotations.Nullable;

/**
 * The match a player is in, as a place others could be brought into (0.1.161, {@link MatchPolicy#room}): its name for
 * people, whether it takes players right now (a lobby or a countdown; a match that lets players in late), how many
 * more it takes, and when it takes nobody, why, in words that follow the name of whoever is in it or stand alone
 * ("Spleef has started", "Spleef is full"). A mod with parties asks before it brings a party to its leader's game
 * ({@link MatchPolicies#roomOf}, {@link MatchPolicies#bring}).
 */
public record MatchRoom(String name, boolean open, int free, @Nullable String closedWhy) {
    public MatchRoom {
        name = name == null || name.isBlank() ? "a game" : name;
        free = Math.max(0, free);
    }

    /** Whether one more player fits right now. */
    public boolean takesOne() {
        return open && free > 0;
    }

    /** Why nobody is taken now ("Spleef is full"), or null while one more fits. */
    @Nullable
    public String why() {
        if (takesOne()) return null;
        if (closedWhy != null && !closedWhy.isBlank()) return closedWhy;
        return open ? name + " is full" : name + " takes no players right now";
    }
}
