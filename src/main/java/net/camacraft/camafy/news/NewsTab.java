package net.camacraft.camafy.news;

import java.util.List;

/**
 * A tab of the News screen (0.1.147): the posts holding any of {@code tags} ({@code *}: every post) and none of
 * {@code exclude}. A feed may give its own ({@code "tabs"} in a news.json); otherwise {@link #DEFAULTS}. A tab without
 * posts is not shown.
 */
public record NewsTab(String id, String label, List<String> tags, List<String> exclude) {
    public static final List<NewsTab> DEFAULTS = List.of(
            new NewsTab("news", "News", List.of("*"), List.of("guide", "vote", "page")),
            new NewsTab("patch-notes", "Patch notes", List.of("patch-notes"), List.of()),
            new NewsTab("guides", "Guides", List.of("guide"), List.of()),
            new NewsTab("vote", "Vote", List.of("vote"), List.of()));

    public NewsTab {
        tags = List.copyOf(tags);
        exclude = List.copyOf(exclude);
    }

    public boolean holds(NewsPost post) {
        for (String t : exclude) if (post.has(t)) return false;
        if (tags.contains("*")) return true;
        return post.hasAny(tags);
    }
}
