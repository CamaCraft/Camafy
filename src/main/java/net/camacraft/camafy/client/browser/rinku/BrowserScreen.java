package net.camacraft.camafy.client.browser.rinku;

import de.keksuccino.rinku.RinkuBrowser;
import net.camacraft.camafy.client.browser.LinkRouting;
import net.camacraft.camafy.client.cursor.CursorShapes;
import net.camacraft.camafy.client.gui.theme.DashboardTheme;
import net.camacraft.camafy.client.gui.theme.ThemedButton;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.cef.misc.CefCursorType;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.net.URI;
import java.util.Locale;

/**
 * The in-game browser's screen (0.1.147): a bar with back, forward, reload, the page's real address with a padlock
 * (green for https, red for http) and "Open in my browser", and the page under it filling the screen. The bar scales
 * with the GUI; the page is drawn at the window's own pixels (Ctrl and the wheel or Ctrl +/- zoom it). Clicks, drags
 * (text selection), the wheel, keys and typed text go to the page while it has the focus; Ctrl+L or a click on the
 * address takes the focus to the address, Enter goes there, Escape closes the screen. Closing goes back to the screen
 * it was opened over; the page is then hidden and muted ({@link RinkuHost#hidden}).
 */
public final class BrowserScreen extends Screen implements CursorShapes.OwnCursor {
    private static final int BAR = 24;
    private static final int GAP = 2;
    private static final int LOCK_W = 12;
    private static final long NOTICE_MS = 4000;

    @Nullable
    private final Screen parent;
    private ThemedButton back;
    private ThemedButton forward;
    private ThemedButton reload;
    private ThemedButton openOutside;
    private ThemedButton close;
    private EditBox addressBox;
    private int pageX, pageY, pageW, pageH;
    private boolean lastLoading;
    private int pressedButtons;
    private String shownAddress = "";
    private int fieldX, fieldW;

