package net.camacraft.camafy.chat.filter;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The word filter (0.1.143; CamaCraft Social's chat filter of 0.1.3, moved here so the client can run the same lists):
 * lists of words (and short phrases), each list blocking a text or masking the word. Since 0.1.152 the lists are
 * compiled into a trie of letter runs once, and a text is read in one pass:
 * <ul>
 *   <li>case, accents and look-alike letters of other alphabets (Cyrillic {@code а}, Greek {@code ο}, full-width forms)
 *   are seen through, and invisible characters inside a word (zero-width spaces, soft hyphens, combining marks) are
 *   left out;</li>
 *   <li>digits and symbols for letters ({@code 0 o, 3 e, 4 a, 5 s, 7 t, 8 b, 9 g, @ a, $ s, ! i, + t}; {@code 1} and
 *   {@code |} for an i or an l); a word of digits alone is a number, never a word ({@code 455});</li>
 *   <li>repeated letters ({@code fuuuck}): the text has the same letters in the same order, each at least as many times
 *   in a row as in the listed word, so a doubled letter of the listed word must stay doubled ({@code niger} is not
 *   {@code nigger}, {@code as} is not {@code ass});</li>
 *   <li>a plural {@code s}, {@code z} or {@code es} after a listed word, and a {@code !} or {@code |} at a word's
 *   edge;</li>
 *   <li>letters split apart: words joined only by punctuation or symbols ({@code f.u.c.k}, {@code dumb-ass},
 *   {@code f_u_c_k}) are read together, and so are words of one or two letters split by spaces ({@code f u c k},
 *   {@code fu ck}) when they are all single letters or make four letters or more; an apostrophe always ends a word
 *   ({@code who're} is two words);</li>
 *   <li>compounds: a listed word of four letters or more matches inside a longer word ({@code clusterfuck},
 *   {@code assfucker}), unless an allowed word covers it there ({@code Scunthorpe}, {@code shiitake}); a short word
 *   (three letters or fewer, or one written {@code =word} in the file) matches only as a whole word, or where the
 *   rest of the word is made of listed words ({@code assfucker}, {@code fuckass}), or right beside a listed word found
 *   inside it ({@code assfuckery}): {@code class}, {@code pass}, {@code assassin} and {@code grass} stay clean.</li>
 * </ul>
 * A phrase (words with spaces between) matches its words in a row, and written together as one word. An entry
 * without letters (emoji, symbols: {@code 🍆🍑}) is matched by its code points, anywhere in the text, with spaces and
 * variation selectors between them allowed. A word on the allowed list never matches. A block anywhere blocks the text;
 * otherwise every matched word is replaced by asterisks of its length ({@link Result#text()}). The {@code swaps} table
 * gives a listed word a milder word to show in its place ({@link Hit#swap()}; the client's swap mode). No Minecraft
 * classes: unit tested (in CamaCraft Social). Immutable: one instance per loaded file; a check allocates only for
 * what it finds.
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

    /** {@code 1} or {@code |} in a text: an i or an l. Never in a listed word (there {@code 1} reads as i). */
    private static final int IL = 0x110000;
    /** Words of this many letters or more match inside longer words (unless written {@code =word}). */
    private static final int INSIDE_MIN = 4;
    /** Run lengths above this count as this many in the trie's keys. */
    private static final int MAX_RUN = 15;

    public static final WordFilter EMPTY = new WordFilter(new Node(), new Node(), List.of(), List.of(), 0, new JsonObject());

    /** A listed word or phrase, worked out once. */
    private static final class Entry {
        final String list;
        final Action action;
        final String word;
        @Nullable final String swap;
        /** The words' letter runs ({c, n}): one for a word, several for a phrase. */
        final List<int[][]> parts;
        /** A letterless entry's code points, else null. */
        final int[] codePoints;
        /** Whether it matches inside a longer word. */
        final boolean inside;

        Entry(String list, Action action, String word, @Nullable String swap, List<int[][]> parts, int[] codePoints, boolean inside) {
            this.list = list;
            this.action = action;
            this.word = word;
            this.swap = swap;
            this.parts = parts;
            this.codePoints = codePoints;
            this.inside = inside;
        }
    }

    /** A node of a trie over letter runs: keys are {@code letter << 4 | run length}. */
    private static final class Node {
        private static final Entry[] NONE = new Entry[0];
        int[] keys = new int[0];
        Node[] kids = new Node[0];
        Entry[] ends = NONE;
        boolean allowedEnd;

        Node add(int key) {
            for (int i = 0; i < keys.length; i++) if (keys[i] == key) return kids[i];
            keys = Arrays.copyOf(keys, keys.length + 1);
            kids = Arrays.copyOf(kids, kids.length + 1);
            Node n = new Node();
            keys[keys.length - 1] = key;
            kids[kids.length - 1] = n;
            return n;
        }

        void end(Entry e) {
            Entry[] a = Arrays.copyOf(ends, ends.length + 1);
            a[a.length - 1] = e;
            // a block before a mask where one word is on both
            Arrays.sort(a, (x, y) -> Integer.compare(x.action == Action.BLOCK ? 0 : 1, y.action == Action.BLOCK ? 0 : 1));
            ends = a;
        }
    }

    private final Node words;
    private final Node allowedWords;
    private final List<Entry> phrases;
    private final List<Entry> symbols;
    private final int size;
    private final JsonObject json;

    private WordFilter(Node words, Node allowedWords, List<Entry> phrases, List<Entry> symbols, int size, JsonObject json) {
        this.words = words;
        this.allowedWords = allowedWords;
        this.phrases = phrases;
        this.symbols = symbols;
        this.size = size;
        this.json = json;
    }

    /**
     * A filter of these lists; {@code allowed} words never match; {@code swaps} listed word to its milder word. A word
     * written {@code =word} matches only as a whole word (or beside listed words in a compound), whatever its length.
     */
    public static WordFilter of(List<WordList> lists, @Nullable Collection<String> allowed, @Nullable Map<String, String> swaps) {
        Map<String, String> swapByKey = new HashMap<>();
        if (swaps != null) {
            for (Map.Entry<String, String> e : swaps.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                swapByKey.put(key(e.getKey()), e.getValue());
            }
        }
        Node trie = new Node();
        List<Entry> phrases = new ArrayList<>();
        List<Entry> syms = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int count = 0;
        for (WordList l : lists) {
            if (l == null || l.words() == null) continue;
            Action action = l.action() == null ? Action.MASK : l.action();
            String name = l.name() == null ? "" : l.name();
            for (String raw : l.words()) {
                if (raw == null || raw.isBlank()) continue;
                String w = raw.trim();
                boolean wholeOnly = w.startsWith("=");
                if (wholeOnly) w = w.substring(1).trim();
                if (w.isEmpty()) continue;
                List<int[][]> parts = new ArrayList<>();
                StringBuilder key = new StringBuilder();
                StringBuilder joined = new StringBuilder();
                for (String part : w.split("\\s+")) {
                    String letters = entryLetters(part);
                    if (letters.isEmpty()) continue;
                    parts.add(runs(letters));
                    key.append(letters).append(' ');
                    joined.append(letters);
                }
                if (parts.isEmpty()) {
                    // no letters at all: an emoji or symbol sequence, matched by its code points (digits alone are no entry)
                    int[] cps = symbolCodePoints(w);
                    if (cps.length == 0 || !hasSymbol(cps)) continue;
                    String k = new String(cps, 0, cps.length);
                    if (!seen.add(action + "|cp|" + k)) continue;
                    syms.add(new Entry(name, action, w, swapByKey.get(k), List.of(), cps, false));
                    count++;
                    continue;
                }
                if (!seen.add(action + "|" + key)) continue;
                count++;
                String swap = swapByKey.get(key.toString().trim());
                int letterCount = joined.codePointCount(0, joined.length());
                boolean inside = !wholeOnly && letterCount >= INSIDE_MIN;
                Entry e = new Entry(name, action, w, swap, List.copyOf(parts), null, inside);
                if (parts.size() > 1) {
                    phrases.add(e);
                    // the phrase written as one word ("killyourself", "kill-yourself")
                    if (seen.add(action + "|" + joined + ' ')) insert(trie, runs(joined.toString()), e);
                } else {
                    insert(trie, parts.get(0), e);
                }
            }
        }
        // longest phrases first, so a phrase is found before a shorter one inside it
        phrases.sort((a, b) -> Integer.compare(b.parts.size(), a.parts.size()));
        syms.sort((a, b) -> Integer.compare(b.codePoints.length, a.codePoints.length));
        Node ok = new Node();
        if (allowed != null) {
            for (String a : allowed) {
                if (a == null || a.isBlank()) continue;
                String letters = entryLetters(a.trim().replace(" ", ""));
                if (letters.isEmpty()) continue;
                Node n = ok;
                for (int[] r : runs(letters)) n = n.add(r[0] << 4 | Math.min(r[1], MAX_RUN));
                n.allowedEnd = true;
            }
        }
        JsonObject json = toJson(lists, allowed, swaps);
        return new WordFilter(trie, ok, List.copyOf(phrases), List.copyOf(syms), count, json);
    }

    private static void insert(Node root, int[][] runs, Entry e) {
        Node n = root;
        for (int[] r : runs) n = n.add(r[0] << 4 | Math.min(r[1], MAX_RUN));
        n.end(e);
    }

    /** The key a swap is filed under: the listed word's letters as the filter reads them, or its code points. */
    private static String key(String word) {
        String w = word.trim();
        if (w.startsWith("=")) w = w.substring(1).trim();
        StringBuilder key = new StringBuilder();
        for (String part : w.split("\\s+")) {
            String letters = entryLetters(part);
            if (!letters.isEmpty()) key.append(letters).append(' ');
        }
        if (key.length() > 0) return key.toString().trim();
        int[] cps = symbolCodePoints(w);
        return new String(cps, 0, cps.length);
    }

    /** How many words, phrases and symbol entries it holds. */
    public int size() {
        return size;
    }

    /** The file this filter was read from, as sent to clients: {@code lists}, {@code allowed}, {@code swaps}. */
    public JsonObject toJson() {
        return json.deepCopy();
    }

    // ------------------------------------------------------------------ the check

    public Result check(String text) {
        if (text == null || text.isEmpty() || size == 0) return new Result(text == null ? "" : text, List.of(), false);
        List<Hit> hits = null;
        if (words.keys.length > 0 || !phrases.isEmpty()) {
            List<Tok> toks = tokens(text);
            if (!toks.isEmpty()) {
                boolean[] used = new boolean[toks.size()];
                hits = new ArrayList<>(2);
                if (!phrases.isEmpty()) phraseHits(toks, used, hits);
                if (toks.size() > 1) groupHits(text, toks, used, hits);
                for (int i = 0; i < toks.size(); i++) if (!used[i] && !toks.get(i).numeric) tokenHits(toks.get(i), hits);
            }
        }
        if (!symbols.isEmpty()) {
            if (hits == null) hits = new ArrayList<>(2);
            symbolHits(text, hits);
        }
        if (hits == null || hits.isEmpty()) return new Result(text, List.of(), false);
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

    // ------------------------------------------------------------------ tokens and runs

    /**
     * A word of the text: its letters as read (normalized), where each letter stands in the text, and the stretches
     * of letters without a {@code !} or {@code |} at the edges ({@code bang}) and from the first to the last letter or
     * digit ({@code alnum}).
     */
    private static final class Tok {
        int start, end;
        int[] lt;
        int[] ls, le;
        int n;
        boolean numeric;
        int bangLo, bangHi, alnumLo, alnumHi;

        int startOf(int lo) {
            return ls[lo];
        }

        int endOf(int hi) {
            return le[hi - 1];
        }
    }

    /** Letter runs of some letters: the letter, its count, and the letters each run covers ({@code first}, {@code last} exclusive). */
    private static final class Runs {
        int[] c, n, first, last;
        int size;

        Runs(int cap) {
            c = new int[cap];
            n = new int[cap];
            first = new int[cap];
            last = new int[cap];
        }

        static Runs of(int[] letters, int lo, int hi) {
            Runs r = new Runs(Math.max(1, hi - lo));
            for (int i = lo; i < hi; i++) {
                int l = letters[i];
                if (r.size > 0 && r.c[r.size - 1] == l) {
                    r.n[r.size - 1]++;
                    r.last[r.size - 1] = i + 1;
                } else {
                    r.c[r.size] = l;
                    r.n[r.size] = 1;
                    r.first[r.size] = i;
                    r.last[r.size] = i + 1;
                    r.size++;
                }
            }
            return r;
        }

        /** The run that starts at letter {@code letter}, or -1 (a letter inside a run). A binary search: runs are in order. */
        int startingAt(int letter) {
            int i = Arrays.binarySearch(first, 0, size, letter);
            return i >= 0 ? i : -1;
        }
    }

    /** A listed word found over runs {@code from} to {@code to} (exclusive) of some runs. */
    private record Match(Entry e, int from, int to) {}

    /** Every listed word (or allowed word, with {@code allowed}) that starts at run {@code from}, into {@code out}. */
    private static void walk(Node node, Runs r, int at, int from, List<Match> out, @Nullable List<int[]> allowedOut) {
        if (at >= r.size) return;
        int c = r.c[at], n = r.n[at];
        int[] keys = node.keys;
        for (int k = 0; k < keys.length; k++) {
            int key = keys[k];
            int kc = key & 15;
            if (kc > n) continue;
            int kl = key >>> 4;
            if (kl != c && !(c == IL && (kl == 'i' || kl == 'l'))) continue;
            Node child = node.kids[k];
            if (allowedOut != null) {
                if (child.allowedEnd) allowedOut.add(new int[]{from, at + 1});
            } else {
                for (Entry e : child.ends) out.add(new Match(e, from, at + 1));
            }
            walk(child, r, at + 1, from, out, allowedOut);
        }
    }

    /**
     * Whether runs {@code at} to {@code end} are a plural ending: {@code s} or {@code z}, or {@code es} after an s, x, z
     * or h ({@code asses}, {@code bitches}; {@code spices} is no plural of {@code spic}).
     */
    private static boolean plural(Runs r, int at, int end) {
        if (at < 1) return false;
        if (end - at == 1) return r.c[at] == 's' || r.c[at] == 'z';
        if (end - at == 2) {
            int before = r.c[at - 1];
            return (before == 's' || before == 'x' || before == 'z' || before == 'h')
                    && r.c[at] == 'e' && r.n[at] == 1 && (r.c[at + 1] == 's' || r.c[at + 1] == 'z') && r.n[at + 1] == 1;
        }
        return false;
    }

    /** Whether runs {@code from} to {@code to} read as an allowed word (a plural ending allowed). */
    private boolean allowedSpan(Runs r, int from, int to) {
        if (allowedWords.keys.length == 0) return false;
        List<int[]> found = new ArrayList<>(1);
        walk(allowedWords, r, from, from, null, found);
        for (int[] a : found) if (a[1] == to || plural(r, a[1], to)) return true;
        return false;
    }

    // ------------------------------------------------------------------ one word of the text

    private void tokenHits(Tok t, List<Hit> hits) {
        int[][] variants = {{0, t.n}, {t.bangLo, t.bangHi}, {t.alnumLo, t.alnumHi}};
        Runs[] runs = new Runs[3];
        for (int v = 0; v < 3; v++) {
            int lo = variants[v][0], hi = variants[v][1];
            if (hi <= lo || v > 0 && sameAsEarlier(variants, v)) continue;
            runs[v] = Runs.of(t.lt, lo, hi);
            // an allowed word: nothing in it matches
            if (allowedSpan(runs[v], 0, runs[v].size)) return;
        }
        // the whole word is a listed word (or one with a plural ending)
        for (int v = 0; v < 3; v++) {
            Runs r = runs[v];
            if (r == null) continue;
            Match m = whole(r);
            if (m == null) continue;
            int s = v == 0 ? t.start : t.startOf(variants[v][0]);
            int e = v == 0 ? t.end : t.endOf(variants[v][1]);
            hits.add(hit(m.e(), s, e));
            return;
        }
        Runs full = runs[0];
        if (full == null) return;
        List<Match> all = new ArrayList<>();
        for (int i = 0; i < full.size; i++) walk(words, full, i, i, all, null);
        if (all.isEmpty()) return;
        // a word made of listed words: "assfucker", "fuckass"
        for (int v = 0; v < 3; v++) {
            Runs r = runs[v];
            if (r == null) continue;
            List<Match> ms = v == 0 ? all : null;
            if (ms == null) {
                ms = new ArrayList<>();
                for (int i = 0; i < r.size; i++) walk(words, r, i, i, ms, null);
            }
            List<Match> pieces = decompose(r, ms);
            if (pieces == null) continue;
            int lo = variants[v][0];
            for (int k = 0; k < pieces.size(); k++) {
                Match p = pieces.get(k);
                int s = t.startOf(r.first[p.from()]);
                int last = k == pieces.size() - 1 ? r.size : p.to();
                int e = t.endOf(r.last[last - 1]);
                if (v == 0 && k == 0) s = Math.min(s, t.startOf(lo));
                hits.add(hit(p.e(), s, e));
            }
            return;
        }
        // listed words inside a longer word, where no allowed word covers them
        List<Match> inside = new ArrayList<>();
        for (Match m : all) if (m.e().inside) inside.add(m);
        if (inside.isEmpty()) return;
        // how far an allowed word reaches from each run (the furthest end of one starting there or before)
        int[] coverEnd = null;
        if (allowedWords.keys.length > 0) {
            List<int[]> covered = new ArrayList<>();
            for (int i = 0; i < full.size; i++) walk(allowedWords, full, i, i, null, covered);
            if (!covered.isEmpty()) {
                coverEnd = new int[full.size];
                Arrays.fill(coverEnd, -1);
                for (int[] a : covered) coverEnd[a[0]] = Math.max(coverEnd[a[0]], a[1]);
                for (int i = 1; i < coverEnd.length; i++) coverEnd[i] = Math.max(coverEnd[i], coverEnd[i - 1]);
            }
        }
        inside.sort((a, b) -> a.from() != b.from() ? Integer.compare(a.from(), b.from()) : Integer.compare(b.to() - b.from(), a.to() - a.from()));
        List<Match> chosen = new ArrayList<>();
        boolean[] taken = new boolean[full.size];
        boolean[] startsAt = new boolean[full.size + 1], endsAt = new boolean[full.size + 1];
        int at = 0;
        for (Match m : inside) {
            if (m.from() < at || coverEnd != null && coverEnd[m.from()] >= m.to()) continue;
            chosen.add(m);
            at = m.to();
            startsAt[m.from()] = true;
            endsAt[m.to()] = true;
            for (int i = m.from(); i < m.to(); i++) taken[i] = true;
        }
        if (chosen.isEmpty()) return;
        // a short word at the word's edge right beside one found inside: "assfuckery"
        for (Match m : all) {
            if (m.e().inside) continue;
            boolean beside = m.from() == 0 && startsAt[m.to()] || m.to() == full.size && endsAt[m.from()];
            if (!beside || anyTaken(taken, m)) continue;
            chosen.add(m);
            for (int i = m.from(); i < m.to(); i++) taken[i] = true;
        }
        for (Match m : chosen) hits.add(hit(m.e(), t.startOf(full.first[m.from()]), t.endOf(full.last[m.to() - 1])));
    }

    private static boolean sameAsEarlier(int[][] variants, int v) {
        for (int k = 0; k < v; k++) if (variants[k][0] == variants[v][0] && variants[k][1] == variants[v][1]) return true;
        return false;
    }

    /** Whether a run of {@code m} is taken already (as many runs as the listed word has: short). */
    private static boolean anyTaken(boolean[] taken, Match m) {
        for (int i = m.from(); i < m.to(); i++) if (taken[i]) return true;
        return false;
    }

    /** A listed word over all the runs, or over all but a plural ending; the longest, a block first. */
    @Nullable
    private Match whole(Runs r) {
        List<Match> ms = new ArrayList<>(2);
        walk(words, r, 0, 0, ms, null);
        Match best = null;
        for (Match m : ms) {
            if (m.to() != r.size && !plural(r, m.to(), r.size)) continue;
            if (best == null || m.to() > best.to() || m.to() == best.to() && m.e().action == Action.BLOCK && best.e().action != Action.BLOCK) best = m;
        }
        return best;
    }

    /**
     * The runs covered end to end by two or more listed words (a plural ending after the last allowed), with the fewest
     * pieces; null when they can't be.
     */
    @Nullable
    private static List<Match> decompose(Runs r, List<Match> ms) {
        int n = r.size;
        int[] best = new int[n + 1];
        Match[] prev = new Match[n + 1];
        Arrays.fill(best, Integer.MAX_VALUE);
        best[0] = 0;
        // matches come grouped by where they start, in order (walked from each run in turn): one pass
        for (Match m : ms) {
            int i = m.from();
            if (best[i] == Integer.MAX_VALUE) continue;
            int b = best[i] + 1;
            if (b < best[m.to()] || b == best[m.to()] && m.e().action == Action.BLOCK) {
                best[m.to()] = b;
                prev[m.to()] = m;
            }
        }
        int end = -1;
        if (best[n] != Integer.MAX_VALUE) end = n;
        else {
            for (int e = n - 1; e >= Math.max(1, n - 2); e--) if (best[e] != Integer.MAX_VALUE && plural(r, e, n)) {
                end = e;
                break;
            }
        }
        if (end < 0 || best[end] < 2) return null;
        List<Match> out = new ArrayList<>(best[end]);
        for (int at = end; at > 0; at = prev[at].from()) out.add(prev[at]);
        java.util.Collections.reverse(out);
        return out;
    }

    private static Hit hit(Entry e, int start, int end) {
        return new Hit(e.list, e.action, e.word, start, end, e.swap);
    }

    // ------------------------------------------------------------------ words split apart

    /**
     * What stands between two words: punctuation or symbols, whitespace, an apostrophe, asterisks alone, or whitespace
     * with a comma, colon, question mark or the like (the end of a clause: {@code Sh, it's fine}).
     */
    private static final byte PUNCT = 0, SPACE = 1, HARD = 2, STAR = 3, CLAUSE = 4;

    /**
     * Words read together: words joined only by punctuation or symbols ({@code f.u.c.k}, {@code dumb-ass}), and words
     * of one or two letters split by spaces too ({@code f u c k}, {@code fu ck}). A listed word must start at the start
     * of one and end at the end of a later one.
     */
    private void groupHits(String text, List<Tok> toks, boolean[] used, List<Hit> hits) {
        int count = toks.size();
        byte[] gap = new byte[count];
        for (int i = 0; i + 1 < count; i++) gap[i] = gapKind(text, toks.get(i).end, toks.get(i + 1).start);
        for (int pass = 0; pass < 2; pass++) {
            boolean shortOnly = pass == 1;
            int i = 0;
            while (i < count) {
                if (!eligible(toks, used, i, shortOnly)) {
                    i++;
                    continue;
                }
                int j = i;
                while (j + 1 < count && joins(toks, gap[j], j, shortOnly) && eligible(toks, used, j + 1, shortOnly)) j++;
                if (j > i) joined(toks, i, j, used, hits, shortOnly);
                i = j + 1;
            }
        }
    }

    /**
     * Whether words {@code j} and {@code j + 1} are read together across their gap. Asterisks alone join single letters
     * only ({@code f*u*c*k}): a word censored by its writer ({@code f*ck}, {@code sh*t}) is left as written.
     */
    private static boolean joins(List<Tok> toks, byte gap, int j, boolean shortOnly) {
        if (gap == HARD || gap == CLAUSE) return false;
        if (gap == STAR) return shortOnly || letters(toks.get(j)) == 1 && letters(toks.get(j + 1)) == 1;
        return shortOnly || gap == PUNCT;
    }

    private static int letters(Tok t) {
        return t.bangHi - t.bangLo;
    }

    private static boolean eligible(List<Tok> toks, boolean[] used, int i, boolean shortOnly) {
        Tok t = toks.get(i);
        int n = t.bangHi - t.bangLo;
        return !used[i] && !t.numeric && n > 0 && (!shortOnly || n <= 2);
    }

    /** What stands between two words: an apostrophe (never joined), whitespace, asterisks alone, or punctuation and symbols. */
    private static byte gapKind(String text, int from, int to) {
        byte kind = PUNCT;
        boolean stars = to > from, clause = false;
        for (int i = from; i < to; ) {
            int cp = text.codePointAt(i);
            if (cp == '\'' || cp == '’' || cp == '‘' || cp == '`' || cp == '´' || cp == 'ʼ') return HARD;
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) kind = SPACE;
            if (cp == ',' || cp == ';' || cp == ':' || cp == '?' || cp == '"' || cp == '(' || cp == ')') clause = true;
            if (cp != '*') stars = false;
            i += Character.charCount(cp);
        }
        if (stars) return STAR;
        return kind == SPACE && clause ? CLAUSE : kind;
    }

    private void joined(List<Tok> toks, int a, int b, boolean[] used, List<Hit> hits, boolean shortOnly) {
        int total = 0;
        for (int t = a; t <= b; t++) total += toks.get(t).bangHi - toks.get(t).bangLo;
        int[] letters = new int[total];
        int[] tokStart = new int[b - a + 1], tokEnd = new int[b - a + 1];
        int at = 0;
        for (int t = a; t <= b; t++) {
            Tok k = toks.get(t);
            tokStart[t - a] = at;
            for (int i = k.bangLo; i < k.bangHi; i++) letters[at++] = k.lt[i];
            tokEnd[t - a] = at;
        }
        // the word that ends at each letter (words here have a letter at least, so each end is one word's)
        int[] endsWord = new int[total + 1];
        Arrays.fill(endsWord, -1);
        for (int u = a; u <= b; u++) endsWord[tokEnd[u - a]] = u;
        Runs r = Runs.of(letters, 0, total);
        int t = a;
        while (t < b) {
            if (used[t]) {
                t++;
                continue;
            }
            int run = r.startingAt(tokStart[t - a]);
            int bestEnd = -1;
            Match best = null;
            if (run >= 0) {
                List<Match> ms = new ArrayList<>();
                walk(words, r, run, run, ms, null);
                for (Match m : ms) {
                    // where it ends (and where it ends with a plural ending after it), as a word's end
                    int[] ends = {m.to(), m.to() + 1, m.to() + 2};
                    for (int k = 0; k < 3; k++) {
                        int endRun = ends[k];
                        if (endRun > r.size || k > 0 && !plural(r, m.to(), endRun)) continue;
                        int endLetter = r.last[endRun - 1];
                        int te = endsWord[endLetter];
                        if (te <= t || te <= bestEnd && !(te == bestEnd && m.e().action == Action.BLOCK && best != null && best.e().action != Action.BLOCK)) continue;
                        if (!accept(toks, t, te, used, shortOnly) || allowedSpan(r, run, endRun)) continue;
                        bestEnd = te;
                        best = m;
                    }
                }
            }
            if (best == null) {
                t++;
                continue;
            }
            Tok first = toks.get(t), last = toks.get(bestEnd);
            hits.add(hit(best.e(), first.startOf(first.bangLo), last.endOf(last.bangHi)));
            for (int u = t; u <= bestEnd; u++) used[u] = true;
            t = bestEnd + 1;
        }
    }

    /**
     * Spaced words: all single letters, or four letters or more together of which not every one is a common short
     * word ({@code go ok} stays two words, {@code fu ck} is one). None taken already.
     */
    private static boolean accept(List<Tok> toks, int from, int to, boolean[] used, boolean shortOnly) {
        boolean singles = true, common = true;
        int letters = 0;
        for (int u = from; u <= to; u++) {
            if (used[u]) return false;
            Tok t = toks.get(u);
            int n = t.bangHi - t.bangLo;
            letters += n;
            if (n != 1) singles = false;
            if (common && !COMMON_SHORT.contains(plain(t.lt, t.bangLo, t.bangHi))) common = false;
        }
        return !shortOnly || singles || letters >= 4 && !common;
    }

    /** Letters as a string ({@code 1} as i). */
    private static String plain(int[] letters, int lo, int hi) {
        StringBuilder b = new StringBuilder(hi - lo);
        for (int i = lo; i < hi; i++) b.appendCodePoint(letters[i] == IL ? 'i' : letters[i]);
        return b.toString();
    }

    /** Common words of one or two letters: spaced apart, they are words, not a word's letters. */
    private static final Set<String> COMMON_SHORT = Set.of("a", "i", "o", "u", "am", "an", "as", "at", "be", "by", "do", "go", "he",
            "hi", "if", "in", "is", "it", "me", "my", "no", "of", "oh", "ok", "on", "or", "so", "to", "up", "us", "we", "ya", "ye", "yo",
            "ur", "ah", "eh", "um", "uh", "ha", "lo", "id", "ty", "gg", "ez", "ow", "ox", "pm", "tv", "ad");

    // ------------------------------------------------------------------ phrases

    private void phraseHits(List<Tok> toks, boolean[] used, List<Hit> hits) {
        for (int i = 0; i < toks.size(); i++) {
            if (used[i]) continue;
            for (Entry e : phrases) {
                int n = e.parts.size();
                if (i + n > toks.size()) continue;
                boolean all = true;
                for (int k = 0; k < n && all; k++) {
                    Tok t = toks.get(i + k);
                    if (used[i + k] || t.numeric) {
                        all = false;
                        break;
                    }
                    all = wholePart(t, e.parts.get(k), k == n - 1);
                }
                if (!all) continue;
                Tok first = toks.get(i), last = toks.get(i + n - 1);
                hits.add(hit(e, first.startOf(first.bangLo < first.bangHi ? first.bangLo : 0), last.endOf(last.bangHi > last.bangLo ? last.bangHi : last.n)));
                for (int k = 0; k < n; k++) used[i + k] = true;
                break;
            }
        }
    }

    /** Whether a word of the text reads as one word of a phrase (the last may have a plural ending). */
    private static boolean wholePart(Tok t, int[][] part, boolean last) {
        int lo = t.bangLo, hi = t.bangHi;
        if (hi <= lo) return false;
        Runs r = Runs.of(t.lt, lo, hi);
        if (r.size < part.length) return false;
        for (int k = 0; k < part.length; k++) {
            int c = r.c[k];
            boolean same = c == part[k][0] || c == IL && (part[k][0] == 'i' || part[k][0] == 'l');
            if (!same || r.n[k] < Math.min(part[k][1], MAX_RUN)) return false;
        }
        return r.size == part.length || last && plural(r, part.length, r.size);
    }

    // ------------------------------------------------------------------ symbols

    /** Symbol entries (emoji) anywhere in the text: their code points in a row, spaces and variation selectors between allowed. */
    private void symbolHits(String text, List<Hit> hits) {
        int len = text.length();
        int i = 0;
        while (i < len) {
            int cp = text.codePointAt(i);
            boolean found = false;
            if (!Character.isWhitespace(cp) && !isJoiner(cp)) {
                for (Entry e : symbols) {
                    int end = symbolMatchEnd(text, i, e.codePoints);
                    if (end < 0) continue;
                    hits.add(new Hit(e.list, e.action, e.word, i, end, e.swap));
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

    // ------------------------------------------------------------------ reading the text

    /** The text's words: runs of letters, digits, invisible marks and the symbols that stand for letters. */
    private static List<Tok> tokens(String text) {
        List<Tok> out = new ArrayList<>();
        int len = text.length();
        int i = 0;
        int[] lt = new int[16], ls = new int[16], le = new int[16];
        boolean[] soft = new boolean[16], alnum = new boolean[16];
        while (i < len) {
            int cp = text.codePointAt(i);
            if (!tokenChar(cp)) {
                i += Character.charCount(cp);
                continue;
            }
            int start = i;
            int n = 0;
            boolean letter = false, symbol = false;
            while (i < len) {
                cp = text.codePointAt(i);
                if (!tokenChar(cp)) break;
                int w = Character.charCount(cp);
                int[] mapped = letters(cp);
                if (Character.isLetter(cp)) letter = true;
                else if (!Character.isDigit(cp) && LEET.containsKey(cp)) symbol = true;
                for (int m : mapped) {
                    if (n == lt.length) {
                        int cap = n * 2;
                        lt = Arrays.copyOf(lt, cap);
                        ls = Arrays.copyOf(ls, cap);
                        le = Arrays.copyOf(le, cap);
                        soft = Arrays.copyOf(soft, cap);
                        alnum = Arrays.copyOf(alnum, cap);
                    }
                    lt[n] = m;
                    ls[n] = i;
                    le[n] = i + w;
                    soft[n] = cp == '!' || cp == '|';
                    alnum[n] = Character.isLetterOrDigit(cp);
                    n++;
                }
                i += w;
            }
            Tok t = new Tok();
            t.start = start;
            t.end = i;
            t.n = n;
            t.lt = Arrays.copyOf(lt, n);
            t.ls = Arrays.copyOf(ls, n);
            t.le = Arrays.copyOf(le, n);
            t.numeric = !letter && !symbol;
            int lo = 0, hi = n;
            while (lo < hi && soft[lo]) lo++;
            while (hi > lo && soft[hi - 1]) hi--;
            t.bangLo = lo;
            t.bangHi = hi;
            lo = 0;
            hi = n;
            while (lo < hi && !alnum[lo]) lo++;
            while (hi > lo && !alnum[hi - 1]) hi--;
            t.alnumLo = lo;
            t.alnumHi = hi;
            out.add(t);
        }
        return out;
    }

    private static boolean tokenChar(int cp) {
        if (Character.isLetterOrDigit(cp)) return true;
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.FORMAT || LEET.containsKey(cp);
    }

    private static final int[] NO_LETTERS = new int[0];
    private static final int[] IL_LETTER = {IL};
    /** Letters of characters past ASCII, worked out once each (a text rarely holds many different ones). */
    private static final Map<Integer, int[]> FOLDED = new ConcurrentHashMap<>();

    /** The letters a character of a text reads as: none for a digit that stands for none or an invisible mark. */
    private static int[] letters(int cp) {
        if (cp == '1' || cp == '|') return IL_LETTER;
        if (cp < 128) {
            if (cp >= 'a' && cp <= 'z') return ASCII[cp - 'a'];
            if (cp >= 'A' && cp <= 'Z') return ASCII[cp - 'A'];
            String leet = LEET.get(cp);
            return leet != null ? ASCII[leet.charAt(0) - 'a'] : NO_LETTERS;
        }
        int[] f = FOLDED.get(cp);
        if (f != null) return f;
        String s = fold(cp);
        int[] out = s.codePoints().filter(Character::isLetter).toArray();
        if (out.length == 1 && out[0] < 128 && out[0] >= 'a' && out[0] <= 'z') out = ASCII[out[0] - 'a'];
        if (FOLDED.size() < 8192) FOLDED.put(cp, out);
        return out;
    }

    private static final int[][] ASCII = new int[26][];

    /** A character as the filter reads it: lower case, no accents, look-alikes and stand-ins taken for their letters. */
    private static String fold(int cp) {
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

    /** The letters of a listed or allowed word as the filter reads them ({@code 1} as i). */
    private static String entryLetters(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().forEach(cp -> {
            for (int c : fold(cp).codePoints().toArray()) if (Character.isLetter(c)) b.appendCodePoint(c);
        });
        return b.toString();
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

    private static final Map<Integer, String> LEET = new HashMap<>();
    private static final Map<Integer, String> LOOKALIKE = new HashMap<>();

    static {
        for (int i = 0; i < 26; i++) ASCII[i] = new int[]{'a' + i};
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
