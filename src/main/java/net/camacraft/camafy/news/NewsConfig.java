package net.camacraft.camafy.news;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code [news]} in camafy-common.toml (0.1.147): the network's news and patch notes, fetched from its website and shown
 * in the game ({@link News}). Nothing happens until {@code url} is set. {@code -Dcamafy.news=false} switches it off for a
 * run; {@code -Dcamafy.newsUrl=<url>} stands in for {@code url}.
 */
public final class NewsConfig {
    private static ForgeConfigSpec.BooleanValue ENABLED;
    private static ForgeConfigSpec.ConfigValue<String> URL;
    private static ForgeConfigSpec.IntValue REFRESH_MINUTES;
    private static ForgeConfigSpec.IntValue MAX_KILOBYTES;
    private static ForgeConfigSpec.IntValue MAX_POSTS;
    private static ForgeConfigSpec.ConfigValue<String> TITLE;
    private static ForgeConfigSpec.BooleanValue WHATS_NEW;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> WHATS_NEW_TAGS;
    private static ForgeConfigSpec.IntValue WHATS_NEW_MAX_AGE_DAYS;
    private static ForgeConfigSpec.IntValue WHATS_NEW_DELAY;
    private static ForgeConfigSpec.IntValue WHATS_NEW_WAIT;

    private NewsConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("News and patch notes from the network's website, shown in the game: /news, /patchnotes and a \"what's new\"",
                "screen once after an update. Nothing happens until url is set. The server fetches the file (never the players),",
                "off the server thread, keeps the last good copy on disk (camafy/cache/news) and shows that while the site is down.").push("news");
        ENABLED = b.comment("Off: nothing is fetched or shown, and /news is not there.").define("enabled", true);
        URL = b.comment("The feed: a news.json (Camafy's format, which is also a JSON Feed), an RSS or an Atom feed, at https:// or http://.",
                        "Empty: no news on this server. Example: https://camacraft.net/news.json").define("url", "");
        REFRESH_MINUTES = b.comment("Minutes between fetches. A fetch of an unchanged file is answered \"not modified\" and costs nothing.")
                .defineInRange("refreshMinutes", 15, 1, 1440);
        MAX_KILOBYTES = b.comment("The largest feed (and post file) taken, in kilobytes; a larger one is refused and the last good copy stays.")
                .defineInRange("maxKilobytes", 2048, 16, 16384);
        MAX_POSTS = b.comment("At most this many of the newest posts are kept.").defineInRange("maxPosts", 50, 1, 200);
        TITLE = b.comment("The News screen's title when the feed gives none.").define("title", "News");
        WHATS_NEW = b.comment("Show a player the newest post tagged as an update once, the first time they log in after it appeared",
                        "(remembered per player on the shared storage, so once for the whole network). Never during a match, a",
                        "fight or while another screen is open: then it waits, and after whatsNewWaitSeconds sends a chat line.")
                .define("whatsNew", true);
        WHATS_NEW_TAGS = b.comment("The tags that make a post an update for the \"what's new\" screen.")
                .defineListAllowEmpty(List.of("whatsNewTags"), () -> new ArrayList<>(List.of("patch-notes")), o -> o instanceof String);
        WHATS_NEW_MAX_AGE_DAYS = b.comment("An update older than this many days is never shown as new.")
                .defineInRange("whatsNewMaxAgeDays", 30, 1, 3650);
        WHATS_NEW_DELAY = b.comment("Seconds after a login before the \"what's new\" screen may open.")
                .defineInRange("whatsNewDelaySeconds", 5, 0, 300);
        WHATS_NEW_WAIT = b.comment("Seconds it waits for a quiet moment (no match, fight or open screen) before it sends a chat line instead.")
                .defineInRange("whatsNewWaitSeconds", 60, 0, 3600);
        b.pop();
    }

    public static boolean enabled() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.news", ""))) return false;
        return ENABLED == null || ConfigUtil.getOr(ENABLED, true);
    }

    /** The feed's address, trimmed; empty when none is set. */
    public static String url() {
        String p = System.getProperty("camafy.newsUrl");
        if (p != null && !p.isBlank()) return p.trim();
        return URL == null ? "" : ConfigUtil.getOr(URL, "").trim();
    }

    /** Switched on and given a feed. */
    public static boolean active() {
        return enabled() && !url().isEmpty();
    }

    /** {@code file:} feeds are for tests only ({@code -Dcamafy.newsAllowFile=true}). */
    static boolean allowFile() {
        return Boolean.getBoolean("camafy.newsAllowFile");
    }

    public static int refreshMinutes() {
        return REFRESH_MINUTES == null ? 15 : ConfigUtil.getOr(REFRESH_MINUTES, 15);
    }

    public static int maxBytes() {
        return (MAX_KILOBYTES == null ? 2048 : ConfigUtil.getOr(MAX_KILOBYTES, 2048)) * 1024;
    }

    public static int maxPosts() {
        return MAX_POSTS == null ? 50 : ConfigUtil.getOr(MAX_POSTS, 50);
    }

    public static String title() {
        String t = TITLE == null ? "News" : ConfigUtil.getOr(TITLE, "News");
        return t == null || t.isBlank() ? "News" : t;
    }

    public static boolean whatsNew() {
        return WHATS_NEW == null || ConfigUtil.getOr(WHATS_NEW, true);
    }

    /** The update tags, normalised as posts' tags are. */
    public static List<String> whatsNewTags() {
        List<? extends String> raw = WHATS_NEW_TAGS == null ? List.of("patch-notes") : ConfigUtil.getOr(WHATS_NEW_TAGS, List.of("patch-notes"));
        List<String> out = new ArrayList<>();
        for (String s : raw) {
            String t = NewsPost.tag(s);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public static int whatsNewMaxAgeDays() {
        return WHATS_NEW_MAX_AGE_DAYS == null ? 30 : ConfigUtil.getOr(WHATS_NEW_MAX_AGE_DAYS, 30);
    }

    public static int whatsNewDelaySeconds() {
        return WHATS_NEW_DELAY == null ? 5 : ConfigUtil.getOr(WHATS_NEW_DELAY, 5);
    }

    public static int whatsNewWaitSeconds() {
        return WHATS_NEW_WAIT == null ? 60 : ConfigUtil.getOr(WHATS_NEW_WAIT, 60);
    }
}
