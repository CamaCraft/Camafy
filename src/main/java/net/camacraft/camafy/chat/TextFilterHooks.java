package net.camacraft.camafy.chat;

import net.camacraft.camafy.patch.Patches;

import java.util.ArrayList;
import java.util.List;

/**
 * Where {@link TextFilters} judges the text players put on things beyond chat (patch {@code text_filters}, 0.1.138): sign
 * lines and book pages (the lines vanilla sends through the player's text filter), an anvil's item name (name tags
 * above all), a Waystones waystone's name, and an Open Parties and Claims player config text (the party's name, its
 * claims' names). A blocked text becomes empty where the thing can be left unnamed (an anvil, a sign line, a book page)
 * and a row of asterisks where it can't (a name); masked words stay masked.
 */
public final class TextFilterHooks {
    public static final String PATCH = "text_filters";

    private TextFilterHooks() {}

    private static boolean active() {
        return TextFilters.available() && Patches.isOn(PATCH);
    }

    /** The text, or "" when the filter blocks it. */
    public static String orEmpty(String s) {
        if (s == null || s.isEmpty() || !active()) return s;
        TextFilters.Verdict v = TextFilters.check(s);
        return v.blocked() ? "" : v.text();
    }

    /** The text, or asterisks the same length when the filter blocks it. */
    public static String orStars(String s) {
        if (s == null || s.isEmpty() || !active()) return s;
        TextFilters.Verdict v = TextFilters.check(s);
        return v.blocked() ? "*".repeat(s.length()) : v.text();
    }

    public static List<String> lines(List<String> in) {
        if (in == null || in.isEmpty() || !active()) return in;
        List<String> out = new ArrayList<>(in.size());
        for (String s : in) out.add(orEmpty(s));
        return out;
    }
}
