package net.camacraft.camafy.client.gui.theme;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import net.camacraft.camafy.client.cursor.CursorShapes;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The CamaCraft dashboard as a screen to build on (the layout of CamaCraft Frontiers' faction dashboard): a centred
 * panel up to 480 x 300, the shared header ({@link DashboardHeader}, since 0.1.146: a band with an accent stripe, a
 * bold title, a subtitle and a chip at its right, the groups of tabs along its bottom with the pack's other menus at
 * the right end, and a strip under it with the picked group's tabs and room for one small button), a list area, a
 * 20-pixel footer row for buttons, a flash line for a few seconds' message, and a modal for confirmations and one-line
 * prompts. A subclass says what the tabs are (and how they group, {@link #tabGroups}) and builds and draws each one;
 * everything else is here. Since 0.1.44.
 *
 * <p>Widgets are rebuilt from scratch by {@link #rebuild()} (call it after anything the buttons depend on changes);
 * a subclass adds its own in {@link #buildTab} with {@link #add}. Scroll offsets are kept per tab ({@link #scroll}).
 */
public abstract class DashboardScreen extends Screen implements CursorShapes.Hint {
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
    /** The header's titles for the current size and tab (0.1.146). */
    private final List<DashboardHeader.Hit> headerHits = new ArrayList<>();
    /** The tab last open in each group (a group's title opens it again). */
    @Nullable
    private int[] lastInGroup;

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
     * How the tabs group (0.1.146): each group's title in the header's row and the tabs its strip shows, in order. By
     * default one group, titled with the screen's title, holding every tab.
     */
    protected List<DashboardHeader.Group> tabGroups() {
        int[] all = new int[tabTitles().length];
        for (int i = 0; i < all.length; i++) all[i] = i;
        return List.of(new DashboardHeader.Group(title, all));
    }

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
        listTop = top + DashboardHeader.CONTENT_TOP;
        listBottom = top + panelHeight - 30;
        footer = top + panelHeight - 25;
        rebuild();
    }

    /** Clears and adds every widget again. */
    protected void rebuild() {
        layoutHeader();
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

    /** The small button at the right end of the tabs' strip (a refresh, say; 0.1.146), with its tooltip. */
    protected ThemedButton stripButton(Component label, @Nullable Component tooltip, ThemedButton.OnPress onPress) {
        ThemedButton b = addRenderableWidget(ThemedButton.of(label, DashboardHeader.stripButtonX(left, panelWidth), DashboardHeader.stripButtonY(top), 16, 12, onPress));
        b.tooltip(tooltip);
        return b;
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

    /** A message over the footer for five seconds, red. */
    public void flash(Component message) {
        flash(message, DashboardTheme.BAD);
    }

    public void flash(Component message, int colour) {
        flash = message;
        flashColour = colour;
        flashUntil = System.currentTimeMillis() + 5000;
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
            // on the line above the footer row, on the panel's colour over whatever list ends there
            int y = top + panelHeight - 37;
            List<net.minecraft.util.FormattedCharSequence> lines = font.split(flash, panelWidth - 20);
            if (!lines.isEmpty()) {
                g.fill(left + 6, y - 2, left + panelWidth - 6, y + 10, DashboardTheme.BG | 0xFF000000);
                g.drawString(font, lines.get(0), left + 10, y, flashColour, false);
            }
        }
    }

    private void drawHeader(GuiGraphics g, int mouseX, int mouseY) {
        int accent = accent();
        DashboardHeader.band(g, left, top, panelWidth, accent);
        Component chip = chip();
        int textEnd = chip != null ? DashboardHeader.chip(g, font, chip, left, top, panelWidth, chipColour()) - 8 : left + panelWidth - 10;
        DashboardHeader.title(g, font, title, left, top, textEnd - (left + 10));
        Component sub = subtitle();
        if (sub != null) DashboardHeader.subtitle(g, font, sub, left, top, textEnd - (left + 10));
        DashboardHeader.titles(g, font, headerHits, top, accent, groupOf(tab), tab, mouseX, mouseY, modalText == null);
    }

    /** Lays out the header's titles for the current size and tab. */
    private void layoutHeader() {
        List<DashboardHeader.Group> groups = tabGroups();
        if (lastInGroup == null || lastInGroup.length != groups.size()) {
            lastInGroup = new int[groups.size()];
            for (int g = 0; g < groups.size(); g++) lastInGroup[g] = groups.get(g).tabs().length > 0 ? groups.get(g).tabs()[0] : 0;
        }
        int group = groupOf(tab);
        if (group >= 0) lastInGroup[group] = tab;
        List<Component> links = new ArrayList<>();
        for (DashboardLinks.Link link : DashboardLinks.all(linkId())) links.add(link.title());
        headerHits.clear();
        headerHits.addAll(DashboardHeader.layout(font, left, top, panelWidth, groups, group, tabTitles(), links));
    }

    /** The group the tab is in (-1 for none). */
    protected int groupOf(int tab) {
        List<DashboardHeader.Group> groups = tabGroups();
        for (int g = 0; g < groups.size(); g++) for (int t : groups.get(g).tabs()) if (t == tab) return g;
        return -1;
    }

    /** What the header's titles are now (for the pack harness: kind, x, y, w, h, label per title). */
    public List<String> headerLayout() {
        return DashboardHeader.describe(headerHits, null, null);
    }

    @Override
    @Nullable
    public CursorShapes.Shape cursorShape(double mouseX, double mouseY) {
        return modalText == null ? DashboardHeader.cursor(headerHits, mouseX, mouseY, groupOf(tab), tab) : null;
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
        DashboardHeader.Hit hit = DashboardHeader.hit(headerHits, mouseX, mouseY);
        if (hit != null) {
            if (hit.link() >= 0) {
                // Another menu: it opens in this one's place and goes back where this one would.
                List<DashboardLinks.Link> links = DashboardLinks.all(linkId());
                if (hit.link() < links.size()) links.get(hit.link()).open().accept(parent);
            } else if (hit.group() >= 0) {
                if (lastInGroup != null && hit.group() < lastInGroup.length) showTab(lastInGroup[hit.group()]);
            } else {
                showTab(hit.tab());
            }
            return true;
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
