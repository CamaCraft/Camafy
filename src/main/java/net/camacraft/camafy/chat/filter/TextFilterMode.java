package net.camacraft.camafy.chat.filter;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * How a player wants listed words shown to them (0.1.143): censored (asterisks), swapped for the milder word the
 * filter file gives (asterisks where it gives none), or shown as typed. The server's filter keeps the lists and each
 * player's choice; the client rewrites the text where it is drawn ({@code client.textfilter.ClientTextFilter}).
 */
public enum TextFilterMode {
    CENSOR("censor", "Censor"),
    SWAP("swap", "Swap"),
    SHOW("show", "Show");

    private final String id;
    private final String label;

    TextFilterMode(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** The word in commands and files: {@code censor}, {@code swap}, {@code show}. */
    public String id() {
        return id;
    }

    /** The word a menu shows. */
    public String label() {
        return label;
    }

    /** The mode a word names (any case), or null. */
    @Nullable
    public static TextFilterMode byId(@Nullable String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase(Locale.ROOT);
        for (TextFilterMode m : values()) if (m.id.equals(t)) return m;
        return null;
    }
}
