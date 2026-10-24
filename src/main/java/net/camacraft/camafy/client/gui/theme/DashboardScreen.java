package net.camacraft.camafy.client.gui.theme;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * The CamaCraft dashboard as a screen to build on (the layout of CamaCraft Frontiers' faction dashboard): a centred
 * panel up to 480 x 300, a 50-pixel header with an accent stripe, a bold title, a subtitle and a chip at its right, a
 * row of tabs along its bottom with room for one button at the row's right end, a list area, a 20-pixel footer row for
 * buttons, a flash line for a few seconds' message, and a modal for confirmations and one-line prompts. A subclass
 * says what the tabs are and builds and draws each one; everything else is here. Since 0.1.44.
 *
 * <p>Widgets are rebuilt from scratch by {@link #rebuild()} (call it after anything the buttons depend on changes);
 * a subclass adds its own in {@link #buildTab} with {@link #add}. Scroll offsets are kept per tab ({@link #scroll}).
 */
public abstract class DashboardScreen extends Screen {
    protected int left, top, panelWidth, panelHeight;
    /** Where a tab's content starts and the list area ends (the footer row sits below it). */
    protected int listTop, listBottom, footer;
    protected int tab;
    protected final double[] scroll;
    @Nullable
    private final Screen parent;

    @Nullable
    private Component modalText;
    @Nullable
    private Runnable modalAction;
    private boolean modalPrompt;
    private String promptValue = "";
    private int promptMax = 32;
    @Nullable
    private EditBox promptBox;
    @Nullable
    private Component flash;
    private int flashColour;
    private long flashUntil;

    protected DashboardScreen(Component title, int tabs, int tab, @Nullable Screen parent) {
        super(title);
        this.scroll = new double[Math.max(1, tabs)];
        this.tab = Mth.clamp(tab, 0, Math.max(0, tabs - 1));
        this.parent = parent;
    }

    // ---- what a subclass says ----

    /** The tabs' titles, in order. */
    protected abstract Component[] tabTitles();

    /**
     * This menu's id in {@link DashboardLinks} when it registers itself there (its own link isn't shown as a tab);
     * null when it doesn't. Every other registered menu appears as a tab after this menu's own tabs.
     */
    @Nullable
    protected net.minecraft.resources.ResourceLocation linkId() {
        return null;
    }

    /** The accent colour (the header stripe, the chosen tab's underline). */
    protected int accent() {
        return DashboardTheme.ACCENT;
    }

    /** The line under the title, null for none. */
    @Nullable
    protected Component subtitle() {
        return null;
    }

    /** The chip at the header's right (a status, a count), null for none; its colour is {@link #chipColour()}. */
    @Nullable
    protected Component chip() {
        return null;
    }

    protected int chipColour() {
        return accent();
    }

    /** Adds the tab's widgets (buttons in the footer row at {@link #footer}, fields, ...). */
    protected abstract void buildTab(int tab);

    /** Draws the tab's content (under the widgets). */
    protected abstract void drawTab(GuiGraphics g, int tab, int mouseX, int mouseY);

    /** Adds widgets that stay on every tab (the refresh button at the tab row's right end, say). */
    protected void buildAlways() {}

    /** A click in the content that no widget took (selecting a list row). */
    protected boolean clickTab(int tab, double mouseX, double mouseY, int button) {
        return false;
    }

    /** How tall the tab's scrolled content is, 0 when it doesn't scroll. */
    protected int contentHeight(int tab) {
        return 0;
    }

    /** Called when the tab changes (from a click on its title or {@link #showTab}). */
    protected void tabChanged(int tab) {}

    /** Whether a text field of the subclass has the keyboard (keys then don't close the menu). */
    protected boolean typing() {
        return false;
    }

    // ---- layout and widgets ----

    @Override
    protected void init() {
        panelWidth = Math.min(width - 24, 480);
        panelHeight = Math.min(height - 24, 300);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        listTop = top + 58;
        listBottom = top + panelHeight - 30;
        footer = top + panelHeight - 25;
        rebuild();
    }

    /** Clears and adds every widget again. */
    protected void rebuild() {
        clearWidgets();
        promptBox = null;
        if (modalText != null) {
            buildModal();
            return;
        }
        buildTab(tab);
        buildAlways();
    }

    public void showTab(int next) {
        int clamped = Mth.clamp(next, 0, scroll.length - 1);
        if (clamped != tab) {
            tab = clamped;
            tabChanged(tab);
        }
        rebuild();
    }

    public int tab() {
        return tab;
    }

    /** A themed button in the footer row (or anywhere). */
    protected ThemedButton button(Component label, int x, int y, int w, ThemedButton.OnPress onPress) {
        return addRenderableWidget(ThemedButton.of(label, x, y, w, 20, onPress));
    }

    protected <T extends net.minecraft.client.gui.components.events.GuiEventListener & net.minecraft.client.gui.components.Renderable
            & net.minecraft.client.gui.narration.NarratableEntry> T add(T widget) {
        return addRenderableWidget(widget);
    }

    /** A borderless edit box drawn in the theme's field frame ({@link DashboardTheme#field}, done by {@link #render}). */
    protected EditBox field(int x, int y, int w, int maxLength, String value, Component hint, Consumer<String> responder) {
        EditBox box = new EditBox(font, x + 5, y + 6, w - 8, 12, hint);
        box.setBordered(false);
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.setHint(hint.copy().withStyle(ChatFormatting.DARK_GRAY));
        box.setResponder(responder);
        return addRenderableWidget(box);
    }

    // ---- modal ----

    /** Asks before doing something. */
    public void confirm(Component text, Runnable action) {
        modalText = text;
        modalAction = action;
        modalPrompt = false;
        rebuild();
    }

    /** Asks for a line of text; {@code onSave} gets it trimmed. */
    public void prompt(Component text, String initial, int maxLength, Consumer<String> onSave) {
        modalText = text;
        modalPrompt = true;
        promptValue = initial == null ? "" : initial;
        promptMax = maxLength;
        modalAction = () -> onSave.accept(promptValue.trim());
        rebuild();
    }

    public boolean modalOpen() {
        return modalText != null;
    }

    private void buildModal() {
        int cx = width / 2;
        int cy = height / 2;
        if (modalPrompt) {
            promptBox = new EditBox(font, cx - 126, cy - 8, 252, 12, Component.empty());
            promptBox.setBordered(false);
            promptBox.setMaxLength(promptMax);
            promptBox.setValue(promptValue);
            promptBox.setResponder(s -> promptValue = s);
            addRenderableWidget(promptBox);
            setInitialFocus(promptBox);
        }
        addRenderableWidget(ThemedButton.of(Component.translatable(modalPrompt ? "camafy.dashboard.save" : "camafy.dashboard.confirm"),
                cx - 104, cy + 14, 100, 20, b -> closeModal(true)));
        addRenderableWidget(ThemedButton.of(Component.translatable("gui.cancel"), cx + 4, cy + 14, 100, 20, b -> closeModal(false)));
    }

    private void closeModal(boolean accept) {
        Runnable action = accept ? modalAction : null;
        modalText = null;
        modalAction = null;
        modalPrompt = false;
        if (action != null) action.run();
        rebuild();
    }

    // ---- flash ----

    /** The screen closing this one goes back to (null: the game). */
    @Nullable
    public Screen parent() {
        return parent;
    }

    /** A message over the footer for four seconds, red. */
    public void flash(Component message) {
        flash(message, DashboardTheme.BAD);
    }

    public void flash(Component message, int colour) {
        flash = message;
        flashColour = colour;
        flashUntil = System.currentTimeMillis() + 4000;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        DashboardTheme.panel(g, left, top, panelWidth, panelHeight);
        drawHeader(g, mouseX, mouseY);
        if (modalText != null) {
            drawModal(g, mouseX, mouseY, partialTick);
            return;
        }
        drawTab(g, tab, mouseX, mouseY);
        for (var child : children()) {
            if (child instanceof EditBox box && box.isVisible()) DashboardTheme.field(g, box);
        }
        super.render(g, mouseX, mouseY, partialTick);
        if (flash != null && System.currentTimeMillis() < flashUntil) {
            g.drawString(font, flash, left + 10, listBottom - 10, flashColour, false);
        }
    }

    private void drawHeader(GuiGraphics g, int mouseX, int mouseY) {
        int accent = accent();
        DashboardTheme.header(g, left, top, panelWidth, 50, accent);
        g.drawString(font, title.copy().withStyle(ChatFormatting.BOLD), left + 10, top + 7, DashboardTheme.TEXT, false);
        Component sub = subtitle();
        if (sub != null) g.drawString(font, sub, left + 10, top + 19, DashboardTheme.MUTED, false);
        Component chip = chip();
        if (chip != null) DashboardTheme.chip(g, font, chip, left + panelWidth - 8, top + 6, chipColour());
        Component[] tabs = allTabs();
        int own = tabTitles().length;
        int tx = left + 10;
        int gap = tabGap(tabs);
        for (int i = 0; i < tabs.length; i++) {
            int w = font.width(tabs[i]);
            boolean hover = modalText == null && mouseX >= tx - 4 && mouseX < tx + w + 4 && mouseY >= top + 33 && mouseY < top + 50;
            if (i == own) g.fill(tx - gap / 2 - 1, top + 36, tx - gap / 2, top + 46, DashboardTheme.LINE);
            int idle = i < own ? DashboardTheme.MUTED : 0xFF7E8296;
            g.drawString(font, tabs[i], tx, top + 37, i == tab ? DashboardTheme.TEXT : hover ? 0xFFC8C8D0 : idle, false);
            if (i == tab) g.fill(tx - 2, top + 48, tx + w + 2, top + 50, accent);
            tx += w + gap;
        }
    }

    /** This menu's tabs, then a tab per other registered menu ({@link DashboardLinks}). */
    private Component[] allTabs() {
        Component[] own = tabTitles();
        java.util.List<DashboardLinks.Link> links = DashboardLinks.all(linkId());
        if (links.isEmpty()) return own;
        Component[] all = java.util.Arrays.copyOf(own, own.length + links.size());
        for (int i = 0; i < links.size(); i++) all[own.length + i] = links.get(i).title();
        return all;
    }

    private int tabGap(Component[] tabs) {
        int titles = 0;
        for (Component t : tabs) titles += font.width(t);
        return Mth.clamp((panelWidth - 70 - titles) / Math.max(1, tabs.length - 1), 6, 14);
    }

    private void drawModal(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x88000000);
        int w = 280, h = 76;
        int x = (width - w) / 2, y = height / 2 - 42;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, modalPrompt ? DashboardTheme.ACCENT : DashboardTheme.BAD);
        g.fill(x, y, x + w, y + h, DashboardTheme.BG);
        DashboardTheme.wrapped(g, font, modalText, x + 10, y + 10, w - 20, modalPrompt ? 2 : 3, DashboardTheme.TEXT);
        if (promptBox != null) DashboardTheme.field(g, promptBox);
        for (var widget : renderables) widget.render(g, mouseX, mouseY, partialTick);
    }

    /** A card ({@link DashboardTheme#card}). */
    protected void card(GuiGraphics g, int x, int y, int w, int h) {
        DashboardTheme.card(g, x, y, w, h);
    }

    /** Wrapped text ({@link DashboardTheme#wrapped}). */
    protected int wrapped(GuiGraphics g, Component text, int x, int y, int w, int maxLines, int colour) {
        return DashboardTheme.wrapped(g, font, text, x, y, w, maxLines, colour);
    }

    /** A stat tile: a card with a muted label and a big value. */
    protected void stat(GuiGraphics g, int x, int y, int w, Component label, String value, int colour) {
        card(g, x, y, w, 33);
        g.drawString(font, label, x + 6, y + 5, DashboardTheme.MUTED, false);
        g.pose().pushPose();
        g.pose().translate(x + 6, y + 16, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        g.drawString(font, value, 0, 0, colour, false);
        g.pose().popPose();
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (modalText != null) return super.mouseClicked(mouseX, mouseY, button);
        Component[] tabs = allTabs();
        int own = tabTitles().length;
        int tx = left + 10;
        int gap = tabGap(tabs);
        for (int i = 0; i < tabs.length; i++) {
            int w = font.width(tabs[i]);
            if (mouseX >= tx - 4 && mouseX < tx + w + 4 && mouseY >= top + 33 && mouseY < top + 50) {
                if (i < own) {
                    showTab(i);
                } else {
                    // Another menu: it opens in this one's place and goes back where this one would.
                    java.util.List<DashboardLinks.Link> links = DashboardLinks.all(linkId());
                    if (i - own < links.size()) links.get(i - own).open().accept(parent);
                }
                return true;
            }
            tx += w + gap;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (mouseX < left || mouseX >= left + panelWidth || mouseY < listTop || mouseY >= top + panelHeight) return false;
        return clickTab(tab, mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (modalText != null) return false;
        double max = Math.max(0, contentHeight(tab) - (listBottom - listTop));
        scroll[tab] = Mth.clamp(scroll[tab] - delta * 18, 0, max);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (modalText != null) {
            if (key == 256) {
                closeModal(false);
                return true;
            }
            if ((key == 257 || key == 335) && modalPrompt) {
                closeModal(true);
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void tick() {
        for (var child : children()) if (child instanceof EditBox box) box.tick();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
