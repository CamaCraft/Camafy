package net.camacraft.camafy.news;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.screen.ScreenDef;
import net.camacraft.camafy.screen.ScreenEvent;
import net.camacraft.camafy.screen.ServerScreens;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The news on Camafy's server screens (0.1.147): the News screen (a tab per kind of post, newest first, each a card
 * that opens the post) and a post's screen (its picture, its text as markdown with its pictures between the paragraphs,
 * a button to the post on the website). Both are built on the server from the feed and sent as one definition each;
 * the client draws them with no code of the news' own.
 */
public final class NewsScreens {
    public static final String LIST_ID = "camafy.news";
    public static final String POST_ID = "camafy.news.post";
    public static final String WHATS_NEW_ID = "camafy.news.whats_new";
    static final int WIDTH = 360;
    static final int CONTENT = WIDTH - 16;
    /** The tallest a post's own picture and a picture in its text are drawn, in GUI pixels. */
    static final int BANNER_HEIGHT = 96, PICTURE_HEIGHT = 120;
    static final String ACCENT = "#F2B84B";
    private static final Pattern IMAGE = Pattern.compile("^\\s*!\\[([^\\]]*)]\\(\\s*(\\S+?)(?:\\s+\"(\\d{1,5})x(\\d{1,5})\")?\\s*\\)\\s*$");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private NewsScreens() {}

    // ------------------------------------------------------------------ the News screen

    /** Opens the News screen on {@code tab} (a tab's id; null or unknown: the first). Server thread. */
    public static ServerScreens.Shown openList(ServerPlayer player, @Nullable String tab) {
        NewsFeed.Snapshot s = NewsFeed.current();
        JsonObject root = screen(LIST_ID, s == null ? NewsConfig.title() : s.title(), subtitle(s));
        JsonArray body = new JsonArray();
        if (s == null) {
            body.add(text("The news has not been fetched yet. Try again in a minute.", "#C8CCD8"));
        } else if (s.posts().isEmpty()) {
            body.add(text("Nothing has been posted yet.", "#C8CCD8"));
        } else {
            List<NewsTab> shown = new ArrayList<>();
            for (NewsTab t : s.tabs()) if (s.posts().stream().anyMatch(t::holds)) shown.add(t);
            if (shown.size() <= 1) {
                NewsTab only = shown.isEmpty() ? null : shown.get(0);
                for (NewsPost p : s.posts()) if (only == null || only.holds(p)) body.add(card(p, only == null ? "all" : only.id(), s));
            } else {
                JsonObject tabs = new JsonObject();
                tabs.addProperty("type", "tabs");
                tabs.addProperty("id", "tabs");
                String chosen = shown.get(0).id();
                if (tab != null) for (NewsTab t : shown) if (t.id().equals(tab)) chosen = t.id();
                tabs.addProperty("value", "tab." + chosen);
                JsonArray children = new JsonArray();
                for (NewsTab t : shown) {
                    JsonObject el = new JsonObject();
                    el.addProperty("type", "tab");
                    el.addProperty("id", "tab." + t.id());
                    el.addProperty("label", t.label());
                    JsonArray cards = new JsonArray();
                    for (NewsPost p : s.posts()) if (t.holds(p)) cards.add(card(p, t.id(), s));
                    el.add("children", cards);
                    children.add(el);
                }
                tabs.add("children", children);
                body.add(tabs);
            }
        }
        root.add("body", body);
        JsonArray footer = new JsonArray();
        if (s != null && !s.home().isEmpty()) {
            footer.add(urlButton("site", "Website", s.home()));
        }
        footer.add(closeButton());
        root.add("footer", footer);
        return open(player, root, NewsScreens::listEvent);
    }

    private static void listEvent(ScreenEvent e) {
        if (e.kind() != ScreenEvent.Kind.SUBMIT || !e.element().startsWith("p.")) return;
        String key = e.element().substring(e.element().lastIndexOf('.') + 1);
        NewsPost p = News.post(key);
        if (p != null) openPost(e.player(), p, false, 0);
    }

    private static JsonObject card(NewsPost p, String tab, NewsFeed.Snapshot s) {
        JsonObject b = new JsonObject();
        b.addProperty("type", "button");
        b.addProperty("id", "p." + tab + "." + p.key());
        b.addProperty("label", p.title());
        JsonArray lines = new JsonArray();
        lines.add(coloured((p.pinned() ? "Pinned \u00B7 " : "") + dateAndTags(p, s), "#9EA3B0"));
        if (!p.summary().isEmpty()) lines.add(coloured(p.summary(), "#C8CCD8"));
        b.add("lines", lines);
        if (p.image() != null && ScreenDef.imageLink(p.image())) {
            JsonObject icon = new JsonObject();
            icon.addProperty("url", p.image());
            icon.addProperty("fit", "cover");
            b.add("icon", icon);
        } else {
            b.addProperty("icon", p.has("patch-notes") ? "minecraft:writable_book" : p.has("guide") ? "minecraft:book"
                    : p.has("vote") ? "minecraft:emerald" : "minecraft:paper");
        }
        JsonArray actions = new JsonArray();
        actions.add("submit");
        b.add("actions", actions);
        return b;
    }

