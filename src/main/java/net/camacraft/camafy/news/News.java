package net.camacraft.camafy.news;

import net.camacraft.camafy.screen.ServerScreens;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * News and patch notes from the network's website, in the game (0.1.147). The server fetches a feed
 * ({@code [news] url} in camafy-common.toml: Camafy's news.json, any JSON Feed, RSS or Atom) every
 * {@code refreshMinutes}, keeps the last good copy on disk, and shows it on Camafy's server screens: {@code /news}
 * (a tab per kind of post: News, Patch notes, Guides, Vote, or the feed's own tabs), {@code /patchnotes}, and once per
 * player a "what's new" screen after an update ({@link WhatsNew}). Library code: nothing is fetched, shown or
 * registered until a server sets the address.
 *
 * <p>For mods: {@link #posts()}, {@link #post}, {@link #open}, {@link #openPost} and {@link #listen} (a new copy of the
 * feed, on the server thread).
 */
public final class News {
    private static int ticks;

    private News() {}

    public static void init(IEventBus forge) {
        WhatsNew.init(forge);
        NewsCommand.init(forge);
        forge.addListener((ServerAboutToStartEvent e) -> {
            NewsFeed.start();
            WhatsNew.clear();
        });
        forge.addListener((ServerStoppedEvent e) -> {
            NewsFeed.stop();
            WhatsNew.clear();
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END || ++ticks % 20 != 0) return;
            if (!NewsConfig.active()) return;
            MinecraftServer server = e.getServer();
            NewsCommand.registerLive(server);
            NewsFeed.tick(server);
            WhatsNew.tick(server);
        });
    }

    /** The address is set and the news is on. */
    public static boolean active() {
        return NewsConfig.active();
    }

    /** Whether a copy of the feed is held (fetched, or from disk). */
    public static boolean loaded() {
        return NewsFeed.current() != null;
    }

    /** Every post held, pinned ones first, then newest first. */
    public static List<NewsPost> posts() {
        NewsFeed.Snapshot s = NewsFeed.current();
        return s == null ? List.of() : s.posts();
    }

    /** The posts of a tab (its id), in the same order; empty for an unknown tab. */
    public static List<NewsPost> posts(String tab) {
        NewsFeed.Snapshot s = NewsFeed.current();
        if (s == null) return List.of();
        for (NewsTab t : s.tabs()) {
            if (!t.id().equals(tab)) continue;
            List<NewsPost> out = new ArrayList<>();
            for (NewsPost p : s.posts()) if (t.holds(p)) out.add(p);
            return out;
        }
        return List.of();
    }

    /** The tabs of the feed (its own, or the default four), with or without posts. */
    public static List<NewsTab> tabs() {
        NewsFeed.Snapshot s = NewsFeed.current();
        return s == null ? NewsTab.DEFAULTS : s.tabs();
    }

    /** A post by its key (twelve hex digits) or its id; null when there is none. */
    @Nullable
    public static NewsPost post(String keyOrId) {
        for (NewsPost p : posts()) if (p.key().equals(keyOrId) || p.id().equals(keyOrId)) return p;
        return null;
    }

    /** Opens the News screen on a tab (null: the first). Server thread. */
    public static ServerScreens.Shown open(ServerPlayer player, @Nullable String tab) {
        return NewsScreens.openList(player, tab);
    }

    /** Opens a post's screen. Server thread. */
    public static ServerScreens.Shown openPost(ServerPlayer player, NewsPost post) {
        return NewsScreens.openPost(player, post, false, 0);
    }

    /** Fetches now; the future completes on the server thread with a line saying what came of it. */
    public static CompletableFuture<String> refresh(MinecraftServer server) {
        return NewsFeed.fetch(server);
    }

    /** Hears every new copy of the feed (a post added, changed or taken away), on the server thread. */
    public static void listen(Consumer<List<NewsPost>> listener) {
        if (listener != null) NewsFeed.listen(s -> listener.accept(s.posts()));
    }

    /** What the last fetch came to: "12 posts (news.json)", "not modified, 12 posts", "failed: HTTP 500; the copy fetched ... stays". */
    public static String lastResult() {
        return NewsFeed.lastResult();
    }

    /** Why the last fetch failed; empty after a good one. */
    public static String lastError() {
        return NewsFeed.lastError();
    }

    /** Whether the copy held was read from disk at the start and not fetched since. */
    public static boolean fromDisk() {
        NewsFeed.Snapshot s = NewsFeed.current();
        return s != null && s.fromDisk();
    }

    /** Test hook: the server's copy forgotten and read again from disk, as at a start. */
    public static void reloadFromDisk() {
        NewsFeed.stop();
        NewsFeed.start();
    }
}
