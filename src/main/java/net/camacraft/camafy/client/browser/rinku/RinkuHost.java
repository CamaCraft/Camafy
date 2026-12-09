package net.camacraft.camafy.client.browser.rinku;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.browser.BrowserSettings;
import net.camacraft.camafy.client.browser.LinkRouting;
import de.keksuccino.rinku.Rinku;
import de.keksuccino.rinku.RinkuBrowser;
import de.keksuccino.rinku.RinkuClient;
import de.keksuccino.rinku.listeners.RinkuCursorChangeListener;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefLifeSpanHandler;
import org.cef.handler.CefLoadHandler;
import org.cef.handler.CefLoadHandlerAdapter;
import org.cef.handler.CefRequestHandlerAdapter;
import org.cef.network.CefRequest;
import org.jetbrains.annotations.Nullable;

/**
 * The one page of the in-game browser (0.1.147): a single Rinku browser, made when the screen first opens, reused by
 * every later link, hidden and muted while its screen is closed and closed for good (its page and renderer process let
 * go) {@code [browser] keepAliveSeconds} after. Nothing here runs before the first page: Rinku's own Chromium (started
 * by Rinku with the game) is all that exists until then.
 *
 * <p>What the page does is heard through Rinku's shared client: the address, title, status line, loading state and
 * errors, each for this browser only. Its navigations are checked as links are ({@link LinkRouting}): a payment or
 * sign-in page (or a page a link from it opens in a new window) goes to the system browser, a blocked address nowhere,
 * a new window opens in this page. Chromium calls these back on the render thread (Rinku pumps its message loop there).
 */
public final class RinkuHost {
    @Nullable
    private static RinkuBrowser browser;
    private static boolean handlersAdded;
    @Nullable
    private static CefClient handlersOn;
    private static boolean listening;
    private static boolean screenUp;
    private static long hiddenAt;
    private static int made;
    private static int closed;

    static volatile String address = "";
    static volatile String title = "";
    static volatile String status = "";
    static volatile String error = "";
    static volatile boolean loading;
    static volatile boolean canBack;
    static volatile boolean canForward;
    /** Whether the mouse is over the page (Rinku's cursor is shown only then), and the cursor the page last asked for. */
    static volatile boolean cursorInPage;
    static volatile int lastCursor;

    private RinkuHost() {}

    /** {@code -Dcamafy.browserTrace=true} (tests): every navigation, new window and load of the page in the game log. */
    static boolean trace() {
        return Boolean.getBoolean("camafy.browserTrace");
    }