    // ------------------------------------------------------------------ a post

    /**
     * Opens a post. {@code whatsNew}: as the "what's new" screen, with a button to every patch note and, when
     * {@code more} is above 0, a line saying how many other updates came since. Server thread.
     */
    public static ServerScreens.Shown openPost(ServerPlayer player, NewsPost post, boolean whatsNew, int more) {
        NewsFeed.Snapshot s = NewsFeed.current();
        String sub = (whatsNew ? "What's new \u00B7 " : "") + dateAndTags(post, s);
        String body = post.body();
        for (int attempt = 0; attempt < 6; attempt++) {
            JsonObject root = screen(whatsNew ? WHATS_NEW_ID : POST_ID, post.title(), sub);
            root.add("body", postBody(post, body, whatsNew, more));
            JsonArray footer = new JsonArray();
            if (whatsNew) {
                JsonObject all = new JsonObject();
                all.addProperty("type", "button");
                all.addProperty("id", "all");
                all.addProperty("label", "All patch notes");
                all.addProperty("style", "primary");
                JsonArray a = new JsonArray();
                a.add("submit");
                all.add("actions", a);
                footer.add(all);
            }
            if (post.url() != null) footer.add(urlButton("web", "On the website", post.url()));
            footer.add(closeButton());
            root.add("footer", footer);
            try {
                ScreenDef.parse(root);
            } catch (ScreenDef.Invalid e) {
                if (body.length() < 200) break;
                body = body.substring(0, body.length() / 2) + "\n\n*(cut short: read the rest on the website)*";
                continue;
            }
            return open(player, root, whatsNew ? NewsScreens::whatsNewEvent : null);
        }
        Camafy.LOGGER.warn("[Camafy] News: the post \"{}\" could not be made into a screen", post.title());
        return ServerScreens.Shown.NONE;
    }

    private static void whatsNewEvent(ScreenEvent e) {
        if (e.kind() == ScreenEvent.Kind.SUBMIT && e.element().equals("all")) openList(e.player(), patchNotesTab());
    }

    /** The tab of the patch notes: the first holding {@code patch-notes} posts, else the first holding updates. */
    @Nullable
    static String patchNotesTab() {
        NewsFeed.Snapshot s = NewsFeed.current();
        if (s == null) return null;
        for (NewsTab t : s.tabs()) if (t.tags().contains("patch-notes")) return t.id();
        List<String> wanted = NewsConfig.whatsNewTags();
        for (NewsTab t : s.tabs()) for (String w : wanted) if (t.tags().contains(w)) return t.id();
        return null;
    }

    private static JsonArray postBody(NewsPost post, String body, boolean whatsNew, int more) {
        JsonArray out = new JsonArray();
        if (whatsNew && more > 0) {
            out.add(text(more == 1 ? "One more update came out since you last played: see All patch notes."
                    : more + " more updates came out since you last played: see All patch notes.", "#9EA3B0"));
        }
        if (post.image() != null && ScreenDef.imageLink(post.image())) {
            out.add(centred(image("banner", post.image(), post.imageWidth(), post.imageHeight(), BANNER_HEIGHT, false)));
        }
        if (body.isBlank()) {
            if (!post.summary().isEmpty()) out.add(text(post.summary(), null));
            if (post.url() != null) out.add(text("Read it on the website.", "#9EA3B0"));
            return out;
        }
        StringBuilder group = new StringBuilder();
        int n = 0, pictures = 0;
        for (String line : body.split("\n", -1)) {
            Matcher m = IMAGE.matcher(line);
            if (m.matches() && pictures < 24) {
                String url = m.group(2);
                if (ScreenDef.imageLink(url)) {
                    if (group.length() > 0) out.add(markdown("t" + n++, group.toString().strip()));
                    group.setLength(0);
                    int w = m.group(3) == null ? 0 : Integer.parseInt(m.group(3)), h = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
                    JsonObject img = image("i" + pictures++, url, w, h, PICTURE_HEIGHT, true);
                    if (!m.group(1).isBlank()) img.addProperty("tooltip", m.group(1).replace("\\", ""));
                    out.add(centred(img));
                    continue;
                }
                line = m.group(1).isBlank() ? "" : "[" + m.group(1) + "](" + url + ")";
            }
            group.append(line).append('\n');
        }
        if (!group.toString().isBlank()) out.add(markdown("t" + n, group.toString().strip()));
        return out;
    }

    // ------------------------------------------------------------------ building blocks

    private static ServerScreens.Shown open(ServerPlayer player, JsonObject root, @Nullable net.camacraft.camafy.screen.ScreenHandler handler) {
        try {
            return ServerScreens.open(player, ScreenDef.parse(root), handler, false);
        } catch (ScreenDef.Invalid e) {
            Camafy.LOGGER.warn("[Camafy] News: a screen could not be made: {}", e.problems());
            return ServerScreens.Shown.NONE;
        }
    }

