package net.camacraft.camafy.news;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

import javax.annotation.Nullable;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a news feed (0.1.147): Camafy's news.json (a JSON Feed 1.1 with a few friendlier names allowed), any JSON Feed,
 * RSS 2.0 (and 1.0) or Atom. Posts come out newest first, pinned ones first, at most {@code maxPosts}; a post of a
 * news.json may name a markdown file for its text ({@code body_url}), which {@link NewsFeed} fetches.
 */
final class NewsParser {
    /** A feed as read: its title and home page (either may be empty), its tabs, its posts. */
    record Feed(String title, String home, List<NewsTab> tabs, List<NewsPost> posts, String format) {
    }

    static final class BadFeed extends Exception {
        BadFeed(String message) {
            super(message);
        }
    }

    static final int MAX_BODY = 30_000;
    static final int MAX_TITLE = 120;
    static final int MAX_SUMMARY = 160;
    private static final String CONTENT_NS = "http://purl.org/rss/1.0/modules/content/";
    private static final String MEDIA_NS = "http://search.yahoo.com/mrss/";
    private static final Pattern LINK = Pattern.compile("(!?)\\[([^\\]]*)]\\(\\s*([^)\\s]+)(\\s+\"([^\"]*)\")?\\s*\\)");
    private static final Pattern AUTOLINK = Pattern.compile("<(https?://[^>\\s]+)>");
    private static final Pattern IMAGE_LINE = Pattern.compile("^\\s*!\\[[^\\]]*]\\([^)]*\\)\\s*$");

    private NewsParser() {}

    static Feed parse(byte[] bytes, @Nullable URI base, int maxPosts) throws BadFeed {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String head = text.stripLeading();
        if (head.isEmpty()) throw new BadFeed("the file is empty");
        Feed feed;
        if (head.charAt(0) == '{') {
            feed = json(head, base);
        } else if (head.charAt(0) == '<') {
            String lower = head.substring(0, Math.min(head.length(), 512)).toLowerCase(Locale.ROOT);
            if (lower.startsWith("<!doctype html") || lower.startsWith("<html") || (lower.contains("<html") && !lower.contains("<rss") && !lower.contains("<feed")))
                throw new BadFeed("a web page, not a feed (JSON, RSS or Atom)");
            feed = xml(bytes, base);
        } else {
            throw new BadFeed("not a feed: a JSON, RSS or Atom file was expected");
        }
        return new Feed(feed.title(), feed.home(), feed.tabs(), order(feed.posts(), maxPosts), feed.format());
    }

    /** Newest first (undated ones last, in the file's order), cut to the newest {@code max}, then pinned ones first. */
    static List<NewsPost> order(List<NewsPost> posts, int max) {
        List<NewsPost> sorted = new ArrayList<>(posts);
        sorted.sort(Comparator.comparing((NewsPost p) -> p.date() == null ? Instant.MIN : p.date()).reversed());
        if (sorted.size() > max) sorted = new ArrayList<>(sorted.subList(0, max));
        List<NewsPost> out = new ArrayList<>(sorted.size());
        for (NewsPost p : sorted) if (p.pinned()) out.add(p);
        for (NewsPost p : sorted) if (!p.pinned()) out.add(p);
        // one post per id: the first wins
        Set<String> seen = new LinkedHashSet<>();
        out.removeIf(p -> !seen.add(p.id()));
        return out;
    }

    // ------------------------------------------------------------------ JSON (news.json, JSON Feed)

