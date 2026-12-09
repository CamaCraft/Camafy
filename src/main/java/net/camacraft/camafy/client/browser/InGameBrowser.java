package net.camacraft.camafy.client.browser;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.browser.rinku.RinkuHost;
import net.minecraft.client.Minecraft;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * The in-game browser (0.1.147): one Chromium page drawn in a screen of the game, on Rinku's browser library (the pack
 * runs Rinku 3 for FancyMenu, so its Chromium is already started with the game; this adds one page while the screen is
 * open, and lets it go when it has been closed for {@code [browser] keepAliveSeconds}). Back, forward, reload, the
 * page's real address with whether it is secure, "Open in my browser" (the system browser) and close; keys, the mouse
 * wheel and text selection go to the page.
 *
 * <p>Library: {@link #open} does nothing until a mod or a link calls it. Links from the game and other mods reach it
 * through the patch {@code browser_links} ({@link LinkRouting}). Only {@code client.browser.rinku} names Rinku's
 * classes, and only once Rinku is known to be loaded.
 */
public final class InGameBrowser {
    public static final String PATCH = "browser_links";

    private static Boolean rinkuLoaded;

    private InGameBrowser() {}

    /** Called once from {@code CamafyClient.init}: the confirm screen's third button, with the patch on. */
    public static void init(IEventBus forge) {
        if (!LinkRouting.patchOn()) return;
        ConfirmLinkButton.init(forge);
        Camafy.LOGGER.info("[Camafy] links open in the in-game browser when Rinku is ready (patch {})", PATCH);
    }

    /** Whether Rinku is installed. */
    public static boolean rinkuLoaded() {
        Boolean loaded = rinkuLoaded;
        if (loaded == null) {
            ModList list = ModList.get();
            loaded = list != null && list.isLoaded("rinku");
            if (list != null) rinkuLoaded = loaded;
        }
        return loaded;
    }

    /** Whether the in-game browser can open a page now (Rinku installed and its Chromium started). */
    public static boolean available() {
        return rinkuLoaded() && RinkuHost.ready();
    }

    /**
     * Opens {@code url} (http, https or about:blank) in the in-game browser, over the screen that is up now (closing
     * the browser goes back to it). Render thread. False when it can't: no Rinku yet, or not a web address.
     */
    public static boolean open(String url) {
        if (!available()) return false;
        if (!"about:blank".equals(url) && !LinkRouting.isWeb(LinkRouting.parse(url))) return false;
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            mc.tell(() -> open(url));
            return true;
        }
        return RinkuHost.openScreen(url, mc.screen);
    }

    /** The address the in-game browser shows, or null when it has no page. */
    @Nullable
    public static String currentAddress() {
        return available() ? RinkuHost.address() : null;
    }

    /** Whether the in-game browser's screen is up. */
    public static boolean isOpen() {
        return rinkuLoaded() && RinkuHost.screenUp();
    }

    /** For tests: the state of the browser in one line (empty without Rinku). */
    public static String describe() {
        return rinkuLoaded() ? RinkuHost.describe() : "";
    }
}