    private static JsonObject screen(String id, String title, String subtitle) {
        JsonObject root = new JsonObject();
        root.addProperty("id", id);
        root.addProperty("title", title);
        if (!subtitle.isEmpty()) root.add("subtitle", coloured(subtitle, "#9EA3B0"));
        root.addProperty("width", WIDTH);
        root.addProperty("accent", ACCENT);
        return root;
    }

    private static String subtitle(@Nullable NewsFeed.Snapshot s) {
        if (s == null) return "";
        String host = host(s.url());
        String when = NewsFeed.lastError().isEmpty() ? "updated " + ago(Math.max(s.fetched(), NewsFeed.lastSuccess()))
                : "the site can't be reached; this copy is from " + ago(s.fetched());
        return (host.isEmpty() ? "" : host + " \u00B7 ") + when;
    }

    private static JsonObject text(String s, @Nullable String color) {
        JsonObject t = new JsonObject();
        t.addProperty("type", "text");
        if (color != null) t.addProperty("color", color);
        t.addProperty("text", s);
        return t;
    }

    private static JsonObject markdown(String id, String md) {
        JsonObject t = new JsonObject();
        t.addProperty("type", "text");
        t.addProperty("id", id);
        t.addProperty("markdown", true);
        t.addProperty("text", md);
        return t;
    }

    /**
     * A picture's box in GUI pixels: as wide as the column (or, for a picture in the text with its size given, no wider
     * than that size: a small picture is not blown up), its shape kept, at most {@code maxHeight} tall (a GUI of 240
     * pixels shows about 150 of a post at once, so the post's own picture leaves room for the first lines under it).
     */
    private static JsonObject image(String id, String url, int w, int h, int maxHeight, boolean ownSize) {
        JsonObject img = new JsonObject();
        img.addProperty("type", "image");
        img.addProperty("id", id);
        img.addProperty("url", url);
        boolean sized = w > 0 && h > 0;
        int width = sized && ownSize ? Math.min(CONTENT, w) : CONTENT;
        int height = sized ? Math.round(width * (float) h / w) : Math.round(width * 9f / 16f);
        if (height > maxHeight) {
            if (sized) width = Math.max(16, Math.round(maxHeight * (float) w / h));
            else width = Math.round(maxHeight * 16f / 9f);
            height = maxHeight;
        }
        img.addProperty("width", Math.max(16, Math.min(CONTENT, width)));
        img.addProperty("height", Math.max(16, height));
        img.addProperty("fit", "contain");
        return img;
    }

    /** A picture narrower than the column, in the middle of it (an image element alone is drawn at the left). */
    private static JsonObject centred(JsonObject image) {
        JsonObject row = new JsonObject();
        row.addProperty("type", "row");
        row.addProperty("align", "center");
        JsonArray children = new JsonArray();
        children.add(image);
        row.add("children", children);
        return row;
    }

    private static JsonObject coloured(String s, String color) {
        JsonObject c = new JsonObject();
        c.addProperty("text", s);
        c.addProperty("color", color);
        return c;
    }

    private static JsonObject urlButton(String id, String label, String url) {
        JsonObject b = new JsonObject();
        b.addProperty("type", "button");
        b.addProperty("id", id);
        b.addProperty("label", label);
        b.addProperty("tooltip", url);
        JsonArray actions = new JsonArray();
        JsonObject a = new JsonObject();
        a.addProperty("type", "url");
        a.addProperty("url", url);
        actions.add(a);
        b.add("actions", actions);
        return b;
    }

    private static JsonObject closeButton() {
        JsonObject b = new JsonObject();
        b.addProperty("type", "button");
        b.addProperty("id", "close");
        b.addProperty("label", "Close");
        JsonArray a = new JsonArray();
        a.add("close");
        b.add("actions", a);
        return b;
    }

    static String dateAndTags(NewsPost p, @Nullable NewsFeed.Snapshot s) {
        List<String> parts = new ArrayList<>();
        if (p.date() != null) parts.add(day(p.date()));
        int tags = 0;
        for (String t : p.tags()) {
            if (tags >= 3) break;
            parts.add(tagLabel(t, s));
            tags++;
        }
        return String.join(" \u00B7 ", parts);
    }

    static String day(Instant date) {
        return DAY.format(date.atZone(net.camacraft.camafy.schedule.ScheduleConfig.zone()));
    }

    private static String tagLabel(String tag, @Nullable NewsFeed.Snapshot s) {
        if (s != null) for (NewsTab t : s.tabs()) if (t.tags().size() == 1 && t.tags().get(0).equals(tag)) return t.label();
        String words = tag.replace('-', ' ');
        return words.isEmpty() ? tag : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    static String host(String url) {
        try {
            String h = new URI(url).getHost();
            return h == null ? "" : h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return "";
        }
    }

    /** "just now", "5 minutes ago", "3 hours ago", "2 days ago"; "never" for 0. */
    static String ago(long millis) {
        if (millis <= 0) return "never";
        long s = Math.max(0, (System.currentTimeMillis() - millis) / 1000);
        if (s < 60) return "just now";
        if (s < 3600) return plural(s / 60, "minute") + " ago";
        if (s < 86_400) return plural(s / 3600, "hour") + " ago";
        return plural(s / 86_400, "day") + " ago";
    }

    private static String plural(long n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }
}
