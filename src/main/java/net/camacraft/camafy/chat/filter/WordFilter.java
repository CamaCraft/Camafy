package net.camacraft.camafy.chat.filter;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The word filter (0.1.143; CamaCraft Social's chat filter of 0.1.3, moved here so the client can run the same lists):
 * lists of words (and short phrases), each list blocking a text or masking the word. A word matches a whole word of the
 * text only, never a part of a longer word ("Scunthorpe", "snigger", "Niger" pass), with the usual ways round a filter
 * undone first:
 * <ul>
 *   <li>case, accents and look-alike letters of other alphabets (Cyrillic {@code а}, Greek {@code ο}, full-width forms);</li>
 *   <li>digits and symbols for letters ({@code 0 o, 1 i, 3 e, 4 a, 5 s, 7 t, 8 b, 9 g, @ a, $ s, ! i, | i, + t});</li>
 *   <li>repeated letters ({@code fuuuck}): a word matches when the text's word has the same letters in the same order,
 *   each at least as many times in a row as in the listed word, so a doubled letter of the listed word must stay doubled
 *   ({@code niger} is not {@code nigger});</li>
 *   <li>letters spaced or dotted apart ({@code f u c k}, {@code f.u.c.k}): three or more single letters in a row are read
 *   together as well;</li>
 *   <li>a plural {@code s} or {@code z} after a listed word.</li>
 * </ul>
 * An entry without letters (emoji, symbols: {@code 🍆🍑}) is matched by its code points, anywhere in the text, with
 * spaces and variation selectors between them allowed. A word on the allowed list never matches. A block anywhere blocks
 * the text; otherwise every matched word is replaced by asterisks of its length ({@link Result#text()}). The {@code
 * swaps} table gives a listed word a milder word to show in its place ({@link Hit#swap()}; the client's swap mode). No
 * Minecraft classes: unit tested (in CamaCraft Social). Immutable: one instance per loaded file.
 */
public final class WordFilter {
    public enum Action { BLOCK, MASK }

    /** One list of the file: its name, what it does, its words (a phrase is words with spaces between). */
    public record WordList(String name, Action action, List<String> words) {}

    /**
     * A word found: the list it is on, what that list does, the listed word, where it stands in the text (char indices)
     * and the milder word to show for it, or null when the file gives none.
     */
    public record Hit(String list, Action action, String word, int start, int end, @Nullable String swap) {}

    /** What the filter made of a text: the text to show (masked), the words found, whether it is refused. */
    public record Result(String text, List<Hit> hits, boolean blocked) {
        public boolean clean() {
            return hits.isEmpty();
        }
    }

    public static final WordFilter EMPTY = new WordFilter(List.of(), List.of(), Set.of(), new JsonObject());

    /** A listed word or phrase, worked out once: its words' letter runs, or (letterless) its code points. */
    private record Entry(String list, Action action, String word, List<int[][]> parts, int[] codePoints, @Nullable String swap) {}

    private final List<Entry> entries;
    private final List<Entry> symbols;
    private final Set<String> allowed;
    private final JsonObject json;

    private WordFilter(List<Entry> entries, List<Entry> symbols, Set<String> allowed, JsonObject json) {
        this.entries = entries;
        this.symbols = symbols;
        this.allowed = allowed;
        this.json = json;
    }

    /** A filter of these lists; {@code allowed} words never match; {@code swaps} listed word to its milder word. */
    public static WordFilter of(List<WordList> lists, @Nullable Collection<String> allowed, @Nullable Map<String, String> swaps) {
        Map<String, String> swapByKey = new HashMap<>();
        if (swaps != null) {
            for (Map.Entry<String, String> e : swaps.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                swapByKey.put(key(e.getKey()), e.getValue());
            }
        }
        List<Entry> out = new ArrayList<>();
        List<Entry> syms = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WordList l : lists) {
            if (l == null || l.words() == null) continue;
            Action action = l.action() == null ? Action.MASK : l.action();
            String name = l.name() == null ? "" : l.name();
            for (String w : l.words()) {
                if (w == null || w.isBlank()) continue;
                List<int[][]> parts = new ArrayList<>();
                StringBuilder key = new StringBuilder();
                for (String part : normalize(w).trim().split("\\s+")) {
                    String letters = lettersOnly(part);
                    if (letters.isEmpty()) continue;
                    parts.add(runs(letters));
                    key.append(letters).append(' ');
                }
                if (parts.isEmpty()) {
                    // no letters at all: an emoji or symbol sequence, matched by its code points (digits alone are no entry)
                    int[] cps = symbolCodePoints(w);
                    if (cps.length == 0 || !hasSymbol(cps)) continue;
                    String k = new String(cps, 0, cps.length);
                    if (!seen.add(action + "|cp|" + k)) continue;
                    syms.add(new Entry(name, action, w.trim(), List.of(), cps, swapByKey.get(k)));
                    continue;
                }
                if (!seen.add(action + "|" + key)) continue;
                out.add(new Entry(name, action, w.trim(), parts, null, swapByKey.get(key.toString().trim())));
            }
        }
        // phrases first (longest), so "kill yourself" is found before a list word inside it
        out.sort((a, b) -> Integer.compare(b.parts().size(), a.parts().size()));
        syms.sort((a, b) -> Integer.compare(b.codePoints().length, a.codePoints().length));
        Set<String> ok = new HashSet<>();
        if (allowed != null) for (String a : allowed) if (a != null && !a.isBlank()) ok.add(lettersOnly(normalize(a.trim())));
        JsonObject json = toJson(lists, allowed, swaps);
        return new WordFilter(List.copyOf(out), List.copyOf(syms), Set.copyOf(ok), json);
    }

    /** The key a swap is filed under: the listed word's letters as the filter reads them, or its code points. */
    private static String key(String word) {
        StringBuilder key = new StringBuilder();
        for (String part : normalize(word).trim().split("\\s+")) {
            String letters = lettersOnly(part);
            if (!letters.isEmpty()) key.append(letters).append(' ');
        }
        if (key.length() > 0) return key.toString().trim();
        int[] cps = symbolCodePoints(word);
        return new String(cps, 0, cps.length);
    }

    /** How many words, phrases and symbol entries it holds. */
    public int size() {
        return entries.size() + symbols.size();
    }

    /** The file this filter was read from, as sent to clients: {@code lists}, {@code allowed}, {@code swaps}. */
    public JsonObject toJson() {
        return json.deepCopy();
    }

    // ------------------------------------------------------------------ the check

    /** A token of the text: its letters as read (normalized) and where it stands in the original text. */
    private record Token(String letters, String trimmed, int start, int end, int trimmedStart, int trimmedEnd,
                         int[][] runs, int[][] trimmedRuns) {}

    public Result check(String text) {
        if (text == null || text.isEmpty() || (entries.isEmpty() && symbols.isEmpty())) return new Result(text == null ? "" : text, List.of(), false);
        List<Hit> hits = new ArrayList<>();
        if (!entries.isEmpty()) {
            List<Token> tokens = tokens(text);
            boolean[] used = new boolean[tokens.size()];
            // words and phrases over the text's own words
            for (int i = 0; i < tokens.size(); i++) {
                if (used[i]) continue;
                for (Entry e : entries) {
                    int n = e.parts().size();
                    if (i + n > tokens.size()) continue;
                    Boolean trimmedForm = null;
                    boolean all = true;
                    for (int k = 0; k < n && all; k++) {
                        Token t = tokens.get(i + k);
                        if (used[i + k]) {
                            all = false;
                            break;
                        }
                        boolean last = k == n - 1;
                        int form = matchForm(t, e.parts().get(k), last);
                        if (form == 0) all = false;
                        else if (k == 0 || last) trimmedForm = trimmedForm == null ? form == 2 : trimmedForm || form == 2;
                    }
                    if (!all) continue;
                    Token first = tokens.get(i), lastT = tokens.get(i + n - 1);
                    boolean trim = Boolean.TRUE.equals(trimmedForm);
                    int start = trim ? first.trimmedStart() : first.start();
                    int end = trim ? lastT.trimmedEnd() : lastT.end();
                    hits.add(new Hit(e.list(), e.action(), e.word(), start, end, e.swap()));
                    for (int k = 0; k < n; k++) used[i + k] = true;
                    break;
                }
            }
            // letters spaced apart: runs of three or more one-letter words, read together
            int i = 0;
            while (i < tokens.size()) {
                if (used[i] || tokens.get(i).letters().length() != 1) {
                    i++;
                    continue;
                }
                int j = i;
                while (j < tokens.size() && !used[j] && tokens.get(j).letters().length() == 1) j++;
                if (j - i >= 3) spaced(tokens, i, j, used, hits);
                i = j;
            }
        }
        if (!symbols.isEmpty()) symbolHits(text, hits);
        if (hits.isEmpty()) return new Result(text, List.of(), false);
        hits.sort((a, b) -> Integer.compare(a.start(), b.start()));
        boolean blocked = false;
        for (Hit h : hits) if (h.action() == Action.BLOCK) blocked = true;
        return new Result(mask(text, hits), List.copyOf(hits), blocked);
    }

    /** The text with every hit's characters (but spaces) turned into asterisks, one per code point. */
    public static String mask(String text, List<Hit> hits) {
        StringBuilder out = new StringBuilder(text.length());
        int at = 0;
        for (Hit h : hits) {
            if (h.start() < at) continue; // overlapping (never from one check): the first wins
            out.append(text, at, h.start());
            out.append(stars(text, h.start(), Math.min(h.end(), text.length())));
            at = Math.min(h.end(), text.length());
        }
        out.append(text, at, text.length());
        return out.toString();
    }

    /** Asterisks for {@code text[from, to)}: one per code point, whitespace kept. */
    public static String stars(String text, int from, int to) {
        StringBuilder b = new StringBuilder(to - from);
        int i = from;
        while (i < to) {
            int cp = text.codePointAt(i);
            b.append(Character.isWhitespace(cp) ? new String(Character.toChars(cp)) : "*");
            i += Character.charCount(cp);
        }
        return b.toString();
    }

    /** One-letter words {@code from} to {@code to} (exclusive): the longest stretch that reads as a listed word. */
    private void spaced(List<Token> tokens, int from, int to, boolean[] used, List<Hit> hits) {
        for (int a = from; a < to; a++) {
            if (used[a]) continue;
            for (int b = to; b - a >= 3; b--) {
                StringBuilder s = new StringBuilder();
                for (int k = a; k < b; k++) s.append(tokens.get(k).letters());
                String joined = s.toString();
                if (allowed.contains(joined)) continue;
                int[][] r = runs(joined);
                for (Entry e : entries) {
                    if (e.parts().size() != 1 || !matches(r, e.parts().get(0), true)) continue;
                    hits.add(new Hit(e.list(), e.action(), e.word(), tokens.get(a).start(), tokens.get(b - 1).end(), e.swap()));
                    for (int k = a; k < b; k++) used[k] = true;
                    a = b - 1;
                    b = 0;
                    break;
                }
            }
        }
    }

    /** Symbol entries (emoji) anywhere in the text: their code points in a row, spaces and variation selectors between allowed. */
    private void symbolHits(String text, List<Hit> hits) {
        int len = text.length();
        int i = 0;
        while (i < len) {
            int cp = text.codePointAt(i);
            boolean found = false;
            if (!Character.isWhitespace(cp) && !isJoiner(cp)) {
                for (Entry e : symbols) {
                    int end = symbolMatchEnd(text, i, e.codePoints());
                    if (end < 0) continue;
                    hits.add(new Hit(e.list(), e.action(), e.word(), i, end, e.swap()));
                    i = end;
                    found = true;
                    break;
                }
            }
            if (!found) i += Character.charCount(cp);
        }
    }

    /** Where a symbol entry starting at {@code from} ends in the text, or -1 when it does not match there. */
    private static int symbolMatchEnd(String text, int from, int[] cps) {
        int i = from;
        int len = text.length();
        for (int k = 0; k < cps.length; k++) {
            if (k > 0) {
                // spaces and variation selectors between the entry's code points
                while (i < len) {
                    int c = text.codePointAt(i);
                    if (Character.isWhitespace(c) || isJoiner(c)) i += Character.charCount(c);
                    else break;
                }
            }
            if (i >= len) return -1;
            int c = text.codePointAt(i);
            if (c != cps[k]) return -1;
            i += Character.charCount(c);
        }
        // trailing variation selectors belong to the match
        while (i < len && isJoiner(text.codePointAt(i))) i += Character.charCount(text.codePointAt(i));
        return i;
    }

    /** Variation selectors (U+FE0E, U+FE0F): presentation marks that change nothing of what is shown. */
    private static boolean isJoiner(int cp) {
        return cp == 0xFE0E || cp == 0xFE0F;
    }

    /** Whether a letterless entry holds anything but digits and the symbols that stand for letters. */
    private static boolean hasSymbol(int[] cps) {
        for (int cp : cps) if (!tokenChar(cp)) return true;
        return false;
    }

    /** The code points of a letterless entry, without spaces and variation selectors. */
    private static int[] symbolCodePoints(String w) {
        List<Integer> out = new ArrayList<>();
        w.codePoints().forEach(cp -> {
            if (!Character.isWhitespace(cp) && !isJoiner(cp)) out.add(cp);
        });
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** 0: no match; 1: the whole token matches; 2: only with its leading or trailing symbols left off. */
    private int matchForm(Token t, int[][] word, boolean plural) {
        if (!t.letters().isEmpty() && !allowed.contains(t.letters()) && matches(t.runs(), word, plural)) return 1;
        if (!t.trimmed().isEmpty() && !t.trimmed().equals(t.letters()) && !allowed.contains(t.trimmed())
                && matches(t.trimmedRuns(), word, plural)) return 2;
        return 0;
    }

    /**
     * Whether a word's letter runs read as the listed word's: the same letters in the same order, each run at least as
     * long, and (with {@code plural}) one more run of {@code s} or {@code z} at the end.
     */
    static boolean matches(int[][] token, int[][] word, boolean plural) {
        if (token.length == word.length) return sameRuns(token, word, token.length);
        if (plural && token.length == word.length + 1) {
            int c = token[token.length - 1][0];
            return (c == 's' || c == 'z') && sameRuns(token, word, word.length);
        }
        return false;
    }

    private static boolean sameRuns(int[][] token, int[][] word, int n) {
        for (int k = 0; k < n; k++) {
            if (token[k][0] != word[k][0] || token[k][1] < word[k][1]) return false;
        }
        return true;
    }

    /** {@code "fuuck"} to {@code [[f,1],[u,2],[c,1],[k,1]]}. */
    static int[][] runs(String letters) {
        List<int[]> out = new ArrayList<>();
        int i = 0;
        while (i < letters.length()) {
            int c = letters.codePointAt(i);
            int n = 0;
            while (i < letters.length() && letters.codePointAt(i) == c) {
                n++;
                i += Character.charCount(c);
            }
            out.add(new int[]{c, n});
        }
        return out.toArray(new int[0][]);
    }

    // ------------------------------------------------------------------ reading the text

    /** The text's words: runs of letters, digits and the symbols that stand for letters. */
    private static List<Token> tokens(String text) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        int len = text.length();
        while (i < len) {
            int cp = text.codePointAt(i);
            if (!tokenChar(cp)) {
                i += Character.charCount(cp);
                continue;
            }
            int start = i;
            StringBuilder letters = new StringBuilder();
            // the same token without leading and trailing symbols ("fuck!!" read as "fuck", "$hit" as "hit")
            int firstAlnum = -1, lastAlnumEnd = -1;
            while (i < len) {
                cp = text.codePointAt(i);
                if (!tokenChar(cp)) break;
                int w = Character.charCount(cp);
                String mapped = mapChar(cp);
                letters.append(mapped);
                if (Character.isLetterOrDigit(cp)) {
                    if (firstAlnum < 0) firstAlnum = i;
                    lastAlnumEnd = i + w;
                }
                i += w;
            }
            String all = lettersOnly(letters.toString());
            String trimmed = firstAlnum < 0 ? "" : lettersOnly(normalize(text.substring(firstAlnum, lastAlnumEnd)));
            out.add(new Token(all, trimmed, start, i, firstAlnum < 0 ? start : firstAlnum, firstAlnum < 0 ? i : lastAlnumEnd,
                    runs(all), runs(trimmed)));
        }
        return out;
    }

    private static boolean tokenChar(int cp) {
        return Character.isLetterOrDigit(cp) || Character.getType(cp) == Character.NON_SPACING_MARK || LEET.containsKey(cp);
    }

    /** The text as the filter reads it: lower case, no accents, look-alikes and stand-ins taken for their letters. */
    static String normalize(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().forEach(cp -> b.append(mapChar(cp)));
        return b.toString();
    }

    private static String mapChar(int cp) {
        String leet = LEET.get(cp);
        if (leet != null) return leet;
        String folded = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFKD);
        StringBuilder b = new StringBuilder();
        folded.codePoints().forEach(c -> {
            if (Character.getType(c) == Character.NON_SPACING_MARK) return;
            String l = LEET.get(c);
            if (l != null) {
                b.append(l);
                return;
            }
            int lower = Character.toLowerCase(c);
            String look = LOOKALIKE.get(lower);
            b.append(look != null ? look : new String(Character.toChars(lower)));
        });
        return b.toString().toLowerCase(Locale.ROOT);
    }

    /** The letters of a normalized word (digits and symbols that stand for no letter left out). */
    private static String lettersOnly(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().forEach(c -> {
            if (Character.isLetter(c)) b.appendCodePoint(c);
        });
        return b.toString();
    }

    private static final Map<Integer, String> LEET = new HashMap<>();
    private static final Map<Integer, String> LOOKALIKE = new HashMap<>();

    static {
        String[][] leet = {{"0", "o"}, {"1", "i"}, {"3", "e"}, {"4", "a"}, {"5", "s"}, {"7", "t"}, {"8", "b"}, {"9", "g"},
                {"@", "a"}, {"$", "s"}, {"!", "i"}, {"|", "i"}, {"+", "t"}, {"€", "e"}};
        for (String[] p : leet) LEET.put(p[0].codePointAt(0), p[1]);
        // Cyrillic and Greek letters that look like Latin ones
        String[][] look = {{"а", "a"}, {"в", "b"}, {"е", "e"}, {"ё", "e"}, {"к", "k"}, {"м", "m"}, {"н", "h"}, {"о", "o"},
                {"р", "p"}, {"с", "c"}, {"т", "t"}, {"у", "y"}, {"х", "x"}, {"і", "i"}, {"ї", "i"}, {"ј", "j"}, {"ѕ", "s"},
                {"ԁ", "d"}, {"ɡ", "g"}, {"α", "a"}, {"β", "b"}, {"ε", "e"}, {"η", "n"}, {"ι", "i"}, {"κ", "k"}, {"ν", "v"},
                {"ο", "o"}, {"ρ", "p"}, {"τ", "t"}, {"υ", "u"}, {"χ", "x"}, {"γ", "y"}, {"ı", "i"}};
        for (String[] p : look) LOOKALIKE.put(p[0].codePointAt(0), p[1]);
    }

    // ------------------------------------------------------------------ the file

    /**
     * The lists of a filter file: {@code {"lists": [{"name", "action": "block"|"mask", "words": [...]}], "allowed": [...],
     * "swaps": {"word": "milder word"}}}. Problems (an unknown action, a list without words) go to {@code problems}; what
     * can be read is kept.
     */
    public static WordFilter fromJson(JsonObject o, List<String> problems) {
        List<WordList> lists = new ArrayList<>();
        List<String> allowed = new ArrayList<>();
        Map<String, String> swaps = new LinkedHashMap<>();
        if (o == null) return EMPTY;
        if (o.has("lists") && o.get("lists").isJsonArray()) {
            int n = 0;
            for (JsonElement e : o.getAsJsonArray("lists")) {
                n++;
                if (!e.isJsonObject()) {
                    problems.add("list " + n + " is not an object");
                    continue;
                }
                JsonObject l = e.getAsJsonObject();
                String name = l.has("name") && l.get("name").isJsonPrimitive() ? l.get("name").getAsString() : "list " + n;
                String act = l.has("action") && l.get("action").isJsonPrimitive() ? l.get("action").getAsString().trim().toLowerCase(Locale.ROOT) : "mask";
                Action action = switch (act) {
                    case "block" -> Action.BLOCK;
                    case "mask" -> Action.MASK;
                    default -> null;
                };
                if (action == null) {
                    problems.add(name + ": action \"" + act + "\" is neither block nor mask; it is read as mask");
                    action = Action.MASK;
                }
                List<String> words = strings(l.get("words"));
                if (words.isEmpty()) problems.add(name + " has no words");
                lists.add(new WordList(name, action, words));
            }
        } else {
            problems.add("no \"lists\" array");
        }
        allowed.addAll(strings(o.get("allowed")));
        if (o.has("swaps")) {
            if (o.get("swaps").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("swaps").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) swaps.put(e.getKey(), e.getValue().getAsString());
                    else problems.add("swaps: \"" + e.getKey() + "\" is not a word");
                }
            } else {
                problems.add("\"swaps\" is not an object of word: milder word");
            }
        }
        return of(lists, allowed, swaps);
    }

    private static JsonObject toJson(List<WordList> lists, @Nullable Collection<String> allowed, @Nullable Map<String, String> swaps) {
        JsonObject o = new JsonObject();
        JsonArray ls = new JsonArray();
        for (WordList l : lists) {
            if (l == null || l.words() == null) continue;
            JsonObject lo = new JsonObject();
            lo.addProperty("name", l.name() == null ? "" : l.name());
            lo.addProperty("action", (l.action() == null ? Action.MASK : l.action()).name().toLowerCase(Locale.ROOT));
            JsonArray ws = new JsonArray();
            for (String w : l.words()) if (w != null) ws.add(w);
            lo.add("words", ws);
            ls.add(lo);
        }
        o.add("lists", ls);
        JsonArray al = new JsonArray();
        if (allowed != null) for (String a : allowed) if (a != null) al.add(a);
        o.add("allowed", al);
        JsonObject sw = new JsonObject();
        if (swaps != null) for (Map.Entry<String, String> e : swaps.entrySet()) if (e.getKey() != null && e.getValue() != null) sw.addProperty(e.getKey(), e.getValue());
        o.add("swaps", sw);
        return o;
    }

    private static List<String> strings(JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e == null || !e.isJsonArray()) return out;
        for (JsonElement w : (JsonArray) e) if (w.isJsonPrimitive()) out.add(w.getAsString());
        return out;
    }
}