    private static Feed json(String text, @Nullable URI base) throws BadFeed {
        JsonObject root;
        try {
            JsonElement e = JsonParser.parseString(text);
            if (!e.isJsonObject()) throw new BadFeed("the JSON is not an object");
            root = e.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new BadFeed("not JSON: " + e.getMessage());
        }
        JsonArray items = root.has("items") && root.get("items").isJsonArray() ? root.getAsJsonArray("items")
                : root.has("posts") && root.get("posts").isJsonArray() ? root.getAsJsonArray("posts") : null;
        if (items == null) throw new BadFeed("the JSON has no \"items\" (or \"posts\") list");
        List<NewsPost> posts = new ArrayList<>();
        int index = 0;
        for (JsonElement el : items) {
            index++;
            if (!el.isJsonObject()) continue;
            NewsPost p = jsonPost(el.getAsJsonObject(), base);
            if (p != null) posts.add(p);
            if (index > 2000) break;
        }
        List<NewsTab> tabs = new ArrayList<>();
        if (root.has("tabs") && root.get("tabs").isJsonArray()) {
            for (JsonElement t : root.getAsJsonArray("tabs")) {
                if (!t.isJsonObject() || tabs.size() >= 8) continue;
                JsonObject o = t.getAsJsonObject();
                String id = NewsPost.tag(str(o, "id"));
                if (id.isEmpty() || tabs.stream().anyMatch(x -> x.id().equals(id))) continue;
                String label = cut(str(o, "label").isBlank() ? id : str(o, "label"), 32);
                tabs.add(new NewsTab(id, label, tags(o.get("tags"), List.of("*")), tags(o.get("exclude"), List.of())));
            }
        }
        String home = NewsHtml.link(first(root, "home_page_url", "home", "website"), base);
        String format = str(root, "version").contains("jsonfeed") ? "JSON Feed" : "news.json";
        return new Feed(cut(str(root, "title"), 64), home == null ? "" : home, tabs.isEmpty() ? NewsTab.DEFAULTS : List.copyOf(tabs), posts, format);
    }

    @Nullable
    private static NewsPost jsonPost(JsonObject o, @Nullable URI base) {
        String url = NewsHtml.link(first(o, "url", "external_url", "link"), base);
        String title = cut(NewsHtml.plain(str(o, "title")), MAX_TITLE);
        Instant date = date(first(o, "date_published", "date", "published", "date_modified"));
        String id = first(o, "id", "guid");
        if (id.isBlank()) id = url != null ? url : title + "|" + (date == null ? "" : date.toString());
        if (id.isBlank() || id.equals("|")) return null;
        String body = first(o, "content_markdown", "markdown", "body", "content_text");
        if (!body.isEmpty()) body = markdown(body, base);
        else if (!str(o, "content_html").isEmpty()) body = NewsHtml.toMarkdown(str(o, "content_html"), base);
        String bodyUrl = NewsHtml.link(first(o, "body_url", "markdown_url", "content_url"), base);
        String summary = first(o, "summary", "description");
        summary = summary.isEmpty() ? summaryOf(body) : cut(NewsHtml.plain(summary), MAX_SUMMARY);
        if (title.isEmpty()) title = summary.isEmpty() ? "Untitled" : cut(summary, MAX_TITLE);
        List<String> tags = tags(o.has("tags") ? o.get("tags") : o.has("tag") ? o.get("tag") : o.get("category"), List.of());
        String image = null;
        int iw = 0, ih = 0;
        JsonElement img = o.has("image") ? o.get("image") : o.has("banner_image") ? o.get("banner_image") : o.get("picture");
        if (img != null && img.isJsonPrimitive()) {
            image = NewsHtml.link(img.getAsString(), base);
        } else if (img != null && img.isJsonObject()) {
            JsonObject io = img.getAsJsonObject();
            image = NewsHtml.link(str(io, "url"), base);
            iw = intOf(io, "width");
            ih = intOf(io, "height");
        }
        boolean pinned = o.has("pinned") && o.get("pinned").isJsonPrimitive() && o.get("pinned").getAsBoolean();
        return new NewsPost(cut(id, 512), NewsPost.keyOf(id), title, date, tags, summary, body, image, iw, ih, url, bodyUrl, pinned);
    }

    // ------------------------------------------------------------------ RSS and Atom

