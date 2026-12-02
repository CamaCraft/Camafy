package net.camacraft.camafy.screen;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rich text for server screens (0.1.139): what a text given as a string says when its screen or element has
 * {@code "markdown": true} ({@link ScreenDef}). It is turned into a text component once, where the screen is read on
 * the server, so a client draws (and a chest menu shows) the finished component and nothing is parsed per frame.
 *
 * <ul>
 *   <li>Colours: the {@code &} and {@code §} codes ({@code &6}, {@code &l}, {@code &r}), a hex colour as a code
 *   ({@code &#FF8800}), and colour tags that end where they are closed: {@code <#FF8800>text</#FF8800>} or
 *   {@code </>}, {@code <gold>text</gold>}, {@code <color:#FF8800>...</color>} (every name of the game's colours).</li>
 *   <li>Markdown: {@code **bold**}, {@code *italic*} or {@code _italic_} (not inside a word), {@code __underline__},
 *   {@code ~~strikethrough~~}, {@code `code`} (shown as it is, in grey), {@code [a link](https://...)} (opens with
 *   the game's confirmation, the address shown on hover), headings {@code # }, {@code ## }, {@code ### } at a line's
 *   start, bullets {@code - }, {@code * } or {@code + } (two spaces deeper per level), numbered lines {@code 1. },
 *   quotes {@code > }, a rule {@code ---}, and line breaks. A backslash shows the next sign as it is ({@code \*}).</li>
 * </ul>
 * An emphasis sign with no partner later on its line is shown as it is. Colour codes run on across lines, as in chat;
 * markdown ends at each line's end.
 *
 * @since 0.1.139
 */
public final class ScreenText {
    /** The longest text read; the rest is cut off. */
    public static final int MAX_LENGTH = 32_768;
    private static final String ESCAPABLE = "\\*_~`[]()<>#&§-+.!|";
    private static final TextColor LINK = TextColor.fromRgb(0x7FC8FF);
    private static final TextColor CODE = TextColor.fromRgb(0xB8BCC8);
    private static final TextColor MUTED = TextColor.fromLegacyFormat(ChatFormatting.GRAY);
    private static final Style H1 = Style.EMPTY.withBold(true).withUnderlined(true);
    private static final Style H2 = Style.EMPTY.withBold(true);
    private static final Style H3 = Style.EMPTY.withBold(true).withItalic(true);
    private static final Style QUOTE = Style.EMPTY.withColor(MUTED).withItalic(true);
    private static final String RULE = "────────────────────";

    private ScreenText() {}

    /** The text as a component: an empty text holding one part per run of the same style (never a bare string). */
    public static MutableComponent parse(@Nullable String markup) {
        MutableComponent root = Component.empty();
        if (markup == null || markup.isEmpty()) return root;
        String s = markup.length() > MAX_LENGTH ? markup.substring(0, MAX_LENGTH) : markup;
        s = s.replace("\r\n", "\n").replace('\r', '\n');
        Inline in = new Inline(root);
        int start = 0;
        boolean first = true;
        while (true) {
            int end = s.indexOf('\n', start);
            String line = end < 0 ? s.substring(start) : s.substring(start, end);
            if (!first) in.newline();
            first = false;
            block(in, line);
            if (end < 0) break;
            start = end + 1;
        }
        in.flush();
        return root;
    }

    // ------------------------------------------------------------------ lines

    private static void block(Inline in, String line) {
        int ind = 0;
        while (ind < line.length() && line.charAt(ind) == ' ') ind++;
        String t = line.substring(ind);
        int level = ind / 2;
        int hashes = 0;
        while (hashes < t.length() && hashes < 3 && t.charAt(hashes) == '#') hashes++;
        if (hashes > 0 && t.length() > hashes + 1 && t.charAt(hashes) == ' ') {
            in.base(hashes == 1 ? H1 : hashes == 2 ? H2 : H3);
            in.text(t, hashes + 1);
            return;
        }
        if (isRule(t)) {
            in.base(Style.EMPTY.withColor(MUTED));
            in.literal(RULE);
            return;
        }
        if (t.length() >= 2 && "-*+".indexOf(t.charAt(0)) >= 0 && t.charAt(1) == ' ') {
            in.literal("  ".repeat(level) + (level == 0 ? "• " : "◦ "));
            in.text(t, 2);
            return;
        }
        int digits = 0;
        while (digits < t.length() && digits < 3 && Character.isDigit(t.charAt(digits))) digits++;
        if (digits > 0 && t.length() > digits + 1 && (t.charAt(digits) == '.' || t.charAt(digits) == ')') && t.charAt(digits + 1) == ' ') {
            in.literal("  ".repeat(level) + t.substring(0, digits) + ". ");
            in.text(t, digits + 2);
            return;
        }
        if (t.equals(">") || t.startsWith("> ")) {
            in.base(QUOTE);
            in.literal("┃ ");
            in.text(t, Math.min(t.length(), 2));
            return;
        }
        in.text(line, 0);
    }

    private static boolean isRule(String t) {
        if (t.length() < 3) return false;
        char c = t.charAt(0);
        if (c != '-' && c != '*' && c != '_') return false;
        for (int i = 1; i < t.length(); i++) if (t.charAt(i) != c) return false;
        return true;
    }

    // ------------------------------------------------------------------ within a line

    private static final class Inline {
        private final MutableComponent root;
        private final StringBuilder buf = new StringBuilder();
        /** The colour of the colour codes and tags; null: the text's own (the element's colour on the client). */
        @Nullable
        private TextColor colour;
        /** The colours to go back to as colour tags close. */
        private final List<TextColor> saved = new ArrayList<>();
        private boolean lBold, lItalic, lUnder, lStrike, lObf;
        private boolean mBold, mItalic, mUnder, mStrike, code;
        @Nullable
        private Style base;
        @Nullable
        private String link;
        private int linkEnd = -1, linkResume = -1;

        Inline(MutableComponent root) {
            this.root = root;
        }

        void flush() {
            if (buf.length() == 0) return;
            root.append(Component.literal(buf.toString()).withStyle(style()));
            buf.setLength(0);
        }

        private Style style() {
            Style st = base == null ? Style.EMPTY : base;
            if (code) st = st.withColor(CODE);
            else if (colour != null) st = st.withColor(colour);
            else if (link != null && st.getColor() == null) st = st.withColor(LINK);
            if (lBold || mBold) st = st.withBold(true);
            if (lItalic || mItalic) st = st.withItalic(true);
            if (lUnder || mUnder || link != null) st = st.withUnderlined(true);
            if (lStrike || mStrike) st = st.withStrikethrough(true);
            if (lObf) st = st.withObfuscated(true);
            if (link != null) {
                st = st.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, link))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(link).withStyle(ChatFormatting.GRAY)));
            }
            return st;
        }

        /** A new line: markdown and the line's own look end; colour codes run on. */
        void newline() {
            flush();
            base = null;
            mBold = mItalic = mUnder = mStrike = code = false;
            link = null;
            buf.append('\n');
        }

        void base(Style s) {
            flush();
            base = s;
        }

        void literal(String s) {
            buf.append(s);
        }

        void text(String t, int from) {
            int n = t.length();
            int i = from;
            while (i < n) {
                if (link != null && i == linkEnd) {
                    flush();
                    link = null;
                    i = linkResume;
                    continue;
                }
                char c = t.charAt(i);
                if (c == '\\' && i + 1 < n && ESCAPABLE.indexOf(t.charAt(i + 1)) >= 0) {
                    buf.append(t.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if ((c == '&' || c == '§') && i + 1 < n) {
                    int used = legacy(t, i);
                    if (used > 0) {
                        i += used;
                        continue;
                    }
                    if (c == '§') {   // the game drops an unknown code with its letter
                        i += 2;
                        continue;
                    }
                }
                if (c == '<') {
                    int used = tag(t, i);
                    if (used > 0) {
                        i += used;
                        continue;
                    }
                }
                if (c == '`') {
                    int close = t.indexOf('`', i + 1);
                    if (close > i + 1) {
                        flush();
                        code = true;
                        buf.append(t, i + 1, close);
                        flush();
                        code = false;
                        i = close + 1;
                        continue;
                    }
                }
                if (c == '[' && link == null) {
                    int used = link(t, i);
                    if (used > 0) {
                        i += used;
                        continue;
                    }
                }
                if (c == '*' || c == '_' || c == '~') {
                    int used = emphasis(t, i);
                    if (used > 0) {
                        i += used;
                        continue;
                    }
                }
                buf.append(c);
                i++;
            }
            if (link != null) {
                flush();
                link = null;
            }
            flush();
        }

        // ---- colour codes and tags

        private int legacy(String t, int i) {
            int n = t.length();
            char k = Character.toLowerCase(t.charAt(i + 1));
            if (k == '#') {
                if (i + 8 > n) return 0;
                Integer rgb = hex(t, i + 2);
                if (rgb == null) return 0;
                flush();
                colour = TextColor.fromRgb(rgb);
                lBold = lItalic = lUnder = lStrike = lObf = false;
                return 8;
            }
            ChatFormatting f = ChatFormatting.getByCode(k);
            if (f == null) return 0;
            flush();
            if (f == ChatFormatting.RESET) {
                colour = null;
                saved.clear();
                lBold = lItalic = lUnder = lStrike = lObf = false;
            } else if (f.isColor()) {
                colour = TextColor.fromLegacyFormat(f);
                lBold = lItalic = lUnder = lStrike = lObf = false;
            } else {
                switch (f) {
                    case BOLD -> lBold = true;
                    case ITALIC -> lItalic = true;
                    case UNDERLINE -> lUnder = true;
                    case STRIKETHROUGH -> lStrike = true;
                    case OBFUSCATED -> lObf = true;
                    default -> {
                    }
                }
            }
            return 2;
        }

        private int tag(String t, int i) {
            int close = t.indexOf('>', i + 1);
            if (close < 0 || close - i > 48) return 0;
            String name = t.substring(i + 1, close).trim().toLowerCase(Locale.ROOT);
            if (name.startsWith("/")) {
                String what = name.substring(1).trim();
                if (!(what.isEmpty() || what.equals("color") || what.equals("colour") || colourOf(what) != null)) return 0;
                if (saved.isEmpty()) return 0;
                flush();
                colour = saved.remove(saved.size() - 1);
                return close - i + 1;
            }
            if (name.startsWith("color:") || name.startsWith("colour:")) name = name.substring(name.indexOf(':') + 1).trim();
            TextColor tc = colourOf(name);
            if (tc == null) return 0;
            flush();
            saved.add(colour);
            colour = tc;
            return close - i + 1;
        }

        // ---- links and emphasis

        private int link(String t, int i) {
            int close = -1;
            for (int j = i + 1; j < t.length(); j++) {
                char c = t.charAt(j);
                if (c == '\\') {
                    j++;
                    continue;
                }
                if (c == ']') {
                    close = j;
                    break;
                }
            }
            if (close < 0 || close + 1 >= t.length() || t.charAt(close + 1) != '(') return 0;
            int paren = t.indexOf(')', close + 2);
            if (paren < 0) return 0;
            String url = t.substring(close + 2, paren).trim();
            String lower = url.toLowerCase(Locale.ROOT);
            if (url.length() > 512 || !(lower.startsWith("https://") || lower.startsWith("http://")) || url.chars().anyMatch(ch -> ch <= ' ')) return 0;
            flush();
            link = url;
            linkEnd = close;
            linkResume = paren + 1;
            return 1;
        }

        private int emphasis(String t, int i) {
            int n = t.length();
            char c = t.charAt(i);
            boolean twice = i + 1 < n && t.charAt(i + 1) == c;
            if (c == '~') return twice ? toggle(t, i, "~~", 3) : 0;
            if (twice) return toggle(t, i, c == '*' ? "**" : "__", c == '*' ? 0 : 2);
            return toggle(t, i, String.valueOf(c), 1);
        }

        /** 0 bold, 1 italic, 2 underline, 3 strikethrough. */
        private boolean isOn(int kind) {
            return switch (kind) {
                case 0 -> mBold;
                case 1 -> mItalic;
                case 2 -> mUnder;
                default -> mStrike;
            };
        }

        private void set(int kind, boolean on) {
            flush();
            switch (kind) {
                case 0 -> mBold = on;
                case 1 -> mItalic = on;
                case 2 -> mUnder = on;
                default -> mStrike = on;
            }
        }

        private int toggle(String t, int i, String delim, int kind) {
            int n = t.length(), len = delim.length();
            boolean word = delim.charAt(0) == '_';   // _ never opens or closes inside a word
            if (isOn(kind)) {
                boolean afterText = i > 0 && !Character.isWhitespace(t.charAt(i - 1));
                boolean wordAfter = word && i + len < n && Character.isLetterOrDigit(t.charAt(i + len));
                if (!afterText || wordAfter) return 0;
                set(kind, false);
                return len;
            }
            if (i + len >= n || Character.isWhitespace(t.charAt(i + len))) return 0;
            if (word && i > 0 && Character.isLetterOrDigit(t.charAt(i - 1))) return 0;
            if (!closerAfter(t, i + len, delim, word)) return 0;
            set(kind, true);
            return len;
        }

        private static boolean closerAfter(String t, int from, String delim, boolean word) {
            int j = t.indexOf(delim, from + 1);
            while (j >= 0) {
                boolean afterText = !Character.isWhitespace(t.charAt(j - 1));
                boolean wordAfter = word && j + delim.length() < t.length() && Character.isLetterOrDigit(t.charAt(j + delim.length()));
                // a lone * or _ is not the half of a doubled one
                boolean doubled = delim.length() == 1 && j + 1 < t.length() && t.charAt(j + 1) == delim.charAt(0);
                if (afterText && !wordAfter && !doubled) return true;
                j = t.indexOf(delim, j + (doubled ? 2 : 1));
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ colours

    @Nullable
    private static Integer hex(String t, int from) {
        if (from + 6 > t.length()) return null;
        int v = 0;
        for (int i = from; i < from + 6; i++) {
            int d = Character.digit(t.charAt(i), 16);
            if (d < 0) return null;
            v = v * 16 + d;
        }
        return v;
    }

    /** A colour tag's colour: {@code #rrggbb} or one of the game's colour names; null for anything else. */
    @Nullable
    static TextColor colourOf(String name) {
        if (name.startsWith("#") && name.length() == 7) {
            Integer rgb = hex(name, 1);
            return rgb == null ? null : TextColor.fromRgb(rgb);
        }
        ChatFormatting f = ChatFormatting.getByName(name);
        return f != null && f.isColor() ? TextColor.fromLegacyFormat(f) : null;
    }

    /**
     * The markup a field holds, when it holds markup: a string, or a text component of nothing but a string
     * (Game Start's coloured literals, {@code {"text": "§7..."}}); null for anything else (component JSON with styles
     * or parts, which is kept as it is, and what this class wrote, which is never a bare string).
     */
    @Nullable
    static String markupOf(@Nullable com.google.gson.JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) return e.getAsString();
        if (e.isJsonObject()) {
            com.google.gson.JsonObject o = e.getAsJsonObject();
            if (o.size() == 1 && o.get("text") instanceof com.google.gson.JsonPrimitive p && p.isString()) return p.getAsString();
        }
        return null;
    }
}
