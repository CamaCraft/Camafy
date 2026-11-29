package net.camacraft.camafy.chat;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * The server's text filter for text players choose (0.1.136): one mod keeps the word lists ({@link Provider}: CamaCraft
 * Social's chat filter) and every mod that shows a player's text to others asks here first: a shop's name, a sign, a
 * nickname, a listing's label. Without a provider every text passes.
 * <pre>{@code
 * TextFilters.Verdict v = TextFilters.check(name);
 * if (v.blocked()) refuse("that name isn't allowed");
 * else use(v.text());   // masked words are asterisks
 * }</pre>
 * Answers at once, on any thread; a provider that throws lets the text pass, logged once.
 */
public final class TextFilters {
    /** What the filter made of a text: blocked, or the text with its masked words. */
    public record Verdict(boolean blocked, String text) {
        public boolean changed(String original) {
            return blocked || !text.equals(original);
        }
    }

    /** Judges a text. */
    public interface Provider {
        Verdict check(String text);
    }

    private record Entry(ResourceLocation id, Provider provider) {}

    private static volatile Entry provider;
    private static volatile boolean warned;

    private TextFilters() {}

    /** Registers the filter (one per server: a later registration replaces an earlier one). At mod construction. */
    public static void register(ResourceLocation id, Provider p) {
        if (id == null || p == null) return;
        provider = new Entry(id, p);
    }

    public static boolean available() {
        return provider != null;
    }

    @Nullable
    public static ResourceLocation providerId() {
        Entry e = provider;
        return e == null ? null : e.id;
    }

    /** The text as the filter judges it; passes untouched without a filter. */
    public static Verdict check(String text) {
        String t = text == null ? "" : text;
        Entry e = provider;
        if (e == null || t.isEmpty()) return new Verdict(false, t);
        try {
            Verdict v = e.provider.check(t);
            return v == null ? new Verdict(false, t) : v;
        } catch (RuntimeException ex) {
            if (!warned) {
                warned = true;
                Camafy.LOGGER.warn("[Camafy] text filter: {} failed; texts pass while it fails", e.id, ex);
            }
            return new Verdict(false, t);
        }
    }
}
