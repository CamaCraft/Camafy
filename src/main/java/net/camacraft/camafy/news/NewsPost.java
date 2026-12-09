package net.camacraft.camafy.news;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One post of the news feed (0.1.147), as {@link NewsParser} read it from a news.json, an RSS or an Atom feed.
 *
 * @param id        the post's own id (the feed's {@code id}, {@code guid}, or its link); stays the same when the post is edited
 * @param key       twelve hex digits made from the id: what commands and screens name the post by
 * @param title     plain text
 * @param date      when it was published, or null when the feed says nothing
 * @param tags      normalised ({@link #tag}): lower case, words joined by {@code -}, a few aliases folded
 * @param summary   a line for the list, plain text (may be empty)
 * @param body      the text as the screens' markdown ({@code ScreenText}): one line per paragraph, pictures alone on
 *                  their line as {@code ![alt](https://...)}
 * @param image     the post's picture (https), or null
 * @param imageWidth  the picture's width when the feed gave it, else 0
 * @param imageHeight the picture's height when the feed gave it, else 0
 * @param url       the post on the website, or null
 * @param bodyUrl   where the body was fetched from (a markdown file), or null
 * @param pinned    shown at the top of its tabs
 */
public record NewsPost(String id, String key, String title, @Nullable Instant date, List<String> tags, String summary,
                       String body, @Nullable String image, int imageWidth, int imageHeight, @Nullable String url,
                       @Nullable String bodyUrl, boolean pinned) {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("patchnotes", "patch-notes"), Map.entry("patch-note", "patch-notes"), Map.entry("changelog", "patch-notes"),
            Map.entry("changelogs", "patch-notes"), Map.entry("update", "patch-notes"), Map.entry("updates", "patch-notes"),
            Map.entry("release-notes", "patch-notes"), Map.entry("guides", "guide"), Map.entry("wiki", "guide"),
            Map.entry("votes", "vote"), Map.entry("voting", "vote"), Map.entry("vote-sites", "vote"), Map.entry("pages", "page"),
            Map.entry("announcement", "news"), Map.entry("announcements", "news"));

    public NewsPost {
        tags = List.copyOf(tags);
    }

    public boolean has(String tag) {
        return tags.contains(tag);
    }

    public boolean hasAny(List<String> wanted) {
        for (String t : wanted) if (tags.contains(t)) return true;
        return false;
    }

    /** A tag as posts hold it: lower case, spaces and underscores as {@code -}, aliases folded ({@code Updates} is {@code patch-notes}). */
    public static String tag(@Nullable String raw) {
        if (raw == null) return "";
        String t = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s_]+", "-").replaceAll("[^a-z0-9.\\-]", "").replaceAll("-{2,}", "-");
        while (t.startsWith("-")) t = t.substring(1);
        while (t.endsWith("-")) t = t.substring(0, t.length() - 1);
        if (t.length() > 40) t = t.substring(0, 40);
        return ALIASES.getOrDefault(t, t);
    }

    /** The key commands name a post by: twelve hex digits of the id's SHA-1. */
    public static String keyOf(String id) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(id.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format(Locale.ROOT, "%02x", h[i] & 0xFF));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return String.format(Locale.ROOT, "%012x", id.hashCode() & 0xFFFFFFFFL);
        }
    }
}
