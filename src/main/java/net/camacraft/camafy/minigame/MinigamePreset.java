package net.camacraft.camafy.minigame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a host should pre-fill when staff create a game of a provider's type. A template, not a
 * rule: staff can change any of it afterwards.
 *
 * <p>The typed fields are things every host has. {@code rules} and {@code settings} carry the
 * rest in the host's own vocabulary (for Game Start, its rule keys and {@code /gs game set} keys);
 * a host ignores keys it doesn't know, so a preset never breaks on a host it wasn't written for.
 * <pre>{@code
 * MinigamePreset.builder().players(2, 12).lives(-1).timeLimitSeconds(600).resetArena(false)
 *         .rules(false, "pvp", "fall_damage", "drowning")
 *         .setting("gamemode", "adventure")
 *         .variable("track", "")
 *         .scoreboard("&fPosition: &a%mkw_position%", "&fLap: &a%mkw_lap%")
 *         .build();
 * }</pre>
 *
 * @param minPlayers       players needed before the host starts a match
 * @param maxPlayers       players allowed in
 * @param teamSize         players per team, or 0 for everyone for themselves
 * @param lives            lives per player, or -1 for never eliminated (the provider owns recovery)
 * @param timeLimitSeconds the backstop that ends a match nobody can finish
 * @param resetArena       false when the arena is scenery the game never changes, so the host can
 *                         skip snapshotting and restoring it
 * @param rules            boolean host rules ({@code pvp}, {@code fall_damage}, ...)
 * @param settings         other host settings, as strings ({@code gamemode=adventure}, ...)
 * @param variables        initial values of the session variables the provider reads through
 *                         {@link MinigameSession#var}; a blank one is for staff to fill in
 * @param scoreboard       sidebar lines while a match runs; may use {@code %placeholders%}
 */
public record MinigamePreset(int minPlayers, int maxPlayers, int teamSize, int lives, int timeLimitSeconds,
                             boolean resetArena, Map<String, Boolean> rules, Map<String, String> settings,
                             Map<String, String> variables, List<String> scoreboard) {
    public MinigamePreset {
        if (minPlayers < 1 || maxPlayers < minPlayers) {
            throw new IllegalArgumentException("Players must be 1 <= min <= max, got " + minPlayers + ".." + maxPlayers);
        }
        if (teamSize < 0) throw new IllegalArgumentException("Team size can't be negative: " + teamSize);
        if (lives == 0 || lives < -1) throw new IllegalArgumentException("Lives must be -1 or at least 1: " + lives);
        // Zero is not "no limit" to a host that counts down: the match would end on its first second.
        if (timeLimitSeconds < 1) throw new IllegalArgumentException("Time limit must be positive: " + timeLimitSeconds);
        rules = frozen(rules);
        settings = frozen(settings);
        variables = frozen(variables);
        scoreboard = List.copyOf(scoreboard);
    }

    public static Builder builder() {
        return new Builder();
    }

    // Keeps insertion order, which hosts preserve when they save a game to a config file.
    private static <V> Map<String, V> frozen(Map<String, V> map) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }

    public static final class Builder {
        private int minPlayers = 2;
        private int maxPlayers = 8;
        private int teamSize;
        private int lives = 1;
        private int timeLimitSeconds = 600;
        private boolean resetArena = true;
        private final Map<String, Boolean> rules = new LinkedHashMap<>();
        private final Map<String, String> settings = new LinkedHashMap<>();
        private final Map<String, String> variables = new LinkedHashMap<>();
        private final List<String> scoreboard = new ArrayList<>();

        private Builder() {}

        public Builder players(int min, int max) {
            this.minPlayers = min;
            this.maxPlayers = max;
            return this;
        }

        /** Players per team, or 0 (the default) for everyone for themselves. */
        public Builder teamSize(int size) {
            this.teamSize = size;
            return this;
        }

        /** Lives per player (default 1), or -1 for never eliminated. */
        public Builder lives(int lives) {
            this.lives = lives;
            return this;
        }

        /** Default 600. */
        public Builder timeLimitSeconds(int seconds) {
            this.timeLimitSeconds = seconds;
            return this;
        }

        /** Default true. */
        public Builder resetArena(boolean reset) {
            this.resetArena = reset;
            return this;
        }

        public Builder rule(String key, boolean value) {
            rules.put(key, value);
            return this;
        }

        /** Sets several rules to one value: {@code rules(false, "pvp", "fall_damage")}. */
        public Builder rules(boolean value, String... keys) {
            for (String key : keys) rules.put(key, value);
            return this;
        }

        public Builder setting(String key, String value) {
            settings.put(key, value);
            return this;
        }

        public Builder variable(String key, String initial) {
            variables.put(key, initial);
            return this;
        }

        public Builder scoreboard(String... lines) {
            Collections.addAll(scoreboard, lines);
            return this;
        }

        public MinigamePreset build() {
            return new MinigamePreset(minPlayers, maxPlayers, teamSize, lives, timeLimitSeconds, resetArena,
                    rules, settings, variables, scoreboard);
        }
    }
}
