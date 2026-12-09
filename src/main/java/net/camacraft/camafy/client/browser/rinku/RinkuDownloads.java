package net.camacraft.camafy.client.browser.rinku;

import de.keksuccino.rinku.Rinku;
import de.keksuccino.rinku.RinkuClient;
import net.camacraft.camafy.Camafy;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.cef.browser.CefBrowser;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.handler.CefDownloadHandler;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Rinku's pages refuse every download (0.1.150, patch {@code rinku_downloads}). Rinku 3.0.4 answers a download no
 * handler takes with Chromium's Save dialog ({@code Continue("", true)}), which a page drawn off-screen can't show: the
 * game died in native code on the next pump of Chromium's message loop (2026-12-09, a spark profile's "download" in the
 * in-game browser; {@code EXCEPTION_ACCESS_VIOLATION} on the {@code JCEF-Lifecycle} thread, the file's path in the
 * registers). Rinku keeps one download handler for all its pages (the first one added), so this one serves the in-game
 * browser and FancyMenu's browser elements alike: {@code canDownload} says no before a download starts, a download that
 * reaches {@code onBeforeDownload} is never continued (Chromium cancels it when the callback is let go), and one that is
 * under way anyway is cancelled. A download refused in the in-game browser's page names its file on the screen's
 * bottom line.
 */
public final class RinkuDownloads {
    private static final AtomicInteger REFUSED = new AtomicInteger();
    @Nullable
    private static volatile RinkuClient refusingOn;
    private static boolean listening;

    private RinkuDownloads() {}

    /**
     * Refuses downloads from Rinku's start on: added to Rinku's client as soon as it exists, and again to a new client
     * if Rinku is started over. One volatile read per client tick.
     */
    public static void init() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.addListener(RinkuDownloads::onClientTick);
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        boolean ready;
        try {
            ready = Rinku.isInitialized();
        } catch (Throwable t) {
            return;
        }
        if (ready) refuse();
    }

    /** Adds the refusing handler to Rinku's client now (once per client). Any thread. */
    public static void refuse() {
        RinkuClient client;
        try {
            client = Rinku.getClient();
        } catch (Throwable t) {
            return;
        }
        if (client == null || client == refusingOn) return;
        refusingOn = client;
        client.addDownloadHandler(HANDLER);
        // Rinku keeps the first handler added: say so when another mod's came first
        boolean ours;
        try {
            ours = !client.canDownload(null, "about:blank", "GET");
        } catch (Throwable t) {
            ours = false;
        }
        if (ours) {
            Camafy.LOGGER.info("[Camafy] Rinku's pages refuse every download (patch rinku_downloads)");
        } else {
            Camafy.LOGGER.warn("[Camafy] Rinku already has another mod's download handler, so its pages' downloads are not refused "
                    + "(patch rinku_downloads); a download there may crash the game");
        }
    }

    /** Downloads refused so far (the harness reads it). */
    public static int refused() {
        return REFUSED.get();
    }

    private static final CefDownloadHandler HANDLER = new CefDownloadHandler() {
        @Override
        public boolean canDownload(CefBrowser browser, String url, String method) {
            if (browser != null) refused(browser, url, null, "before it started");
            return false;
        }

        @Override
        public boolean onBeforeDownloadWithDecision(CefBrowser browser, CefDownloadItem item, String suggestedName,
                                                    CefBeforeDownloadCallback callback) {
            // handled, never continued: Chromium cancels the download when the callback is released after this call
            refused(browser, item == null ? null : item.getURL(), suggestedName, "at its start");
            return true;
        }

        @Override
        public void onDownloadUpdated(CefBrowser browser, CefDownloadItem item, CefDownloadItemCallback callback) {
            if (item != null && callback != null && item.isInProgress() && !item.isCanceled()) {
                callback.cancel();
                refused(browser, item.getURL(), item.getSuggestedFileName(), "under way");
            }
        }
    };

    private static void refused(@Nullable CefBrowser browser, @Nullable String url, @Nullable String suggestedName, String when) {
        int n = REFUSED.incrementAndGet();
        String name = fileName(url, suggestedName);
        if (n <= 20 || n % 100 == 0) {
            Camafy.LOGGER.info("[Camafy] a download in a Rinku page was refused {}: {} ({}; {} so far, patch rinku_downloads)",
                    when, name, shorten(url), n);
        }
        RinkuHost.downloadRefused(browser, name);
    }

    /**
     * What the player knows the download as: the name the page gave, else the address's file, else its site (a blob's
     * is the page's), else "a file" (a data: address, a blob of a page without a site).
     */
    static String fileName(@Nullable String url, @Nullable String suggestedName) {
        if (suggestedName != null && !suggestedName.isBlank()) return suggestedName;
        if (url == null || url.isBlank()) return "a file";
        boolean blob = url.regionMatches(true, 0, "blob:", 0, 5);
        String address = blob ? url.substring(5) : url;
        try {
            URI uri = URI.create(address);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return "a file";
            String path = uri.getPath();
            if (!blob && path != null) {
                String last = path.substring(path.lastIndexOf('/') + 1);
                if (last.contains(".")) return last;
            }
            if (uri.getHost() != null) return uri.getHost();
        } catch (IllegalArgumentException ignored) {
        }
        return "a file";
    }

    private static String shorten(@Nullable String url) {
        if (url == null) return "";
        return url.length() > 160 ? url.substring(0, 160) + "..." : url;
    }
}