    BrowserScreen(@Nullable Screen parent) {
        super(Component.translatableWithFallback("camafy.browser.title", "Browser"));
        this.parent = parent;
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        int right = width - GAP;
        close = addRenderableWidget(ThemedButton.of(Component.literal("×"), right - 20, GAP, 20, 20, b -> onClose())
                .tooltip(Component.translatableWithFallback("camafy.browser.close", "Close")));
        right -= 20 + GAP;
        Component outside = Component.translatableWithFallback("camafy.browser.open_in_system", "Open in my browser");
        int outsideW = Math.min(font.width(outside) + 12, Math.max(40, width / 4));
        openOutside = addRenderableWidget(ThemedButton.of(outside, right - outsideW, GAP, outsideW, 20, b -> openInSystemBrowser())
                .tooltip(Component.translatableWithFallback("camafy.browser.open_in_system.tip", "Open this page in the browser of your computer")));
        right -= outsideW + GAP;
        back = addRenderableWidget(ThemedButton.of(Component.literal("<"), GAP, GAP, 20, 20, b -> {
            RinkuBrowser browser = RinkuHost.browser();
            if (browser != null && browser.canGoBack()) browser.goBack();
        }).tooltip(Component.translatableWithFallback("camafy.browser.back", "Back (Alt+Left)")));
        forward = addRenderableWidget(ThemedButton.of(Component.literal(">"), GAP + 22, GAP, 20, 20, b -> {
            RinkuBrowser browser = RinkuHost.browser();
            if (browser != null && browser.canGoForward()) browser.goForward();
        }).tooltip(Component.translatableWithFallback("camafy.browser.forward", "Forward (Alt+Right)")));
        reload = addRenderableWidget(ThemedButton.of(Component.literal("↻"), GAP + 44, GAP, 20, 20, b -> reloadOrStop())
                .tooltip(Component.translatableWithFallback("camafy.browser.reload", "Reload (F5)")));
        fieldX = GAP + 66 + 2;
        fieldW = Math.max(60, right - fieldX);
        int boxX = fieldX + 4 + LOCK_W;
        addressBox = new EditBox(font, boxX, GAP + 6, Math.max(40, fieldX + fieldW - 4 - boxX), 12,
                Component.translatableWithFallback("camafy.browser.address", "Address"));
        addressBox.setBordered(false);
        addressBox.setMaxLength(4096);
        addressBox.setTextColor(0xE8E8EC);
        addRenderableWidget(addressBox);
        pageX = 0;
        pageY = BAR + 1;
        pageW = Math.max(1, width);
        pageH = Math.max(1, height - pageY);
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null) {
            double scale = minecraft.getWindow().getGuiScale();
            browser.resize(Math.max(1, (int) Math.round(pageW * scale)), Math.max(1, (int) Math.round(pageH * scale)));
        }
        RinkuHost.shown();
        shownAddress = "";
        lastLoading = !RinkuHost.loading;
        refresh();
        focusPage();
    }

    @Override
    public void resize(Minecraft mc, int w, int h) {
        String typed = addressBox != null && addressBox.isFocused() ? addressBox.getValue() : null;
        super.resize(mc, w, h);
        if (typed != null) {
            addressBox.setValue(typed);
            focusAddress();
        }
    }

    // ------------------------------------------------------------------ state

    @Override
    public void tick() {
        addressBox.tick();
        refresh();
    }

    /** The address and the buttons follow the page (the address only while the player is not typing one). */
    private void refresh() {
        RinkuBrowser browser = RinkuHost.browser();
        back.active = browser != null && RinkuHost.canBack;
        forward.active = browser != null && RinkuHost.canForward;
        boolean loading = RinkuHost.loading;
        if (loading != lastLoading) {
            lastLoading = loading;
            reload.setMessage(Component.literal(loading ? "×" : "↻"));
            reload.setTooltip(Tooltip.create(loading ? Component.translatableWithFallback("camafy.browser.stop", "Stop")
                    : Component.translatableWithFallback("camafy.browser.reload", "Reload (F5)")));
        }
        String address = RinkuHost.address;
        if (!addressBox.isFocused() && !address.equals(shownAddress)) {
            shownAddress = address;
            addressBox.setValue(address);
            addressBox.moveCursorToStart();
        }
    }

    /** A link was opened while the screen was up: the address shows it at once. */
    void addressChanged() {
        shownAddress = "";
        if (addressBox != null) {
            addressBox.setFocused(false);
            refresh();
        }
        focusPage();
    }

    private void reloadOrStop() {
        RinkuBrowser browser = RinkuHost.browser();
        if (browser == null) return;
        if (RinkuHost.loading) browser.stopLoad();
        else browser.reload();
    }

    private void openInSystemBrowser() {
        String address = RinkuHost.address;
        if (LinkRouting.isWeb(LinkRouting.parse(address))) LinkRouting.openInSystemBrowser(address);
        onClose();
    }

    private void go(String typed) {
        String url = typed.trim();
        if (url.isEmpty()) return;
        if (!url.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) url = "https://" + url;
        LinkRouting.PageRoute route = LinkRouting.inPage(url);
        if (route == LinkRouting.PageRoute.STAY) RinkuHost.navigate(url);
        else if (route == LinkRouting.PageRoute.BLOCKED) LinkRouting.refuse(url);
        else LinkRouting.openInSystemBrowser(url);
        shownAddress = "";
        focusPage();
    }

    /** Whether the player is typing an address (keys go to the page otherwise). */
    private boolean typingAddress() {
        return addressBox != null && addressBox.isFocused();
    }

    private void focusPage() {
        if (addressBox != null) addressBox.setFocused(false);
        setFocused(null);
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null) browser.setFocus(true);
    }

    private void focusAddress() {
        setFocused(addressBox);
        addressBox.setFocused(true);
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null) browser.setFocus(false);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        RinkuHost.cursorInPage = false;
        setWindowCursor(0L);
        RinkuHost.hidden();
        super.removed();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, BAR, DashboardTheme.HEADER);
        g.fill(0, BAR, width, BAR + 1, DashboardTheme.LINE);
        drawPage(g);
        g.fill(fieldX, GAP, fieldX + fieldW, GAP + 20, addressBox.isFocused() ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.FIELD_EDGE);
        g.fill(fieldX + 1, GAP + 1, fieldX + fieldW - 1, GAP + 19, DashboardTheme.FIELD);
        drawLock(g, fieldX + 2, GAP + 4);
        super.render(g, mouseX, mouseY, partialTick);
        drawLoading(g);
        drawStatus(g);
        updateCursor(mouseX, mouseY);
        if (mouseX >= fieldX && mouseX < addressBox.getX() && mouseY >= GAP && mouseY < GAP + 20) {
            g.renderTooltip(font, lockText(), mouseX, mouseY);
        }
    }

    private void drawPage(GuiGraphics g) {
        RinkuBrowser browser = RinkuHost.browser();
        ResourceLocation texture = browser == null ? null : browser.getTextureIdentifier();
        if (texture == null) {
            g.fill(pageX, pageY, pageX + pageW, pageY + pageH, 0xFFFFFFFF);
            g.drawCenteredString(font, Component.translatableWithFallback("camafy.browser.loading", "Loading…"),
                    pageX + pageW / 2, pageY + pageH / 2 - 4, 0xFF808080);
        } else {
            g.blit(texture, pageX, pageY, 0f, 0f, pageW, pageH, pageW, pageH);
        }
        String error = RinkuHost.error;
        if (!error.isEmpty() && !RinkuHost.loading) {
            int w = Math.min(pageW - 20, 320);
            int x = pageX + (pageW - w) / 2, y = pageY + pageH / 3;
            DashboardTheme.panel(g, x, y, w, 40);
            g.drawString(font, Component.translatableWithFallback("camafy.browser.error", "This page could not be loaded."), x + 8, y + 8, DashboardTheme.BAD, false);
            g.drawString(font, font.plainSubstrByWidth(error, w - 16), x + 8, y + 22, DashboardTheme.MUTED, false);
        }
    }

    /** Green closed padlock for https, red open one for http, a grey dot for anything else. */
    private void drawLock(GuiGraphics g, int x, int y) {
        URI uri = LinkRouting.parse(RinkuHost.address);
        String scheme = uri == null || uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (scheme.equals("https") || scheme.equals("http")) {
            boolean secure = scheme.equals("https");
            int c = secure ? DashboardTheme.GOOD : DashboardTheme.BAD;
            int bx = x + 2, by = y + 5;
            g.fill(bx, by, bx + 8, by + 6, c); // body
            g.fill(bx + 3, by + 2, bx + 5, by + 4, DashboardTheme.HEADER); // keyhole
            int sx = bx + 1, sy = by - 4;
            g.fill(sx, sy, sx + 6, sy + 1, c); // shackle top
            g.fill(sx, sy, sx + 1, by, c); // left leg
            if (secure) g.fill(sx + 5, sy, sx + 6, by, c); // right leg closed
            else g.fill(sx + 5, sy, sx + 6, sy + 2, c); // open
        } else {
            g.fill(x + 4, y + 4, x + 8, y + 8, DashboardTheme.MUTED);
        }
    }

    private Component lockText() {
        URI uri = LinkRouting.parse(RinkuHost.address);
        String scheme = uri == null || uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (scheme.equals("https")) return Component.translatableWithFallback("camafy.browser.secure", "Secure connection (https)");
        if (scheme.equals("http")) return Component.translatableWithFallback("camafy.browser.not_secure", "Not secure: this page is not encrypted (http)");
        return Component.translatableWithFallback("camafy.browser.local", "Not a web page");
    }

    private void drawLoading(GuiGraphics g) {
        if (!RinkuHost.loading) return;
        int y = BAR - 2;
        g.fill(0, y, width, BAR, 0x40000000);
        int seg = Math.max(30, width / 5);
        int travel = width + seg;
        int at = (int) (Util.getMillis() / 4 % travel) - seg;
        g.fill(Math.max(0, at), y, Math.min(width, at + seg), BAR, DashboardTheme.ACCENT);
    }

    private void drawStatus(GuiGraphics g) {
        String text = RinkuHost.status;
        if (Util.getMillis() - RinkuHost.noticeAt < NOTICE_MS && !RinkuHost.notice.isEmpty()) {
            text = RinkuHost.noticeDownload
                    ? Component.translatableWithFallback("camafy.browser.download_blocked", "Downloads are blocked in the game: %s", RinkuHost.notice).getString()
                    : Component.translatableWithFallback("camafy.browser.opened_outside", "Opened in your browser: %s", RinkuHost.notice).getString();
        }
        if (text == null || text.isEmpty()) return;
        String line = font.plainSubstrByWidth(text, Math.max(20, pageW - 12));
        int w = font.width(line) + 8;
        int y = pageY + pageH - 12;
        g.fill(pageX, y, pageX + w, pageY + pageH, 0xE0121318);
        g.drawString(font, line, pageX + 4, y + 2, DashboardTheme.TEXT, false);
    }

    // ------------------------------------------------------------------ the cursor

    /** Over the page the page's cursor (Rinku sets it), elsewhere the arrow. */
    private void updateCursor(int mouseX, int mouseY) {
        boolean inPage = inPage(mouseX, mouseY) && getChildAt(mouseX, mouseY).isEmpty();
        if (inPage == RinkuHost.cursorInPage) return;
        RinkuHost.cursorInPage = inPage;
        if (inPage) {
            RinkuBrowser browser = RinkuHost.browser();
            if (browser != null) browser.setCursor(CefCursorType.fromId(RinkuHost.lastCursor));
        } else {
            setWindowCursor(0L);
        }
    }

    private void setWindowCursor(long cursor) {
        long window = Minecraft.getInstance().getWindow().getWindow();
        GLFW.glfwSetCursor(window, cursor);
    }

    // ------------------------------------------------------------------ input

    private boolean inPage(double x, double y) {
        return x >= pageX && y >= pageY && x < pageX + pageW && y < pageY + pageH;
    }

    private int px(double x) {
        double scale = minecraft.getWindow().getGuiScale();
        return (int) Math.round((Math.max(pageX, Math.min(pageX + pageW - 1, x)) - pageX) * scale);
    }

    private int py(double y) {
        double scale = minecraft.getWindow().getGuiScale();
        return (int) Math.round((Math.max(pageY, Math.min(pageY + pageH - 1, y)) - pageY) * scale);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (inPage(x, y) && getChildAt(x, y).isEmpty()) {
            RinkuBrowser browser = RinkuHost.browser();
            if (browser == null) return false;
            if (typingAddress()) focusPage();
            pressedButtons |= 1 << button;
            browser.sendMousePress(px(x), py(y), button);
            if (RinkuHost.trace()) net.camacraft.camafy.Camafy.LOGGER.info("[Camafy] browser trace: press {} at {} {} (screen {} {}, scale {})",
                    button, px(x), py(y), x, y, minecraft.getWindow().getGuiScale());
            return true;
        }
        boolean handled = super.mouseClicked(x, y, button);
        if (getFocused() == addressBox) focusAddress();
        return handled;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if ((pressedButtons & (1 << button)) != 0) {
            pressedButtons &= ~(1 << button);
            RinkuBrowser browser = RinkuHost.browser();
            if (browser != null) browser.sendMouseRelease(px(x), py(y), button);
            if (RinkuHost.trace()) net.camacraft.camafy.Camafy.LOGGER.info("[Camafy] browser trace: release {} at {} {}", button, px(x), py(y));
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public void mouseMoved(double x, double y) {
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null && (inPage(x, y) || pressedButtons != 0)) browser.sendMouseMove(px(x), py(y));
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if ((pressedButtons & (1 << button)) != 0) return true; // the page had the press: mouseMoved sent the move
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null && inPage(x, y)) {
            browser.sendMouseWheel(px(x), py(y), delta, hasControlDown() ? GLFW.GLFW_MOD_CONTROL : 0);
            return true;
        }
        return super.mouseScrolled(x, y, delta);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (typingAddress()) {
                shownAddress = "";
                focusPage();
                refresh();
                return true;
            }
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_L && (mods & GLFW.GLFW_MOD_CONTROL) != 0) {
            focusAddress();
            addressBox.moveCursorToEnd();
            addressBox.setHighlightPos(0);
            return true;
        }
        if (key == GLFW.GLFW_KEY_F5) {
            RinkuBrowser browser = RinkuHost.browser();
            if (browser != null) browser.reload();
            return true;
        }
        if (typingAddress()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                go(addressBox.getValue());
                return true;
            }
            return addressBox.keyPressed(key, scan, mods) || super.keyPressed(key, scan, mods);
        }
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null) {
            browser.sendKeyPress(key, scan, mods);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        RinkuBrowser browser = RinkuHost.browser();
        if (!typingAddress() && browser != null) {
            browser.sendKeyRelease(key, scan, mods);
            return true;
        }
        return super.keyReleased(key, scan, mods);
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (typingAddress()) return addressBox.charTyped(c, mods);
        RinkuBrowser browser = RinkuHost.browser();
        if (browser != null && c != 0) {
            browser.sendKeyTyped(c, mods);
            return true;
        }
        return false;
    }
}
