package net.camacraft.camafy.client.textfilter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.chat.filter.TextFilterMode;
import net.camacraft.camafy.chat.filter.WordFilter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.LiteralContents;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The text filter on the client (0.1.143): the server's word lists ({@link WordFilter}, sent over
 * {@code camafy:textfilter} by {@code chat.ClientTextFilters}) and the player's own mode ({@link TextFilterMode}),
 * applied where text is drawn. A component is filtered at the component level: its flat text is looked up in a small
 * cache (the text to the words found in it; most texts are clean and cost one lookup), and only a text with a listed
 * word is rebuilt, piece by piece with each piece's style, the word censored (asterisks) or swapped for the milder word.
 * Mixins call in from {@code MutableComponent.getVisualOrderText} (everything drawn as a component: name tags, the tab
 * list, tooltips, titles, screens), {@code Font.split} and {@code Font.width} (wrapped text: signs, books, screens),
 * and {@code ChatComponent.addMessage} (chat lines, once as they arrive); a component remembers its filtered form
 * ({@link FilteredText}) until the lists or the mode change ({@link #generation}). Nothing until a server sends lists,
 * and nothing with the mode {@code show}.
 */
public final class ClientTextFilter {
    private static final List<WordFilter.Hit> CLEAN = List.of();
    private static final int CACHE_SIZE = 1024;

    @Nullable
    private static volatile WordFilter rules;
    private static volatile TextFilterMode mode = TextFilterMode.CENSOR;
    private static volatile int generation;
    private static volatile boolean active;
    private static final Map<String, List<WordFilter.Hit>> CACHE = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<WordFilter.Hit>> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private ClientTextFilter() {}

    public static void init(IEventBus forge) {
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> clear());
    }

    /** The server's lists as a filter file's JSON ("" or unreadable: no lists). */
    public static void acceptRules(@Nullable String json) {
        WordFilter next = null;
        if (json != null && !json.isEmpty()) {
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                List<String> problems = new ArrayList<>();
                next = WordFilter.fromJson(o, problems);
                if (next.size() == 0) next = null;
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] the server's text filter lists can't be read; nothing is filtered: {}", e.toString());
                next = null;
            }
        }
        synchronized (CACHE) {
            rules = next;
            CACHE.clear();
            bump();
        }
        Camafy.LOGGER.info("[Camafy] text filter: {} on this client, mode {}", next == null ? "no lists" : next.size() + " words", mode.id());
    }

    public static void setMode(TextFilterMode m) {
        if (m == null || m == mode) return;
        synchronized (CACHE) {
            mode = m;
            bump();
        }
    }

    public static void clear() {
        synchronized (CACHE) {
            rules = null;
            mode = TextFilterMode.CENSOR;
            CACHE.clear();
            bump();
        }
    }

    private static void bump() {
        generation++;
        active = rules != null && mode != TextFilterMode.SHOW;
    }

    /** Whether anything is filtered right now (lists held and the mode is not show): the mixins' first check. */
    public static boolean active() {
        return active;
    }

    /** Changes with every change of the lists or the mode; a remembered filtered form is good for one generation. */
    public static int generation() {
        return generation;
    }

    public static TextFilterMode mode() {
        return mode;
    }

    /** Whether the client holds lists from the server. */
    public static boolean hasRules() {
        return rules != null;
    }

    // ---- filtering ---------------------------------------------------------------------------------------------------

    /** {@code c} as the player's mode shows it: {@code c} itself when clean (or nothing is filtered), else a rebuilt copy. */
    public static Component filter(Component c) {
        if (!active || c == null) return c;
        String s = flat(c);
        if (s.isEmpty()) return c;
        List<WordFilter.Hit> hits = hits(s);
        if (hits.isEmpty()) return c;
        MutableComponent out = rebuild(c, s, hits, mode);
        if (out instanceof FilteredText f) f.camafy$setShown(generation, out);
        return out;
    }

    /** A component drawn again and again: its filtered form is remembered on it until the lists or the mode change. */
    public static Component shown(MutableComponent c) {
        if (!active) return c;
        if (!(c instanceof FilteredText f)) return filter(c);
        int gen = generation;
        MutableComponent s = f.camafy$shown(gen);
        if (s != null) return s;
        Component out = filter(c);
        s = out instanceof MutableComponent m ? m : c;
        f.camafy$setShown(gen, s);
        return s;
    }

    /** For {@code Font.split} and {@code Font.width}: a component filtered, anything else as it is. */
    public static FormattedText filterText(FormattedText t) {
        if (!active) return t;
        if (t instanceof MutableComponent m) return shown(m);
        if (t instanceof Component c) return filter(c);
        return t;
    }

    /** A plain string as the mode shows it (for tests and for text drawn without a component). */
    public static String filterString(String s) {
        if (!active || s == null || s.isEmpty()) return s;
        List<WordFilter.Hit> hits = hits(s);
        return hits.isEmpty() ? s : replaceIn(s, 0, s.length(), s, hits, mode);
    }

    /** The words found in {@code s}, from the cache or the lists. */
    static List<WordFilter.Hit> hits(String s) {
        List<WordFilter.Hit> h;
        synchronized (CACHE) {
            h = CACHE.get(s);
        }
        if (h != null) return h;
        WordFilter r = rules;
        if (r == null) return CLEAN;
        List<WordFilter.Hit> found = r.check(s).hits();
        h = found.isEmpty() ? CLEAN : found;
        synchronized (CACHE) {
            CACHE.put(s, h);
        }
        return h;
    }

    /** The component's text as one string (a plain literal without a copy). */
    private static String flat(Component c) {
        if (c.getContents() instanceof LiteralContents lc && c.getSiblings().isEmpty()) return lc.text();
        return c.getString();
    }

    /** The component rebuilt piece by piece with each piece's own style, the hits censored or swapped. */
    private static MutableComponent rebuild(Component c, String s, List<WordFilter.Hit> hits, TextFilterMode mode) {
        MutableComponent out = Component.empty();
        int[] offset = {0};
        c.visit((style, text) -> {
            int a = offset[0], b = a + text.length();
            offset[0] = b;
            String piece = b <= s.length() ? replaceIn(text, a, b, s, hits, mode) : text;
            if (!piece.isEmpty()) out.append(Component.literal(piece).setStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /**
     * {@code text}, the piece of {@code s} from {@code a} to {@code b}, with the hits inside it replaced: asterisks per
     * code point (censor, or a word without a milder one), or the milder word, put with the piece the word starts in.
     */
    private static String replaceIn(String text, int a, int b, String s, List<WordFilter.Hit> hits, TextFilterMode mode) {
        StringBuilder r = null;
        int at = a;
        for (WordFilter.Hit h : hits) {
            if (h.end() <= a) continue;
            if (h.start() >= b) break;
            int hs = Math.max(h.start(), a), he = Math.min(h.end(), b);
            if (hs < at) continue;
            if (r == null) r = new StringBuilder(text.length());
            r.append(s, at, hs);
            if (mode == TextFilterMode.SWAP && h.swap() != null) {
                if (h.start() >= a) r.append(h.swap());
            } else {
                r.append(WordFilter.stars(s, hs, he));
            }
            at = he;
        }
        if (r == null) return text;
        r.append(s, at, b);
        return r.toString();
    }
}
