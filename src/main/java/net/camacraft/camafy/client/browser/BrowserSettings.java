package net.camacraft.camafy.client.browser;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Section {@code [browser]} of {@code camafy-client.toml} (0.1.147): whether links open in the in-game browser, the
 * addresses always sent to the system browser and the addresses never opened at all, and how long the closed browser
 * is kept before its page and memory are let go. Read live; the lists are parsed again only when they change.
 *
 * <p>An address in a list is {@code host}, {@code host/path} or {@code * /path} (written without the space): a host
 * matches itself and every subdomain ({@code paypal.com} takes {@code www.paypal.com}), a path matches what starts
 * with it, and {@code *} stands for any host. A leading {@code *.} on a host and the scheme are ignored.
 */
public final class BrowserSettings {
    /** Payment and sign-in pages: the player sees their own browser's address bar and padlock there. */
    public static final List<String> DEFAULT_SYSTEM_SITES = List.of(
            "paypal.com", "paypal.me", "stripe.com", "checkout.tebex.io", "pay.tebex.io", "*/checkout",
            "accounts.google.com", "login.microsoftonline.com", "login.live.com", "account.microsoft.com", "appleid.apple.com",
            "discord.com/oauth2", "discord.com/api/oauth2", "discord.com/login", "github.com/login", "id.twitch.tv",
            "steamcommunity.com/openid", "store.steampowered.com/login");

    private static ForgeConfigSpec.BooleanValue OPEN_LINKS_IN_GAME;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> SYSTEM_SITES;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> BLOCKED_SITES;
    private static ForgeConfigSpec.IntValue KEEP_ALIVE_SECONDS;

    private static List<? extends String> systemSource;
    private static List<Site> system = List.of();
    private static List<? extends String> blockedSource;
    private static List<Site> blocked = List.of();

    private BrowserSettings() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("The in-game browser (needs Rinku) and the links it opens (patch browser_links).").push("browser");
        OPEN_LINKS_IN_GAME = b.comment("Links clicked in the chat, books, signs, menus and other mods' screens open in the in-game browser",
                        "instead of the system browser (the confirm screen still asks first, and offers \"Open in my browser\").",
                        "Links that are not web pages (mailto:, discord:, files) go where they always went.")
                .define("openLinksInGame", true);
        SYSTEM_SITES = b.comment("Addresses always opened in the system browser, also when the in-game browser is led there by a page:",
                        "payment and sign-in pages, where the player should see their own browser's address bar and padlock.",
                        "\"host\" matches the host and its subdomains, \"host/path\" pages under that path, \"*/path\" that path on any host.")
                .defineListAllowEmpty(List.of("systemBrowserSites"), () -> DEFAULT_SYSTEM_SITES, o -> o instanceof String);
        BLOCKED_SITES = b.comment("Addresses never opened at all, neither in the game nor in the system browser (same form as above).")
                .defineListAllowEmpty(List.of("blockedSites"), List::of, o -> o instanceof String);
        KEEP_ALIVE_SECONDS = b.comment("How long the closed browser keeps its page (hidden, muted) before it is closed and its memory let go;",
                        "reopened within that time it shows the same page at once. 0 closes it with the screen.")
                .defineInRange("keepAliveSeconds", 30, 0, 3600);
        b.pop();
    }

    /** {@code openLinksInGame}, default true. */
    public static boolean openLinksInGame() {
        return OPEN_LINKS_IN_GAME == null || ConfigUtil.getOr(OPEN_LINKS_IN_GAME, true);
    }

    /** {@code keepAliveSeconds}, default 30; {@code -Dcamafy.browserKeepAliveSeconds} overrides it (tests). */
    public static int keepAliveSeconds() {
        String forced = System.getProperty("camafy.browserKeepAliveSeconds");
        if (forced != null) {
            try {
                return Math.max(0, Integer.parseInt(forced.trim()));
            } catch (NumberFormatException ignored) {
                // fall through to the file
            }
        }
        return KEEP_ALIVE_SECONDS == null ? 30 : ConfigUtil.getOr(KEEP_ALIVE_SECONDS, 30);
    }

    /** Whether the address is one of {@code systemBrowserSites}. */
    public static boolean isSystemSite(@Nullable URI uri) {
        List<? extends String> source = SYSTEM_SITES == null ? DEFAULT_SYSTEM_SITES : ConfigUtil.getOr(SYSTEM_SITES, DEFAULT_SYSTEM_SITES);
        if (source != systemSource) {
            system = parse(source);
            systemSource = source;
        }
        return matches(system, uri);
    }

    /** Whether the address is one of {@code blockedSites}. */
    public static boolean isBlocked(@Nullable URI uri) {
        List<? extends String> source = BLOCKED_SITES == null ? List.of() : ConfigUtil.getOr(BLOCKED_SITES, List.of());
        if (source != blockedSource) {
            blocked = parse(source);
            blockedSource = source;
        }
        return matches(blocked, uri);
    }

    /** One list entry: a host (null: any) and a path prefix (empty: any). */
    record Site(@Nullable String host, String path) {
        boolean matches(String uriHost, String uriPath) {
            if (host != null && !(uriHost.equals(host) || uriHost.endsWith("." + host))) return false;
            return path.isEmpty() || uriPath.startsWith(path);
        }
    }

    static List<Site> parse(List<? extends String> entries) {
        List<Site> out = new ArrayList<>();
        for (String raw : entries) {
            if (raw == null) continue;
            String s = raw.trim().toLowerCase(Locale.ROOT);
            int scheme = s.indexOf("://");
            if (scheme >= 0) s = s.substring(scheme + 3);
            if (s.isEmpty()) continue;
            int slash = s.indexOf('/');
            String host = slash < 0 ? s : s.substring(0, slash);
            String path = slash < 0 ? "" : s.substring(slash);
            if (host.startsWith("*.")) host = host.substring(2);
            int port = host.indexOf(':');
            if (port >= 0) host = host.substring(0, port);
            if (host.startsWith("www.")) host = host.substring(4);
            if (path.equals("/")) path = "";
            out.add(new Site(host.equals("*") || host.isEmpty() ? null : host, path));
        }
        return List.copyOf(out);
    }

    static boolean matches(List<Site> sites, @Nullable URI uri) {
        if (uri == null || sites.isEmpty() || uri.getHost() == null) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        String path = uri.getRawPath() == null ? "" : uri.getRawPath().toLowerCase(Locale.ROOT);
        for (Site site : sites) if (site.matches(host, path)) return true;
        return false;
    }
}
