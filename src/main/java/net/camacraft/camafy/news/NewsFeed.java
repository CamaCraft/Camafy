package net.camacraft.camafy.news;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The server's copy of the news feed (0.1.147): fetched on a thread of its own every {@code refreshMinutes} (a
 * conditional request, so an unchanged file costs a "not modified"), parsed, and kept on disk in
 * {@code camafy/cache/news}; at a start, and whenever the site cannot be reached or sends something unreadable, the last
 * good copy stands. Nothing here runs on the server thread except {@link #tick} (a clock check every second) and the
 * hand-over of a new copy.
 */
final class NewsFeed {
    /** What the server shows: the feed as last read, where from, and when it was fetched. */
    record Snapshot(String url, String title, String home, List<NewsTab> tabs, List<NewsPost> posts, String format, long fetched,
                    boolean fromDisk) {
    }

    static final int TIMEOUT_MS = 10_000;
    static final int MAX_REDIRECTS = 5;
    static final int MAX_BODY_FILE = 512 * 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static volatile Snapshot current;
    private static volatile boolean running;
    private static volatile String lastResult = "not fetched yet";
    private static volatile String lastError = "";
    private static volatile long lastAttempt, lastSuccess, lastBodiesCheck;
    private static volatile int failures;
    private static volatile long nextFetch;
    private static String scheduledUrl = "";
    @Nullable
    private static ExecutorService exec;
    private static final List<Consumer<Snapshot>> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<CompletableFuture<String>> WAITING = new ArrayList<>();

    private NewsFeed() {}

    @Nullable
    static Snapshot current() {
        return current;
    }

    static void listen(Consumer<Snapshot> listener) {
        LISTENERS.add(listener);
    }

    static String lastResult() {
        return lastResult;
    }

    static String lastError() {
        return lastError;
    }

    static long lastAttempt() {
        return lastAttempt;
    }

    static long lastSuccess() {
        return lastSuccess;
    }

    static long nextFetch() {
        return nextFetch;
    }

    static boolean running() {
        return running;
    }

    static Path dir() {
        return FMLPaths.GAMEDIR.get().resolve("camafy").resolve("cache").resolve("news");
    }

    // ------------------------------------------------------------------ the server's life

    /** A server starts: the last good copy of the configured feed comes from disk (on the caller's thread: small files). */
    static synchronized void start() {
        current = null;
        scheduledUrl = "";
        nextFetch = 0;
        failures = 0;
        lastResult = "not fetched yet";
        lastError = "";
        if (NewsConfig.active()) loadDisk(NewsConfig.url());
    }

    static synchronized void stop() {
        if (exec != null) exec.shutdownNow();
        exec = null;
        running = false;
        current = null;
        scheduledUrl = "";
        synchronized (WAITING) {
            for (CompletableFuture<String> f : WAITING) f.complete("the server stopped");
            WAITING.clear();
        }
    }

    /** Every second on the server thread: a fetch when one is due or the address changed. */
    static void tick(MinecraftServer server) {
        if (!NewsConfig.active()) return;
        String url = NewsConfig.url();
        if (!url.equals(scheduledUrl)) {
            scheduledUrl = url;
            nextFetch = 0;
            failures = 0;
            Snapshot s = current;
            if (s == null || !s.url().equals(url)) {
                current = null;
                loadDisk(url);
            }
        }
        if (!running && System.currentTimeMillis() >= nextFetch) fetch(server);
    }

    /** Fetches now (unless a fetch is on its way); the future completes with a line saying what came of it. */
    static synchronized CompletableFuture<String> fetch(MinecraftServer server) {
        CompletableFuture<String> done = new CompletableFuture<>();
        synchronized (WAITING) {
            WAITING.add(done);
        }
        if (running) return done;
        String url = NewsConfig.url();
        if (url.isEmpty() || !NewsConfig.enabled()) {
            finish("no feed is set ([news] url)");
            return done;
        }
        running = true;
        lastAttempt = System.currentTimeMillis();
        nextFetch = lastAttempt + NewsConfig.refreshMinutes() * 60_000L;   // pushed back again on a failure below
        if (exec == null || exec.isShutdown()) {
            exec = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Camafy news");
                t.setDaemon(true);
                return t;
            });
        }
        final int maxBytes = NewsConfig.maxBytes(), maxPosts = NewsConfig.maxPosts();
        exec.execute(() -> {
            String result;
            Snapshot fresh = null;
            try {
                fresh = fetchNow(url, maxBytes, maxPosts);
                result = lastResult;
            } catch (Throwable t) {
                result = "failed: " + t;
                lastError = String.valueOf(t);
                Camafy.LOGGER.warn("[Camafy] News: the fetch failed: {}", t.toString());
            } finally {
                running = false;
            }
            Snapshot handed = fresh;
            String line = result;
            server.execute(() -> {
                if (handed != null) for (Consumer<Snapshot> l : LISTENERS) {
                    try {
                        l.accept(handed);
                    } catch (RuntimeException e) {
                        Camafy.LOGGER.warn("[Camafy] A news listener failed: {}", e.toString());
                    }
                }
                finish(line);
            });
        });
        return done;
    }

    private static void finish(String line) {
        List<CompletableFuture<String>> all;
        synchronized (WAITING) {
            all = new ArrayList<>(WAITING);
            WAITING.clear();
        }
        for (CompletableFuture<String> f : all) f.complete(line);
    }

    // ------------------------------------------------------------------ the fetch (its own thread)

    /** Fetches, parses and stores; returns the new copy when the feed changed, else null. Sets {@link #lastResult}. */
    @Nullable
    private static Snapshot fetchNow(String url, int maxBytes, int maxPosts) {
        JsonObject meta = readMeta();
        boolean same = url.equals(str(meta, "url")) && Files.isRegularFile(dir().resolve("feed.bin"));
        Got got;
        try {
            got = get(url, same ? str(meta, "etag") : "", same ? str(meta, "lastModified") : "", maxBytes);
        } catch (IOException e) {
            return failed(url, e.getMessage() != null ? e.getMessage() : e.toString());
        }
        URI base = uri(got.finalUrl != null ? got.finalUrl : url);
        if (got.notModified) {
            failures = 0;
            lastError = "";
            lastSuccess = System.currentTimeMillis();
            Snapshot s = current;
            boolean bodies = System.currentTimeMillis() - lastBodiesCheck > 3_600_000L;
            if (s == null || !s.url().equals(url) || bodies) {
                try {
                    byte[] bytes = Files.readAllBytes(dir().resolve("feed.bin"));
                    NewsParser.Feed feed = NewsParser.parse(bytes, base, maxPosts);
                    Snapshot next = snapshot(url, withBodies(feed, base, meta, true), str(meta, "fetched").isEmpty() ? lastSuccess : longOf(meta, "fetched"), false);
                    writeMeta(meta);
                    boolean changed = s == null || !s.posts().equals(next.posts());
                    current = next;
                    lastResult = "not modified, " + next.posts().size() + " posts" + (changed ? " (a post's file changed)" : "");
                    return changed ? next : null;
                } catch (IOException | NewsParser.BadFeed e) {
                    lastResult = "not modified";
                    return null;
                }
            }
            if (s.fromDisk()) current = new Snapshot(s.url(), s.title(), s.home(), s.tabs(), s.posts(), s.format(), s.fetched(), false);
            lastResult = "not modified, " + s.posts().size() + " posts";
            return null;
        }
        NewsParser.Feed feed;
        try {
            feed = NewsParser.parse(got.bytes, base, maxPosts);
        } catch (NewsParser.BadFeed e) {
            return failed(url, e.getMessage() != null ? e.getMessage() : e.toString());
        }
        meta = same ? meta : new JsonObject();
        feed = withBodies(feed, base, meta, true);
        long now = System.currentTimeMillis();
        meta.addProperty("url", url);
        meta.addProperty("etag", got.etag);
        meta.addProperty("lastModified", got.lastModified);
        meta.addProperty("fetched", now);
        meta.addProperty("format", feed.format());
        try {
            Files.createDirectories(dir());
            write(dir().resolve("feed.bin"), got.bytes);
            writeMeta(meta);
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] News: the copy on disk could not be written: {}", e.toString());
        }
        Snapshot next = snapshot(url, feed, now, false);
        Snapshot before = current;
        current = next;
        failures = 0;
        lastError = "";
        lastSuccess = now;
        boolean changed = before == null || !before.posts().equals(next.posts()) || !before.tabs().equals(next.tabs());
        lastResult = next.posts().size() + " posts (" + feed.format() + ")" + (changed ? "" : ", nothing changed");
        if (changed) Camafy.LOGGER.info("[Camafy] News: {} posts from {} ({})", next.posts().size(), url, feed.format());
        return changed ? next : null;
    }

    @Nullable
    private static Snapshot failed(String url, String why) {
        failures++;
        lastError = why;
        long backoff = Math.min(NewsConfig.refreshMinutes() * 60_000L, 60_000L << Math.min(5, failures - 1));
        nextFetch = System.currentTimeMillis() + backoff;
        Snapshot s = current;
        lastResult = "failed: " + why + (s != null ? "; the copy fetched " + NewsScreens.ago(s.fetched()) + " stays" : "; nothing to show yet");
        if (failures == 1 || failures % 10 == 0) Camafy.LOGGER.warn("[Camafy] News: {} could not be read ({}); trying again in {} s", url, why, backoff / 1000);
        return null;
    }

    /** Fills the text of every post that names a file for it ({@code body_url}), from the site or the copy on disk. */
    private static NewsParser.Feed withBodies(NewsParser.Feed feed, @Nullable URI base, JsonObject meta, boolean fetch) {
        boolean any = false;
        for (NewsPost p : feed.posts()) if (p.bodyUrl() != null && p.body().isEmpty()) any = true;
        if (!any) return feed;
        JsonObject bodies = meta.has("bodies") && meta.get("bodies").isJsonObject() ? meta.getAsJsonObject("bodies") : new JsonObject();
        JsonObject kept = new JsonObject();
        List<NewsPost> out = new ArrayList<>(feed.posts().size());
        for (NewsPost p : feed.posts()) {
            if (p.bodyUrl() == null || !p.body().isEmpty()) {
                out.add(p);
                continue;
            }
            String u = p.bodyUrl();
            JsonObject m = bodies.has(u) && bodies.get(u).isJsonObject() ? bodies.getAsJsonObject(u) : new JsonObject();
            Path file = dir().resolve("bodies").resolve(NewsPost.keyOf(u) + ".md");
            byte[] bytes = null;
            if (fetch) {
                try {
                    boolean cached = Files.isRegularFile(file);
                    Got got = get(u, cached ? str(m, "etag") : "", cached ? str(m, "lastModified") : "", Math.min(NewsConfig.maxBytes(), MAX_BODY_FILE));
                    if (got.notModified) {
                        bytes = Files.readAllBytes(file);
                    } else {
                        bytes = got.bytes;
                        Files.createDirectories(file.getParent());
                        write(file, bytes);
                        m = new JsonObject();
                        m.addProperty("etag", got.etag);
                        m.addProperty("lastModified", got.lastModified);
                    }
                } catch (IOException e) {
                    Camafy.LOGGER.debug("[Camafy] News: the post file {} could not be read: {}", u, e.toString());
                }
            }
            if (bytes == null && Files.isRegularFile(file)) {
                try {
                    bytes = Files.readAllBytes(file);
                } catch (IOException ignored) {
                    bytes = null;
                }
            }
            kept.add(u, m);
            if (bytes == null) {
                out.add(p);
                continue;
            }
            String body = NewsParser.markdown(new String(bytes, StandardCharsets.UTF_8), uri(u));
            String summary = p.summary().isEmpty() ? NewsParser.summaryOf(body) : p.summary();
            out.add(new NewsPost(p.id(), p.key(), p.title(), p.date(), p.tags(), summary, body, p.image(), p.imageWidth(), p.imageHeight(),
                    p.url(), p.bodyUrl(), p.pinned()));
        }
        if (fetch) lastBodiesCheck = System.currentTimeMillis();
        meta.add("bodies", kept);
        return new NewsParser.Feed(feed.title(), feed.home(), feed.tabs(), out, feed.format());
    }

    private static Snapshot snapshot(String url, NewsParser.Feed feed, long fetched, boolean fromDisk) {
        String home = !feed.home().isEmpty() ? feed.home() : origin(url);
        return new Snapshot(url, feed.title().isEmpty() ? NewsConfig.title() : feed.title(), home, feed.tabs(), feed.posts(), feed.format(), fetched, fromDisk);
    }

    /** The copy on disk, when it is of this address. */
    private static void loadDisk(String url) {
        JsonObject meta = readMeta();
        Path feedFile = dir().resolve("feed.bin");
        if (!url.equals(str(meta, "url")) || !Files.isRegularFile(feedFile)) return;
        try {
            byte[] bytes = Files.readAllBytes(feedFile);
            URI base = uri(url);
            NewsParser.Feed feed = NewsParser.parse(bytes, base, NewsConfig.maxPosts());
            feed = withBodies(feed, base, meta, false);
            current = snapshot(url, feed, longOf(meta, "fetched"), true);
            lastResult = "the copy on disk, fetched " + NewsScreens.ago(current.fetched());
        } catch (IOException | NewsParser.BadFeed | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] News: the copy on disk could not be read: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ HTTP and files

    private static final class Got {
        byte[] bytes = new byte[0];
        boolean notModified;
        String etag = "", lastModified = "";
        String finalUrl;
    }

    private static Got get(String link, String etag, String lastModified, int maxBytes) throws IOException {
        URI uri = uri(link);
        if (uri == null || uri.getScheme() == null) throw new IOException("not a link: " + link);
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        Got got = new Got();
        if (scheme.equals("file")) {
            if (!NewsConfig.allowFile()) throw new IOException("file: links are for tests only");
            Path p = Path.of(uri);
            if (!Files.isRegularFile(p)) throw new IOException("no such file");
            if (Files.size(p) > maxBytes) throw new IOException("over " + maxBytes / 1024 + " KB");
            got.bytes = Files.readAllBytes(p);
            got.finalUrl = link;
            return got;
        }
        if (!scheme.equals("https") && !scheme.equals("http")) throw new IOException("only http and https links are fetched");
        URL url = uri.toURL();
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", userAgent());
            c.setRequestProperty("Accept", "application/feed+json, application/json, application/rss+xml, application/atom+xml, "
                    + "application/xml;q=0.9, text/xml;q=0.9, text/markdown, text/plain;q=0.8, */*;q=0.5");
            if (hop == 0 && !etag.isEmpty()) c.setRequestProperty("If-None-Match", etag);
            if (hop == 0 && !lastModified.isEmpty()) c.setRequestProperty("If-Modified-Since", lastModified);
            try {
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && code != 304) {
                    String to = c.getHeaderField("Location");
                    if (to == null) throw new IOException("a redirect without a place");
                    URL next = new URL(url, to);
                    String ns = next.getProtocol().toLowerCase(Locale.ROOT);
                    if (!ns.equals("https") && !(ns.equals("http") && url.getProtocol().equalsIgnoreCase("http")))
                        throw new IOException("redirected from https to a link that is not https");
                    url = next;
                    continue;
                }
                if (code == 304) {
                    got.notModified = true;
                    got.finalUrl = url.toString();
                    return got;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                long length = c.getContentLengthLong();
                if (length > maxBytes) throw new IOException("over " + maxBytes / 1024 + " KB");
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream(length > 0 ? (int) length : 16384);
                    byte[] buf = new byte[16384];
                    int total = 0, n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > maxBytes) throw new IOException("over " + maxBytes / 1024 + " KB");
                        out.write(buf, 0, n);
                    }
                    got.bytes = out.toByteArray();
                }
                got.etag = header(c, "ETag");
                got.lastModified = header(c, "Last-Modified");
                got.finalUrl = url.toString();
                return got;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("more than " + MAX_REDIRECTS + " redirects");
    }

    private static String header(HttpURLConnection c, String name) {
        String v = c.getHeaderField(name);
        return v == null ? "" : v.length() > 256 ? "" : v;
    }

    private static String userAgent() {
        String v = ModList.get() == null ? "" : ModList.get().getModContainerById(Camafy.MODID).map(m -> m.getModInfo().getVersion().toString()).orElse("");
        return "Camafy-News/" + (v.isEmpty() ? "0" : v) + " (Minecraft server)";
    }

    @Nullable
    static URI uri(@Nullable String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return new URI(s.trim().replace(" ", "%20"));
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    private static String origin(String url) {
        URI u = uri(url);
        if (u == null || u.getHost() == null || u.getScheme() == null) return "";
        String s = u.getScheme().toLowerCase(Locale.ROOT);
        if (!s.equals("https") && !s.equals("http")) return "";
        return s + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "") + "/";
    }

    private static JsonObject readMeta() {
        Path p = dir().resolve("feed-meta.json");
        try {
            if (!Files.isRegularFile(p)) return new JsonObject();
            JsonElement e = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException e) {
            return new JsonObject();
        }
    }

    private static void writeMeta(JsonObject meta) {
        try {
            Files.createDirectories(dir());
            write(dir().resolve("feed-meta.json"), GSON.toJson(meta).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] News: the copy's notes could not be written: {}", e.toString());
        }
    }

    private static void write(Path file, byte[] bytes) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static long longOf(JsonObject o, String key) {
        try {
            return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }
}
