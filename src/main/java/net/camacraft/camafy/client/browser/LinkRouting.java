package net.camacraft.camafy.client.browser;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.Locale;

/**
 * Where a link goes (patch {@code browser_links}, 0.1.147): the in-game browser, the system browser, or nowhere.
 * The game opens every link through {@code Util.OS.openUrl} (the chat's, a book's and a sign's after the confirm
 * screen, and most mods' menus), FancyMenu through its own {@code WebUtils.openWebLink}; both ask {@link #takeOver}
 * first ({@code mixin.client.browser}). A web page (http, https) opens in the in-game browser, unless it is one of the
 * {@code systemBrowserSites} (payment and sign-in pages) or the in-game browser is not ready (Rinku still starting or
 * failed); an address of {@code blockedSites} opens nowhere. Anything else (mailto:, discord:, a file) goes where it
 * always went. {@link #openInSystemBrowser} sends one link past the routing on purpose.
 */
public final class LinkRouting {
    /** Where a link goes. */
    public enum Route { IN_GAME, SYSTEM, BLOCKED }

    private static final ThreadLocal<Boolean> TO_SYSTEM = new ThreadLocal<>();
    private static int routedInGame;
    private static int routedToSystem;
    private static int blocked;
    @Nullable
    private static String last;
    @Nullable
    private static String lastToSystem;

    private LinkRouting() {}

    /** Whether the patch is on (and not switched off with {@code -Dcamafy.browserLinks=false}). */
    public static boolean patchOn() {
        return Patches.isOn(InGameBrowser.PATCH) && !"false".equals(System.getProperty("camafy.browserLinks"));
    }

    /** The parsed address, or null when it is not one. */
    @Nullable
    public static URI parse(@Nullable String url) {
        if (url == null || url.isBlank()) return null;
        try {
            return new URI(url.trim());
        } catch (Exception e) {
            return null;
        }
    }

    /** Whether the address is a web page (http or https). */
    public static boolean isWeb(@Nullable URI uri) {
        if (uri == null || uri.getScheme() == null) return false;
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        return scheme.equals("http") || scheme.equals("https");
    }

    /** Where the in-game browser's page goes when it leads to {@code url}: stays in the page, or leaves it. */
    public enum PageRoute { STAY, SYSTEM, BLOCKED, OTHER_APP }

    /**
     * Where a navigation of the in-game browser's page goes (a click in it, a redirect, a new window, a typed address):
     * a blocked address nowhere, a payment or sign-in page to the system browser, a link that is not a web page
     * (mailto:, discord:) to the system's handler for it, anything else stays in the page.
     */
    public static PageRoute inPage(@Nullable String url) {
        if (url == null) return PageRoute.STAY;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("about:") || lower.startsWith("data:") || lower.startsWith("blob:") || lower.startsWith("file:")
                || lower.startsWith("mod:") || lower.startsWith("chrome") || lower.startsWith("devtools:")) return PageRoute.STAY;
        URI uri = parse(url);
        if (BrowserSettings.isBlocked(uri)) return PageRoute.BLOCKED;
        if (!isWeb(uri)) return uri == null || uri.getScheme() == null ? PageRoute.STAY : PageRoute.OTHER_APP;
        return BrowserSettings.isSystemSite(uri) ? PageRoute.SYSTEM : PageRoute.STAY;
    }

    /** Where {@code url} goes when a player follows it now. */
    public static Route routeOf(@Nullable String url) {
        URI uri = parse(url);
        if (BrowserSettings.isBlocked(uri)) return Route.BLOCKED;
        if (!patchOn() || !BrowserSettings.openLinksInGame() || !isWeb(uri)) return Route.SYSTEM;
        if (BrowserSettings.isSystemSite(uri)) return Route.SYSTEM;
        if (!InGameBrowser.available()) return Route.SYSTEM;
        return Route.IN_GAME;
    }

    /**
     * Asked by the game and FancyMenu before they hand a link to the system: true when Camafy took it (opened it in
     * the in-game browser or refused it), and the caller must stand down.
     */
    public static boolean takeOver(@Nullable String url) {
        try {
            if (Boolean.TRUE.equals(TO_SYSTEM.get())) {
                TO_SYSTEM.remove();
                if (BrowserSettings.isBlocked(parse(url))) {
                    refuse(url);
                    return true;
                }
                return toSystem(url);
            }
            if (!patchOn()) return false;
            Route route = routeOf(url);
            last = url;
            switch (route) {
                case BLOCKED -> {
                    refuse(url);
                    return true;
                }
                case SYSTEM -> {
                    return toSystem(url);
                }
                default -> {
                    routedInGame++;
                    // the caller may set its own screen right after (the confirm screen's callback goes back to the chat):
                    // the browser opens on the next frame, over whatever screen is up by then
                    Minecraft.getInstance().tell(() -> {
                        if (!InGameBrowser.open(url)) openInSystemBrowser(url);
                    });
                    return true;
                }
            }
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] a link could not be routed, it goes to the system browser: {}", e.toString());
            return false;
        }
    }

    /** A link handed on to the system: counted; with {@code -Dcamafy.browserDryRun=true} (tests) only logged, not opened. */
    private static boolean toSystem(@Nullable String url) {
        routedToSystem++;
        lastToSystem = url;
        if (!"true".equals(System.getProperty("camafy.browserDryRun"))) return false;
        Camafy.LOGGER.info("[Camafy] dry run: the system browser would open {}", url);
        return true;
    }

    /** Opens {@code url} in the system browser, past the routing (the blocked list still holds). */
    public static void openInSystemBrowser(String url) {
        if (BrowserSettings.isBlocked(parse(url))) {
            refuse(url);
            return;
        }
        TO_SYSTEM.set(Boolean.TRUE);
        try {
            Util.getPlatform().openUri(url);
        } finally {
            TO_SYSTEM.remove();
        }
    }

    /**
     * Runs {@code action} (a confirm screen's own "yes") with the next link it opens sent to the system browser; when
     * it opened none, {@code url} is opened there.
     */
    public static void inSystemBrowser(Runnable action, String url) {
        TO_SYSTEM.set(Boolean.TRUE);
        boolean opened;
        try {
            action.run();
        } finally {
            opened = TO_SYSTEM.get() == null;
            TO_SYSTEM.remove();
        }
        if (!opened) openInSystemBrowser(url);
    }

    /** Tells the player a link to a blocked address was not opened. */
    public static void refuse(@Nullable String url) {
        blocked++;
        Camafy.LOGGER.info("[Camafy] a link to a blocked address was not opened: {}", url);
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> SystemToast.addOrUpdate(mc.getToasts(), SystemToast.SystemToastIds.PERIODIC_NOTIFICATION,
                Component.translatableWithFallback("camafy.browser.blocked.title", "Link not opened"),
                Component.translatableWithFallback("camafy.browser.blocked.text", "This pack does not open that address.")));
    }

    /** For tests: links opened in the game, sent to the system, refused; the last one routed, the last sent to the system. */
    public static String counts() {
        return routedInGame + " " + routedToSystem + " " + blocked + " " + last + " " + lastToSystem;
    }
}
