package net.camacraft.camafy.news;

import javax.annotation.Nullable;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * HTML of an RSS or Atom feed turned into the screens' markdown ({@code ScreenText}, 0.1.147): paragraphs, line breaks,
 * headings, bold, italic, underline, strikethrough, inline code, links, pictures (alone on their line), lists, quotes
 * and rules. Scripts, styles and embedded frames are dropped; anything else keeps only its text. Text is escaped, so
 * a {@code *} or an {@code &6} in a post is shown as written. Written for feeds, not for whole web pages.
 */
final class NewsHtml {
    private static final Set<String> SKIP = Set.of("script", "style", "head", "noscript", "iframe", "svg", "template", "object",
            "video", "audio", "canvas", "form", "button", "select", "textarea", "math");
    private static final Set<String> BLOCK = Set.of("p", "div", "section", "article", "header", "footer", "figure", "figcaption",
            "table", "thead", "tbody", "main", "aside", "nav", "details", "summary", "dl", "dt", "dd", "address", "center", "body", "html");
    private static final Map<String, String> ENTITIES = new HashMap<>();

    static {
        String[] e = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ", "ndash", "\u2013", "mdash", "\u2014",
                "hellip", "\u2026", "laquo", "\u00AB", "raquo", "\u00BB", "copy", "\u00A9", "reg", "\u00AE", "trade", "\u2122",
                "lsquo", "\u2018", "rsquo", "\u2019", "ldquo", "\u201C", "rdquo", "\u201D", "bull", "\u2022", "middot", "\u00B7",
                "times", "\u00D7", "euro", "\u20AC", "pound", "\u00A3", "deg", "\u00B0", "shy", "", "zwj", "", "zwnj", "",
                "eacute", "\u00E9", "egrave", "\u00E8", "auml", "\u00E4", "ouml", "\u00F6", "uuml", "\u00FC", "szlig", "\u00DF",
                "rarr", "\u2192", "larr", "\u2190", "hearts", "\u2665", "check", "\u2713"};
        for (int i = 0; i + 1 < e.length; i += 2) ENTITIES.put(e[i], e[i + 1]);
    }

    private NewsHtml() {}

    /** The markdown of a piece of HTML; relative links and pictures are resolved against {@code base}. */
    static String toMarkdown(@Nullable String html, @Nullable URI base) {
        if (html == null || html.isEmpty()) return "";
        Writer w = new Writer(base);
        int i = 0, n = html.length();
        StringBuilder text = new StringBuilder();
        while (i < n) {
            char c = html.charAt(i);
            if (c != '<') {
                text.append(c);
                i++;
                continue;
            }
            if (html.startsWith("<!--", i)) {
                int end = html.indexOf("-->", i + 4);
                i = end < 0 ? n : end + 3;
                continue;
            }
            if (html.startsWith("<![CDATA[", i)) {
                int end = html.indexOf("]]>", i + 9);
                String cdata = html.substring(i + 9, end < 0 ? n : end);
                w.flush(text);
                w.text(cdata, false);
                i = end < 0 ? n : end + 3;
                continue;
            }
            int end = tagEnd(html, i + 1);
            if (end < 0 || i + 1 >= n || !(Character.isLetter(html.charAt(i + 1)) || html.charAt(i + 1) == '/' || html.charAt(i + 1) == '!' || html.charAt(i + 1) == '?')) {
                text.append(c);   // a lone "<" in text
                i++;
                continue;
            }
            String tag = html.substring(i + 1, end);
            i = end + 1;
            if (tag.startsWith("!") || tag.startsWith("?")) continue;
            w.flush(text);
            w.tag(tag);
        }
        w.flush(text);
        return w.finish();
    }

    /** The text of a piece of HTML on one line: tags dropped, entities read, spaces collapsed. */
    static String plain(@Nullable String html) {
        if (html == null) return "";
        String s = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1\\s*>", " ").replaceAll("(?s)<!--.*?-->", " ").replaceAll("<[^>]*>", " ");
        return decode(s).replaceAll("\\s+", " ").trim();
    }

    /** Escapes what the screens' markdown would read as markup: the text is shown as written. */
    static String escape(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ("\\*_~`[]<>&\u00A7".indexOf(c) >= 0) sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    /** Reads character references: {@code &amp;}, {@code &#38;}, {@code &#x26;} and the common names. */
    static String decode(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 10) {
                    String name = s.substring(i + 1, semi);
                    String rep = null;
                    try {
                        if (name.startsWith("#x") || name.startsWith("#X")) rep = new String(Character.toChars(Integer.parseInt(name.substring(2), 16)));
                        else if (name.startsWith("#")) rep = new String(Character.toChars(Integer.parseInt(name.substring(1))));
                        else rep = ENTITIES.get(name);
                    } catch (RuntimeException ignored) {
                        rep = null;
                    }
                    if (rep != null) {
                        sb.append(rep);
                        i = semi + 1;
                        continue;
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static int tagEnd(String html, int from) {
        char quote = 0;
        for (int i = from; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            } else if (c == '<' && i == from) {
                return -1;
            }
        }
        return -1;
    }

    /** A link or a picture's address, absolute, http(s) only, or null. */
    @Nullable
    static String link(@Nullable String href, @Nullable URI base) {
        if (href == null) return null;
        String h = decode(href.trim());
        if (h.isEmpty() || h.startsWith("#")) return null;
        try {
            URI u = base != null ? base.resolve(h.replace(" ", "%20")) : new URI(h.replace(" ", "%20"));
            String s = u.toString();
            String lower = s.toLowerCase(Locale.ROOT);
            if (!(lower.startsWith("https://") || lower.startsWith("http://")) || s.length() > 512) return null;
            return s.replace(")", "%29").replace("(", "%28");
        } catch (RuntimeException | java.net.URISyntaxException e) {
            return null;
        }
    }

    private static final class Writer {
        private final URI base;
        private final StringBuilder out = new StringBuilder();
        private final Deque<int[]> lists = new ArrayDeque<>();   // {ordered, next number}
        private final Deque<String> links = new ArrayDeque<>();  // the open links' addresses ("" for one that is not a link)
        private final Deque<Integer> linkStarts = new ArrayDeque<>();
        private int quote, skip, code;
        private String skipTag = "";
        private boolean pre, lineStart = true, space;
        private final StringBuilder preText = new StringBuilder();

        Writer(@Nullable URI base) {
            this.base = base;
        }

        void flush(StringBuilder text) {
            if (text.length() == 0) return;
            text(decode(text.toString()), true);
            text.setLength(0);
        }

        void text(String s, boolean decoded) {
            if (skip > 0) return;
            if (pre) {
                preText.append(s);
                return;
            }
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (Character.isWhitespace(c) || c == '\u00A0') {
                    if (!lineStart) space = true;
                    continue;
                }
                if (space && !lineStart) out.append(' ');
                space = false;
                boolean first = lineStart;
                prefix();
                if (code > 0) {
                    out.append(c == '`' ? '\'' : c);
                } else {
                    if (first && "#-+>".indexOf(c) >= 0) out.append('\\');
                    if ("\\*_~`[]<>&\u00A7".indexOf(c) >= 0) out.append('\\');
                    out.append(c);
                }
            }
        }

        private void prefix() {
            if (!lineStart) return;
            for (int q = 0; q < quote; q++) out.append("> ");
            lineStart = false;
        }

        private void newline() {
            int len = out.length();
            while (len > 0 && out.charAt(len - 1) == ' ') len--;
            out.setLength(len);
            out.append('\n');
            lineStart = true;
            space = false;
        }

        /** Ends the paragraph: what follows starts after a blank line. */
        private void block() {
            if (out.length() == 0) {
                lineStart = true;
                space = false;
                return;
            }
            if (!lineStart) newline();
            if (out.length() >= 2 && out.charAt(out.length() - 1) == '\n' && out.charAt(out.length() - 2) == '\n') return;
            out.append('\n');
        }

        private void open(String marker) {
            if (skip > 0) return;
            if (space && !lineStart) out.append(' ');
            space = false;
            prefix();
            out.append(marker);
        }

        private void close(String marker) {
            if (skip > 0) return;
            if (!lineStart) out.append(marker);
        }

        void tag(String raw) {
            boolean closing = raw.startsWith("/");
            String body = closing ? raw.substring(1) : raw;
            boolean selfClosing = body.endsWith("/");
            if (selfClosing) body = body.substring(0, body.length() - 1);
            int sp = 0;
            while (sp < body.length() && !Character.isWhitespace(body.charAt(sp))) sp++;
            String name = body.substring(0, sp).toLowerCase(Locale.ROOT);
            int colon = name.indexOf(':');
            if (colon >= 0) name = name.substring(colon + 1);
            Map<String, String> attrs = closing ? Map.of() : attributes(body.substring(sp));
            if (skip > 0) {
                if (name.equals(skipTag)) {
                    if (closing) skip--;
                    else if (!selfClosing) skip++;
                }
                return;
            }
            if (!closing && SKIP.contains(name) && !selfClosing) {
                skip = 1;
                skipTag = name;
                return;
            }
            if (BLOCK.contains(name)) {
                block();
                return;
            }
            switch (name) {
                case "br" -> newline();
                case "hr" -> {
                    block();
                    prefix();
                    out.append("---");
                    block();
                }
                case "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    if (closing) {
                        block();
                    } else {
                        block();
                        prefix();
                        out.append(name.equals("h1") ? "# " : name.equals("h2") ? "## " : "### ");
                    }
                }
                case "strong", "b" -> {
                    if (closing) close("**");
                    else open("**");
                }
                case "em", "i", "cite" -> {
                    if (closing) close("*");
                    else open("*");
                }
                case "u", "ins" -> {
                    if (closing) close("__");
                    else open("__");
                }
                case "s", "del", "strike" -> {
                    if (closing) close("~~");
                    else open("~~");
                }
                case "code", "kbd", "samp", "tt" -> {
                    if (closing) {
                        if (code > 0) {
                            code--;
                            close("`");
                        }
                    } else {
                        open("`");
                        code++;
                    }
                }
                case "pre" -> {
                    if (closing) {
                        pre = false;
                        String[] lines = preText.toString().replace("\r\n", "\n").split("\n", -1);
                        preText.setLength(0);
                        block();
                        for (String l : lines) {
                            if (l.isBlank()) continue;
                            prefix();
                            out.append("  ").append(escape(l.stripTrailing().replace("\t", "    ")));
                            newline();
                        }
                        block();
                    } else {
                        block();
                        pre = true;
                    }
                }
                case "blockquote", "q" -> {
                    if (name.equals("q")) {
                        if (closing) close("\u201D");
                        else open("\u201C");
                        return;
                    }
                    block();
                    quote = Math.max(0, quote + (closing ? -1 : 1));
                }
                case "ul", "ol", "menu" -> {
                    if (closing) {
                        if (!lists.isEmpty()) lists.pop();
                        if (lists.isEmpty()) block();
                        else if (!lineStart) newline();
                    } else {
                        if (lists.isEmpty()) block();
                        else if (!lineStart) newline();
                        int start = 1;
                        try {
                            start = Integer.parseInt(attrs.getOrDefault("start", "1").trim());
                        } catch (NumberFormatException ignored) {
                            start = 1;
                        }
                        lists.push(new int[] {name.equals("ol") ? 1 : 0, start});
                    }
                }
                case "li" -> {
                    if (closing) return;
                    if (!lineStart) newline();
                    prefix();
                    int depth = Math.max(1, lists.size());
                    out.append("  ".repeat(depth - 1));
                    int[] list = lists.peek();
                    if (list != null && list[0] == 1) out.append(list[1]++).append(". ");
                    else out.append("- ");
                }
                case "tr" -> {
                    if (!lineStart) newline();
                }
                case "td", "th" -> {
                    if (!closing && !lineStart) out.append(" \u00B7");
                }
                case "a" -> {
                    if (closing) {
                        if (links.isEmpty()) return;
                        String href = links.pop();
                        int start = linkStarts.pop();
                        if (href.isEmpty()) return;
                        if (out.length() <= start + 1) {
                            out.setLength(start);   // a link with no text: nothing
                            return;
                        }
                        out.append("](").append(href).append(')');
                    } else {
                        String href = link(attrs.get("href"), base);
                        if (href == null) {
                            links.push("");
                            linkStarts.push(out.length());
                            return;
                        }
                        open("[");
                        links.push(href);
                        linkStarts.push(out.length() - 1);
                    }
                }
                case "img" -> {
                    if (closing) return;
                    String src = link(attrs.containsKey("src") ? attrs.get("src") : attrs.get("data-src"), base);
                    if (src == null) return;
                    String alt = attrs.getOrDefault("alt", "").replaceAll("\\s+", " ").trim();
                    String size = "";
                    try {
                        int w = Integer.parseInt(attrs.getOrDefault("width", "0").replace("px", "").trim());
                        int h = Integer.parseInt(attrs.getOrDefault("height", "0").replace("px", "").trim());
                        if (w > 0 && h > 0) size = " \"" + w + "x" + h + "\"";
                    } catch (NumberFormatException ignored) {
                        size = "";
                    }
                    if (!links.isEmpty() && !links.peek().isEmpty()) {
                        // a picture inside a link: the link keeps its text
                        if (!alt.isEmpty()) text(alt, true);
                        return;
                    }
                    block();
                    prefix();
                    out.append("![").append(escape(alt)).append("](").append(src).append(size).append(')');
                    block();
                }
                default -> {
                    // any other tag keeps only its text
                }
            }
        }

        String finish() {
            String s = out.toString().replace("\u00A0", " ");
            s = s.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").strip();
            return s;
        }
    }

    private static Map<String, String> attributes(String s) {
        Map<String, String> out = new HashMap<>();
        int i = 0, n = s.length();
        while (i < n) {
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            int start = i;
            while (i < n && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '=') i++;
            if (i == start) {
                i++;
                continue;
            }
            String name = s.substring(start, i).toLowerCase(Locale.ROOT);
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            String value = "";
            if (i < n && s.charAt(i) == '=') {
                i++;
                while (i < n && Character.isWhitespace(s.charAt(i))) i++;
                if (i < n && (s.charAt(i) == '"' || s.charAt(i) == '\'')) {
                    char q = s.charAt(i++);
                    int end = s.indexOf(q, i);
                    if (end < 0) end = n;
                    value = s.substring(i, end);
                    i = Math.min(n, end + 1);
                } else {
                    int vs = i;
                    while (i < n && !Character.isWhitespace(s.charAt(i))) i++;
                    value = s.substring(vs, i);
                }
            }
            out.putIfAbsent(name, value);
        }
        return out;
    }
}