    private static void trace(String what, Object... args) {
        if (!trace()) return;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof String text && text.length() > 160) args[i] = text.substring(0, 160) + "...";
        }
        Camafy.LOGGER.info("[Camafy] browser trace: " + what, args);
    }

    /**
     * JCEF cancels every new window of a page drawn off-screen before it asks the client (its native
     * {@code OnBeforePopup}), so a target=_blank link or a window.open() did nothing in the game. Each loaded page is
     * given this script: such links and forms open in the same page, and window.open() leads the page there.
     * {@code -Dcamafy.browserSameWindow=false} leaves pages as they are.
     */
    private static final String SAME_WINDOW = "(function(){if(window.__camafySameWindow)return;window.__camafySameWindow=1;"
            + "function own(t){t=(t||'').toLowerCase();return t===''||t==='_self'||t==='_top'||t==='_parent';}"
            + "function fix(e){var n=e.target;while(n&&n.nodeType===1&&n.tagName!=='A'&&n.tagName!=='AREA'&&n.tagName!=='FORM')n=n.parentNode;"
            + "if(n&&n.nodeType===1&&!own(n.getAttribute('target')))n.setAttribute('target','_self');}"
            + "document.addEventListener('click',fix,true);document.addEventListener('auxclick',fix,true);document.addEventListener('submit',fix,true);"
            + "window.open=function(u){if(u!==undefined&&u!==null&&String(u)!==''){location.href=String(u);}return null;};})();";

    static boolean sameWindow() {
        return !"false".equals(System.getProperty("camafy.browserSameWindow"));
    }

    /** Whether Rinku's Chromium has started. */
    public static boolean ready() {
        try {
            return Rinku.isInitialized();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Opens the browser's screen on {@code url} over {@code parent}. Render thread. */
    public static boolean openScreen(String url, @Nullable Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof BrowserScreen open) {
            navigate(url);
            open.addressChanged();
            return true;
        }
        // a confirm screen still up (a mod's answer that does not go back by itself) is not where closing should lead
        if (parent instanceof net.minecraft.client.gui.screens.ConfirmLinkScreen) parent = null;
        if (acquire(url) == null) return false;
        mc.setScreen(new BrowserScreen(parent));
        return true;
    }

    /** The page, made or reused, showing {@code url}. Null when Rinku can't make one. */
    @Nullable
    static RinkuBrowser acquire(String url) {
        if (!ready()) return null;
        RinkuBrowser b = browser;
        if (b != null && b.isValid()) {
            if (!url.equals(address)) navigate(url);
            return b;
        }
        addHandlers();
        error = "";
        status = "";
        title = "";
        address = url;
        try {
            b = Rinku.createBrowser(url, false);
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] the in-game browser could not be made: {}", e.toString());
            return null;
        }
        RinkuCursorChangeListener original = b.getCursorChangeListener();
        b.setCursorChangeListener(id -> {
            lastCursor = id;
            if (cursorInPage && original != null) original.onCursorChange(id);
        });
        browser = b;
        made++;
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener(RinkuHost::onClientTick);
        }
        return b;
    }

    @Nullable
    static RinkuBrowser browser() {
        return browser;
    }

    static void navigate(String url) {
        RinkuBrowser b = browser;
        if (b == null) return;
        error = "";
        address = url;
        b.loadURL(url);
    }

    /** The screen came up: the page is drawn and heard again. */
    static void shown() {
        screenUp = true;
        RinkuBrowser b = browser;
        if (b == null) return;
        b.setWindowVisibility(true);
        b.setAudioMuted(false);
    }

    /** The screen went: the page stops drawing and sounding, and is closed after the keep-alive time. */
    static void hidden() {
        screenUp = false;
        hiddenAt = Util.getMillis();
        RinkuBrowser b = browser;
        if (b == null) return;
        b.setFocus(false);
        b.setAudioMuted(true);
        b.setWindowVisibility(false);
        if (BrowserSettings.keepAliveSeconds() <= 0) close();
    }

    public static boolean screenUp() {
        return screenUp;
    }

    /** Closes the page for good. */
    static void close() {
        RinkuBrowser b = browser;
        browser = null;
        loading = false;
        canBack = false;
        canForward = false;
        if (b == null) return;
        closed++;
        try {
            b.close();
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] the in-game browser did not close cleanly: {}", e.toString());
        }
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || browser == null || screenUp) return;
        if (Util.getMillis() - hiddenAt >= BrowserSettings.keepAliveSeconds() * 1000L) close();
    }

    public static String address() {
        return address;
    }

    /**
     * For tests: made, closed, open now, screen up, loading, downloads refused (the page's, all Rinku pages'), the last
     * load error, address, title.
     */
    public static String describe() {
        RinkuBrowser b = browser;
        return "made=" + made + " closed=" + closed + " open=" + (b != null) + " screen=" + screenUp + " loading=" + loading
                + " downloadsRefused=" + downloadsRefused + " allDownloadsRefused=" + RinkuDownloads.refused()
                + " texture=" + (b != null && b.isTextureReady()) + " error=" + error + " address=" + address + " title=" + title;
    }

    private static boolean ours(@Nullable CefBrowser b) {
        return b != null && b == browser;
    }

    /** What the page says and does: added once to Rinku's client (its handlers serve every Rinku browser). */
    private static void addHandlers() {
        RinkuClient client = Rinku.getClient();
        CefClient handle = client.getHandle();
        if (handlersAdded && handle == handlersOn) return;
        handlersAdded = true;
        handlersOn = handle;
        // a download crashed the game (Rinku answers one with a Save dialog an off-screen page can't show): the page
        // refuses them, with or without the patch rinku_downloads (which does it from Rinku's start, for every page)
        if (!"false".equals(System.getProperty("camafy.rinkuDownloads"))) RinkuDownloads.refuse();
        client.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override
            public void onAddressChange(CefBrowser b, CefFrame frame, String url) {
                if (ours(b) && frame != null && frame.isMain() && url != null) {
                    address = url;
                    trace("address {}", url);
                }
            }

            @Override
            public void onTitleChange(CefBrowser b, String t) {
                if (ours(b)) title = t == null ? "" : t;
            }

            @Override
            public void onStatusMessage(CefBrowser b, String value) {
                if (ours(b)) status = value == null ? "" : value;
            }
        });
        client.addLoadHandler(new CefLoadHandlerAdapter() {
            @Override
            public void onLoadingStateChange(CefBrowser b, boolean isLoading, boolean back, boolean forward) {
                if (!ours(b)) return;
                loading = isLoading;
                canBack = back;
                canForward = forward;
                if (isLoading) error = "";
            }

            @Override
            public void onLoadStart(CefBrowser b, CefFrame frame, org.cef.network.CefRequest.TransitionType transition) {
                if (ours(b) && frame != null && frame.isMain()) trace("load start {} ({})", frame.getURL(), transition);
            }

            @Override
            public void onLoadEnd(CefBrowser b, CefFrame frame, int status) {
                if (!ours(b) || frame == null || !frame.isMain()) return;
                trace("load end {} ({}), same-window script {}", frame.getURL(), status, sameWindow());
                if (sameWindow()) b.executeJavaScript(SAME_WINDOW, frame.getURL(), 0);
            }

            @Override
            public void onLoadError(CefBrowser b, CefFrame frame, CefLoadHandler.ErrorCode code, String text, String url) {
                if (ours(b) && frame != null && frame.isMain()) trace("load error {} {} ({})", url, code, text);
                if (!ours(b) || frame == null || !frame.isMain() || code == CefLoadHandler.ErrorCode.ERR_ABORTED) return;
                error = (text == null || text.isBlank() ? String.valueOf(code) : text) + (url == null ? "" : " (" + url + ")");
                // Chromium's error page sends no address change: without this, back or forward onto a page that
                // failed kept the address of the page before it
                if (url != null && !url.isBlank()) address = url;
            }
        });
        // a new window (target=_blank, window.open) opens in the page instead; the other Rinku browsers keep the default
        handle.addLifeSpanHandler(new CefLifeSpanHandler() {
            @Override
            public boolean onBeforePopup(CefBrowser b, CefFrame frame, String url, String frameName) {
                trace("new window {} (ours {})", url, ours(b));
                if (!ours(b)) return false;
                Minecraft.getInstance().tell(() -> follow(url));
                return true;
            }

            @Override
            public void onAfterCreated(CefBrowser b) {
            }

            @Override
            public void onAfterParentChanged(CefBrowser b) {
            }

            @Override
            public boolean doClose(CefBrowser b) {
                return b.doClose();
            }

            @Override
            public void onBeforeClose(CefBrowser b) {
            }
        });
        // a page leading the browser to a payment, sign-in or blocked address, or to another app (mailto:, discord:)
        handle.addRequestHandler(new CefRequestHandlerAdapter() {
            @Override
            public boolean onBeforeBrowse(CefBrowser b, CefFrame frame, CefRequest request, boolean userGesture, boolean redirect) {
                if (!ours(b) || frame == null || !frame.isMain() || request == null) return false;
                String url = request.getURL();
                LinkRouting.PageRoute route = LinkRouting.inPage(url);
                trace("navigation {} (gesture {}, redirect {}): {}, {}", url, userGesture, redirect, route,
                        route == LinkRouting.PageRoute.STAY ? "stays" : "cancelled here");
                if (route == LinkRouting.PageRoute.STAY) return false;
                Minecraft.getInstance().tell(() -> leave(url, route));
                return true;
            }

            // a middle or ctrl click asks for another tab: the same page takes it
            @Override
            public boolean onOpenURLFromTab(CefBrowser b, CefFrame frame, String url, boolean userGesture) {
                trace("open in another tab {} (gesture {}, ours {})", url, userGesture, ours(b));
                if (!ours(b) || url == null) return false;
                Minecraft.getInstance().tell(() -> follow(url));
                return true;
            }
        });
    }

    /** The page was led away from the game: to the system browser, another app, or nowhere. */
    private static void leave(String url, LinkRouting.PageRoute route) {
        switch (route) {
            case BLOCKED -> LinkRouting.refuse(url);
            case SYSTEM -> {
                LinkRouting.openInSystemBrowser(url);
                notice(url);
            }
            case OTHER_APP -> LinkRouting.openInSystemBrowser(url);
            default -> navigate(url);
        }
    }

    /** "Opened in your browser: host" or "Download blocked: file", shown on the screen for a few seconds. */
    static volatile String notice = "";
    static volatile boolean noticeDownload;
    static volatile long noticeAt;

    private static void notice(String url) {
        java.net.URI uri = LinkRouting.parse(url);
        noticeDownload = false;
        notice = uri == null || uri.getHost() == null ? url : uri.getHost();
        noticeAt = Util.getMillis();
    }

    /** A download of the page was refused ({@link RinkuDownloads}): the screen names it. Any thread. */
    static void downloadRefused(@Nullable CefBrowser b, String name) {
        if (!ours(b)) return;
        downloadsRefused++;
        trace("download refused {}", name);
        noticeDownload = true;
        notice = name;
        noticeAt = Util.getMillis();
    }

    private static volatile int downloadsRefused;

    /** A new window's address, checked as a navigation of the page is. */
    private static void follow(String url) {
        leave(url, LinkRouting.inPage(url));
    }
}