    private static Feed xml(byte[] bytes, @Nullable URI base) throws BadFeed {
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            feature(f, XMLConstants.FEATURE_SECURE_PROCESSING, true);
            feature(f, "http://xml.org/sax/features/external-general-entities", false);
            feature(f, "http://xml.org/sax/features/external-parameter-entities", false);
            feature(f, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            try {
                f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            } catch (IllegalArgumentException ignored) {
                // a parser without these attributes
            }
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException e) {
                }

                @Override
                public void error(SAXParseException e) throws SAXParseException {
                    throw e;
                }

                @Override
                public void fatalError(SAXParseException e) throws SAXParseException {
                    throw e;
                }
            });
            b.setEntityResolver((publicId, systemId) -> new InputSource(new ByteArrayInputStream(new byte[0])));
            doc = b.parse(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            throw new BadFeed("not readable XML: " + e.getMessage());
        }
        Element root = doc.getDocumentElement();
        String name = local(root);
        if (name.equals("rss") || name.equals("RDF")) return rss(root, base);
        if (name.equals("feed")) return atom(root, base);
        throw new BadFeed("XML, but neither RSS nor Atom (its root is <" + name + ">)");
    }

    private static void feature(DocumentBuilderFactory f, String feature, boolean on) {
        try {
            f.setFeature(feature, on);
        } catch (Exception ignored) {
            // not every parser knows every feature
        }
    }

    private static Feed rss(Element root, @Nullable URI base) {
        Element channel = child(root, "channel", null);
        List<Element> items = new ArrayList<>();
        if (channel != null) items.addAll(children(channel, "item", null));
        items.addAll(children(root, "item", null));
        List<NewsPost> posts = new ArrayList<>();
        for (Element item : items) {
            if (posts.size() > 2000) break;
            String url = NewsHtml.link(text(child(item, "link", null)), base);
            String title = cut(NewsHtml.plain(text(child(item, "title", null))), MAX_TITLE);
            String guid = text(child(item, "guid", null));
            Instant date = date(text(firstChild(item, "pubDate", "date", "published", "updated")));
            String id = !guid.isBlank() ? guid : url != null ? url : title + "|" + (date == null ? "" : date.toString());
            if (id.isBlank() || id.equals("|")) continue;
            String full = text(child(item, "encoded", CONTENT_NS));
            String description = text(child(item, "description", null));
            String body = NewsHtml.toMarkdown(!full.isBlank() ? full : description, base);
            String summary = !full.isBlank() && !description.isBlank() ? cut(NewsHtml.plain(description), MAX_SUMMARY) : summaryOf(body);
            if (title.isEmpty()) title = summary.isEmpty() ? "Untitled" : cut(summary, MAX_TITLE);
            List<String> tags = new ArrayList<>();
            for (Element c : children(item, "category", null)) addTag(tags, text(c));
            String image = null;
            for (Element enc : children(item, "enclosure", null)) {
                if (enc.getAttribute("type").startsWith("image/")) {
                    image = NewsHtml.link(enc.getAttribute("url"), base);
                    if (image != null) break;
                }
            }
            if (image == null) image = mediaImage(item, base);
            posts.add(new NewsPost(cut(id, 512), NewsPost.keyOf(id), title, date, tags, summary, body, image, 0, 0, url, null, false));
        }
        String home = channel == null ? null : NewsHtml.link(text(child(channel, "link", null)), base);
        return new Feed(channel == null ? "" : cut(NewsHtml.plain(text(child(channel, "title", null))), 64), home == null ? "" : home,
                NewsTab.DEFAULTS, posts, "RSS");
    }

    private static Feed atom(Element root, @Nullable URI base) {
        List<NewsPost> posts = new ArrayList<>();
        for (Element entry : children(root, "entry", null)) {
            if (posts.size() > 2000) break;
            String url = null, image = null;
            for (Element l : children(entry, "link", null)) {
                String rel = l.getAttribute("rel");
                if ((rel.isEmpty() || rel.equals("alternate")) && url == null) url = NewsHtml.link(l.getAttribute("href"), base);
                if (rel.equals("enclosure") && l.getAttribute("type").startsWith("image/") && image == null) image = NewsHtml.link(l.getAttribute("href"), base);
            }
            if (image == null) image = mediaImage(entry, base);
            String title = cut(NewsHtml.plain(atomText(child(entry, "title", null), base, true)), MAX_TITLE);
            Instant date = date(text(firstChild(entry, "published", "updated", "issued", "modified")));
            String id = text(child(entry, "id", null));
            if (id.isBlank()) id = url != null ? url : title + "|" + (date == null ? "" : date.toString());
            if (id.isBlank() || id.equals("|")) continue;
            Element content = childNotNs(entry, "content", MEDIA_NS);
            Element summaryEl = child(entry, "summary", null);
            String body = content != null ? atomText(content, base, false) : summaryEl != null ? atomText(summaryEl, base, false) : "";
            String summary = content != null && summaryEl != null ? cut(NewsHtml.plain(atomText(summaryEl, base, true)), MAX_SUMMARY) : summaryOf(body);
            if (title.isEmpty()) title = summary.isEmpty() ? "Untitled" : cut(summary, MAX_TITLE);
            List<String> tags = new ArrayList<>();
            for (Element c : children(entry, "category", null)) addTag(tags, !c.getAttribute("term").isBlank() ? c.getAttribute("term") : c.getAttribute("label"));
            posts.add(new NewsPost(cut(id, 512), NewsPost.keyOf(id), title, date, tags, summary, body, image, 0, 0, url, null, false));
        }
        String home = null;
        for (Element l : children(root, "link", null)) {
            String rel = l.getAttribute("rel");
            if (rel.isEmpty() || rel.equals("alternate")) {
                home = NewsHtml.link(l.getAttribute("href"), base);
                break;
            }
        }
        return new Feed(cut(NewsHtml.plain(atomText(child(root, "title", null), base, true)), 64), home == null ? "" : home,
                NewsTab.DEFAULTS, posts, "Atom");
    }

    /** An Atom text construct as markdown ({@code plainOnly}: as HTML for {@link NewsHtml#plain}). */
    private static String atomText(@Nullable Element e, @Nullable URI base, boolean plainOnly) {
        if (e == null) return "";
        String type = e.getAttribute("type");
        String html;
        if (type.equals("xhtml")) {
            StringBuilder sb = new StringBuilder();
            NodeList kids = e.getChildNodes();
            for (int i = 0; i < kids.getLength(); i++) serialize(kids.item(i), sb);
            html = sb.toString();
        } else if (type.equals("html") || type.equals("text/html")) {
            html = e.getTextContent();
        } else {
            String t = e.getTextContent();
            if (plainOnly) return t.replace("&", "&amp;").replace("<", "&lt;");
            return NewsHtml.escape(t.strip()).replaceAll("[ \\t]*\\n[ \\t]*", "\n");
        }
        return plainOnly ? html : NewsHtml.toMarkdown(html, base);
    }

    private static void serialize(Node n, StringBuilder sb) {
        if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
            sb.append(n.getTextContent().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
        } else if (n.getNodeType() == Node.ELEMENT_NODE) {
            String name = local(n);
            sb.append('<').append(name);
            NamedNodeMap attrs = n.getAttributes();
            for (int i = 0; i < attrs.getLength(); i++) {
                Node a = attrs.item(i);
                sb.append(' ').append(local(a)).append("=\"").append(a.getNodeValue().replace("&", "&amp;").replace("\"", "&quot;")).append('"');
            }
            sb.append('>');
            NodeList kids = n.getChildNodes();
            for (int i = 0; i < kids.getLength(); i++) serialize(kids.item(i), sb);
            sb.append("</").append(name).append('>');
        }
    }

    @Nullable
    private static String mediaImage(Element item, @Nullable URI base) {
        for (Element m : children(item, "thumbnail", MEDIA_NS)) {
            String u = NewsHtml.link(m.getAttribute("url"), base);
            if (u != null) return u;
        }
        for (Element m : children(item, "content", MEDIA_NS)) {
            String medium = m.getAttribute("medium"), type = m.getAttribute("type");
            if (medium.equals("image") || type.startsWith("image/")) {
                String u = NewsHtml.link(m.getAttribute("url"), base);
                if (u != null) return u;
            }
        }
        return null;
    }

    private static String local(Node n) {
        String l = n.getLocalName();
        if (l == null) {
            l = n.getNodeName();
            int c = l.indexOf(':');
            if (c >= 0) l = l.substring(c + 1);
        }
        return l;
    }

    private static List<Element> children(Element e, String local, @Nullable String ns) {
        List<Element> out = new ArrayList<>();
        NodeList kids = e.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            Node k = kids.item(i);
            if (k.getNodeType() != Node.ELEMENT_NODE || !local(k).equals(local)) continue;
            if (ns != null && !ns.equals(k.getNamespaceURI())) continue;
            out.add((Element) k);
        }
        return out;
    }

    @Nullable
    private static Element child(@Nullable Element e, String local, @Nullable String ns) {
        if (e == null) return null;
        List<Element> c = children(e, local, ns);
        return c.isEmpty() ? null : c.get(0);
    }

    @Nullable
    private static Element childNotNs(Element e, String local, String notNs) {
        for (Element c : children(e, local, null)) if (!notNs.equals(c.getNamespaceURI())) return c;
        return null;
    }

    @Nullable
    private static Element firstChild(Element e, String... locals) {
        for (String l : locals) {
            Element c = child(e, l, null);
            if (c != null) return c;
        }
        return null;
    }

    private static String text(@Nullable Element e) {
        return e == null ? "" : e.getTextContent().trim();
    }

    // ------------------------------------------------------------------ markdown, dates, helpers

    /**
     * A markdown text from a news.json or a post file, made ready for the screens: front matter dropped, code fences
     * shown as indented lines, deeper headings as {@code ###}, links and pictures made absolute, a picture inside a line
     * made a link, {@code <https://...>} made a link, {@code &} and {@code §} shown as written (no colour codes).
     */
    static String markdown(String md, @Nullable URI base) {
        String s = md.replace("\r\n", "\n").replace('\r', '\n');
        if (s.startsWith("---\n")) {
            int end = s.indexOf("\n---", 4);
            if (end > 0) {
                int after = s.indexOf('\n', end + 4);
                s = after < 0 ? "" : s.substring(after + 1);
            }
        }
        StringBuilder out = new StringBuilder();
        boolean fence = false;
        for (String line : s.split("\n", -1)) {
            String t = line.stripTrailing();
            if (t.stripLeading().startsWith("```") || t.stripLeading().startsWith("~~~")) {
                fence = !fence;
                continue;
            }
            if (fence) {
                if (!t.isBlank()) out.append("  ").append(NewsHtml.escape(t.replace("\t", "    "))).append('\n');
                continue;
            }
            if (t.startsWith("####")) t = "###" + t.replaceFirst("^#+", "");
            if (IMAGE_LINE.matcher(t).matches()) {
                out.append(links(t.strip(), base, true)).append('\n');
                continue;
            }
            out.append(links(t, base, false)).append('\n');
        }
        String r = out.toString().replaceAll("\\n{3,}", "\n\n").strip();
        return r.length() > MAX_BODY ? r.substring(0, MAX_BODY) + "\n\n*(cut short)*" : r;
    }

    /** A line with its links resolved and everything outside link addresses escaped for {@code &} and {@code §}. */
    private static String links(String line, @Nullable URI base, boolean imageLine) {
        line = AUTOLINK.matcher(line).replaceAll(m -> Matcher.quoteReplacement("[" + m.group(1) + "](" + m.group(1) + ")"));
        StringBuilder sb = new StringBuilder();
        Matcher m = LINK.matcher(line);
        int last = 0;
        while (m.find()) {
            sb.append(amp(line.substring(last, m.start())));
            String target = NewsHtml.link(m.group(3), base);
            String label = amp(m.group(2));
            boolean image = !m.group(1).isEmpty();
            if (target == null) {
                sb.append(label.isEmpty() ? "" : label);
            } else if (image && imageLine) {
                String title = m.group(5) != null && m.group(5).matches("\\d{1,5}x\\d{1,5}") ? " \"" + m.group(5) + "\"" : "";
                sb.append("![").append(label).append("](").append(target).append(title).append(')');
            } else {
                sb.append('[').append(label.isEmpty() ? (image ? "picture" : target) : label).append("](").append(target).append(')');
            }
            last = m.end();
        }
        sb.append(amp(line.substring(last)));
        return sb.toString();
    }

    private static String amp(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '\u00A7') && (i == 0 || s.charAt(i - 1) != '\\')) sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    /** The first line of real text of a body, without its markup, for the list. */
    static String summaryOf(String body) {
        for (String line : body.split("\n")) {
            String t = line.strip();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith("![") || t.equals("---")) continue;
            t = t.replaceAll("!?\\[([^\\]]*)]\\([^)]*\\)", "$1").replaceAll("^([-+*>]|\\d+\\.)\\s+", "").replaceAll("\\\\(.)", "$1")
                    .replace("**", "").replace("__", "").replace("~~", "").replace("`", "");
            t = t.replaceAll("(?<![\\w])[*_](\\S.*?\\S|\\S)[*_](?![\\w])", "$1");
            if (!t.isBlank()) return cut(t, MAX_SUMMARY);
        }
        return "";
    }

    @Nullable
    static Instant date(@Nullable String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (RuntimeException ignored) {
            // the next form
        }
        try {
            return ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (RuntimeException ignored) {
            // the next form
        }
        ZoneId zone = net.camacraft.camafy.schedule.ScheduleConfig.zone();
        try {
            return LocalDateTime.parse(s).atZone(zone).toInstant();
        } catch (RuntimeException ignored) {
            // the next form
        }
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s).atStartOfDay(zone).toInstant();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static List<String> tags(@Nullable JsonElement e, List<String> fallback) {
        if (e == null || e.isJsonNull()) return fallback;
        List<String> out = new ArrayList<>();
        if (e.isJsonPrimitive()) {
            for (String part : e.getAsString().split(",")) addTag(out, part);
        } else if (e.isJsonArray()) {
            for (JsonElement t : e.getAsJsonArray()) if (t.isJsonPrimitive()) addTag(out, t.getAsString());
        }
        return out.isEmpty() ? fallback : out;
    }

    private static void addTag(List<String> tags, String raw) {
        String t = raw != null && raw.trim().equals("*") ? "*" : NewsPost.tag(raw);
        if (!t.isEmpty() && !tags.contains(t) && tags.size() < 16) tags.add(t);
    }

    private static String str(@Nullable JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()) return "";
        return o.get(key).getAsString();
    }

    private static String first(JsonObject o, String... keys) {
        for (String k : keys) {
            String v = str(o, k);
            if (!v.isBlank()) return v;
        }
        return "";
    }

    private static int intOf(JsonObject o, String key) {
        try {
            return o.has(key) && o.get(key).isJsonPrimitive() ? Math.max(0, Math.min(16384, o.get(key).getAsInt())) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    static String cut(@Nullable String s, int max) {
        if (s == null) return "";
        String t = s.strip();
        if (t.length() <= max) return t;
        return t.substring(0, Math.max(0, max - 1)).stripTrailing() + "\u2026";
    }
}
