package net.camacraft.camafy.client.screen;

import net.camacraft.camafy.client.gui.theme.DashboardTheme;
import net.camacraft.camafy.client.gui.theme.ThemedButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** The controls of a server-sent screen, in the {@link DashboardTheme} look. */
final class ScreenWidgets {
    private ScreenWidgets() {}

    /** Which mouse button and whether shift was held, for the click a widget is handling. */
    record Press(boolean right, boolean shift) {}

    /** A text on one line from the left, cut to {@code maxWidth}. */
    static void left(GuiGraphics g, Font font, Component text, int x, int y, int maxWidth, int colour) {
        List<FormattedCharSequence> parts = font.split(text, Math.max(10, maxWidth));
        if (!parts.isEmpty()) g.drawString(font, parts.get(0), x, y, colour, false);
    }

    /** The label a control draws on one line, or null (an input, a text area): for the check that none is cut (0.1.132). */
    @Nullable
    static Component labelOf(AbstractWidget w) {
        if (w instanceof Toggle t) return t.label;
        if (w instanceof ItemSlot s) return s.wide() ? (s.label != null ? s.label : s.stack.getHoverName()) : null;
        if (w instanceof Slider || w instanceof net.minecraft.client.gui.components.AbstractButton) return w.getMessage();
        return null;
    }

    /** The width a control gives its one-line label, in GUI pixels, as its drawing does (0.1.132). */
    static int labelRoom(AbstractWidget w) {
        int width = w.getWidth();
        if (w instanceof Toggle) return width - 24;
        if (w instanceof CardButton b) {
            if (b.icon != null && !b.icon.isEmpty()) return width - 28;
            return b.lines.isEmpty() ? width - 8 : width - 10;
        }
        if (w instanceof ItemSlot s) return width - s.size - 17;
        if (w instanceof Slider) return width - 4;
        return width - 8;
    }

    static boolean shiftDown() {
        long window = Minecraft.getInstance().getWindow().getWindow();
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, 340) || com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, 344);
    }

    // ------------------------------------------------------------------ buttons

    /**
     * A button: its label centred, or with an icon and lines under the label laid out as a card. Takes a right click
     * as well (told through {@link Press}). Style {@code primary} is edged with the accent (filled before 0.1.137), {@code danger} edged red.
     */
    static class CardButton extends ThemedButton {
        @Nullable
        ItemStack icon;
        /** A picture in the icon's place, from a link or a texture (0.1.139). */
        @Nullable
        com.google.gson.JsonObject picture;
        List<Component> lines = List.of();
        String style = "normal";
        private boolean right;
        private final Consumer<Press> action;

        CardButton(int x, int y, int w, int h, Component label, Consumer<Press> action) {
            super(x, y, w, h, label, b -> {});
            this.action = action;
        }

        @Override
        public void onPress() {
            action.accept(new Press(right, shiftDown()));
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            right = button == 1;
            return super.mouseClicked(mx, my, button);
        }

        @Override
        public boolean keyPressed(int key, int scan, int mods) {
            right = false;
            return super.keyPressed(key, scan, mods);
        }

        @Override
        protected boolean isValidClickButton(int button) {
            return button == 0 || button == 1;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            // a primary button that can't be used is drawn as any button that can't be: dark, greyed text, no accent
            // (0.1.108; before, its accent fill made it look usable); since 0.1.137 a primary button is edged with the
            // accent, not filled, so it no longer looks hovered or chosen
            DashboardTheme.button(g, this, alpha, isSelected(), "primary".equals(style));
            if ("danger".equals(style)) {
                int x = getX(), y = getY(), w = getWidth(), h = getHeight(), c = active ? DashboardTheme.BAD : 0xFF6A3A38;
                g.fill(x, y, x + w, y + 1, c);
                g.fill(x, y + h - 1, x + w, y + h, c);
                g.fill(x, y, x + 1, y + h, c);
                g.fill(x + w - 1, y, x + w, y + h, c);
            }
        }

        @Override
        public void renderString(GuiGraphics g, Font font, int colour) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int textX = x + 6;
            boolean hasIcon = picture != null || icon != null && !icon.isEmpty();
            if (picture != null) {
                ScreenPictures.draw(g, picture, x + 4, lines.isEmpty() ? y + (h - 16) / 2 : y + 4, 16, 16);
                textX = x + 24;
            } else if (icon != null && !icon.isEmpty()) {
                int iy = lines.isEmpty() ? y + (h - 16) / 2 : y + 4;
                g.renderItem(icon, x + 4, iy);
                g.renderItemDecorations(font, icon, x + 4, iy);
                textX = x + 24;
            }
            if (lines.isEmpty()) {
                if (hasIcon) left(g, font, getMessage(), textX, y + (h - 8) / 2, x + w - 4 - textX, colour);
                else renderScrollingString(g, font, getMessage(), x + 4, y, x + w - 4, y + h, colour);
                return;
            }
            left(g, font, getMessage(), textX, y + 5, x + w - 4 - textX, colour);
            int ly = y + 15;
            for (Component line : lines) {
                for (FormattedCharSequence part : font.split(line, Math.max(10, x + w - 4 - textX))) {
                    if (ly + 9 > y + h) return;
                    g.drawString(font, part, textX, ly, active ? DashboardTheme.MUTED : 0xFF5A5C66, false);
                    ly += 10;
                }
            }
        }

        static int heightFor(Font font, int width, boolean icon, List<Component> lines) {
            if (lines.isEmpty()) return 20;
            int textW = Math.max(10, width - (icon ? 28 : 10));
            int n = 0;
            for (Component l : lines) n += Math.max(1, font.split(l, textW).size());
            return Math.max(icon ? 24 : 20, 18 + 10 * n);
        }
    }

    /** A check box with its label. */
    static final class Toggle extends CardButton {
        boolean value;
        final Component label;

        Toggle(int x, int y, int w, int h, Component label, boolean value, Consumer<Press> action) {
            super(x, y, w, h, label, action);
            this.label = label;
            this.value = value;
        }

        @Override
        public void renderString(GuiGraphics g, Font font, int colour) {
            int x = getX() + 5, y = getY() + (getHeight() - 10) / 2;
            g.fill(x, y, x + 10, y + 10, DashboardTheme.lit(this) ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.FIELD_EDGE);
            g.fill(x + 1, y + 1, x + 9, y + 9, DashboardTheme.FIELD);
            if (value) g.fill(x + 2, y + 2, x + 8, y + 8, active ? DashboardTheme.GOOD : 0xFF3A5A40);
            left(g, font, label, x + 15, getY() + (getHeight() - 8) / 2, getX() + getWidth() - 4 - (x + 15), colour);
        }
    }

    // ------------------------------------------------------------------ slider

    /** A slider in the theme: a dark track, the part up to the handle in the accent, the label and value on it. */
    static final class Slider extends AbstractSliderButton {
        final double min, max, step;
        final int decimals;
        final Component label;
        final int accent;
        private final DoubleConsumer onChange;
        private final Runnable onRelease;

        Slider(int x, int y, int w, int h, Component label, double min, double max, double step, int decimals, double value,
               int accent, DoubleConsumer onChange, Runnable onRelease) {
            super(x, y, w, h, Component.empty(), max > min ? (Mth.clamp(value, min, max) - min) / (max - min) : 0);
            this.min = min;
            this.max = max;
            this.step = step;
            this.decimals = decimals;
            this.label = label;
            this.accent = accent;
            this.onChange = onChange;
            this.onRelease = onRelease;
            updateMessage();
        }

        double current() {
            double v = min + value * (max - min);
            if (step > 0) v = min + Math.round((v - min) / step) * step;
            return Mth.clamp(v, min, max);
        }

        String text(double v) {
            if (decimals == 0 && step >= 1 || decimals == 0 && v == Math.rint(v)) return String.valueOf((long) Math.rint(v));
            return String.format(Locale.ROOT, "%." + Math.max(1, decimals) + "f", v);
        }

        @Override
        protected void updateMessage() {
            Component value = Component.literal(text(current()));
            setMessage(label.getString().isEmpty() ? value : Component.empty().append(label).append(": ").append(value));
        }

        @Override
        protected void applyValue() {
            onChange.accept(current());
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            onRelease.run();
        }

        @Override
        public boolean keyPressed(int key, int scan, int mods) {
            if (step > 0 && (key == 263 || key == 262)) {   // left and right move one step
                double v = Mth.clamp(current() + (key == 263 ? -step : step), min, max);
                value = max > min ? (v - min) / (max - min) : 0;
                applyValue();
                updateMessage();
                onRelease.run();
                return true;
            }
            boolean done = super.keyPressed(key, scan, mods);
            if (done) onRelease.run();
            return done;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hot = active && DashboardTheme.lit(this);
            g.fill(x, y, x + w, y + h, hot ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.FIELD_EDGE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, DashboardTheme.FIELD);
            int handle = x + 1 + (int) Math.round(value * (w - 8));
            g.fill(x + 1, y + 1, handle + 3, y + h - 1, (accent & 0x00FFFFFF) | 0x60000000);
            g.fill(handle, y + 1, handle + 6, y + h - 1, active ? (hot ? 0xFFFFFFFF : 0xFFC8CCD8) : 0xFF5A5C66);
            int colour = active ? 0xFFFFFF : 0x8A8C98;
            renderScrollingString(g, Minecraft.getInstance().font, 2, colour | Mth.ceil(alpha * 255.0F) << 24);
        }

        /** Sets the slider without telling anyone (the server's value). */
        void set(double v) {
            value = max > min ? (Mth.clamp(v, min, max) - min) / (max - min) : 0;
            updateMessage();
        }
    }

    // ------------------------------------------------------------------ item

    /**
     * An item: in a slot of its own, or as a card with its label and lines beside it. The item's own tooltip shows on
     * hover (drawn by the screen, over everything). Clickable when it has actions.
     */
    static final class ItemSlot extends AbstractWidget {
        final ItemStack stack;
        @Nullable
        final Component label;
        final List<Component> lines;
        final boolean card;
        final int size;
        final boolean clickable;
        /**
         * 0.1.152 ({@code line_rows}): the rows each of {@code lines} takes, cut with "…" when longer and padded when
         * shorter, so every card of a set is as tall as the others; null: each line as many rows as it needs.
         */
        @Nullable
        int[] rows;
        /** 0.1.152 ({@code dim}): the item drawn faded (a badge not held, a locked thing). */
        boolean dim;
        /** 0.1.152 ({@code accent}): a stripe down the card's left edge in this colour (0: none). */
        int accent;
        private int fittedFor = -1;
        private List<FormattedCharSequence> fitted = List.of();
        private FormattedCharSequence fittedTitle;
        private final Consumer<Press> action;
        private boolean right;

        ItemSlot(int x, int y, int w, int h, ItemStack stack, @Nullable Component label, List<Component> lines, boolean card, int size,
                 boolean clickable, Consumer<Press> action) {
            super(x, y, w, h, label == null ? stack.getHoverName() : label);
            this.stack = stack;
            this.label = label;
            this.lines = lines;
            this.card = card;
            this.size = size;
            this.clickable = clickable;
            this.action = action;
        }

        boolean wide() {
            return card || label != null || !lines.isEmpty();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hot = clickable && active && DashboardTheme.lit(this);
            if (wide()) {
                g.fill(x, y, x + w, y + h, hot ? DashboardTheme.HOVER : DashboardTheme.CARD);
                g.fill(x, y, x + w, y + 1, hot ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.LINE);
            }
            int box = size + 4;
            int bx = x + (wide() ? 3 : (w - box) / 2), by = y + (wide() ? Math.min(3, (h - box) / 2) : (h - box) / 2);
            if (wide() && lines.isEmpty()) by = y + (h - box) / 2;
            g.fill(bx, by, bx + box, by + box, hot ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.FIELD_EDGE);
            g.fill(bx + 1, by + 1, bx + box - 1, by + box - 1, hot ? DashboardTheme.SELECTED : DashboardTheme.FIELD);
            g.pose().pushPose();
            g.pose().translate(bx + 2, by + 2, 0);
            float scale = size / 16f;
            g.pose().scale(scale, scale, 1);
            g.renderItem(stack, 0, 0);
            g.renderItemDecorations(font, stack, 0, 0);
            g.pose().popPose();
            if (!active && clickable) g.fill(bx + 1, by + 1, bx + box - 1, by + box - 1, 0x80101014);
            // over the item, which is drawn in front of the box (a plain fill lies behind it): the overlay type has no depth test
            if (dim) g.fill(net.minecraft.client.renderer.RenderType.guiOverlay(), bx + 1, by + 1, bx + box - 1, by + box - 1, 0xA0181A20);
            if (accent != 0 && wide()) g.fill(x, y, x + 2, y + h, accent | 0xFF000000);
            if (!wide()) return;
            int tx = bx + box + 6, tw = Math.max(10, x + w - 4 - tx);
            int ty = lines.isEmpty() ? y + (h - 8) / 2 : y + 5;
            Component title = label != null ? label : stack.getHoverName();
            if (rows != null) {
                // 0.1.152: fixed rows, the title and each line cut with "…" where they don't fit (the full text is the tooltip)
                fit(font, title, tw);
                g.drawString(font, fittedTitle, tx, ty, active ? DashboardTheme.TEXT : 0xFF8A8C98, false);
                int ly = ty + 11;
                for (FormattedCharSequence part : fitted) {
                    if (part != null && ly + 9 <= y + h) g.drawString(font, part, tx, ly, DashboardTheme.MUTED, false);
                    ly += 10;
                }
                return;
            }
            left(g, font, title, tx, ty, tw, active ? DashboardTheme.TEXT : 0xFF8A8C98);
            int ly = ty + 11;
            for (Component line : lines) {
                for (FormattedCharSequence part : font.split(line, tw)) {
                    if (ly + 9 > y + h) return;
                    g.drawString(font, part, tx, ly, DashboardTheme.MUTED, false);
                    ly += 10;
                }
            }
        }

        /** Whether the point is over the item's own box (a card's tooltip is the item's, shown only there). */
        boolean overItem(double mx, double my) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight(), box = size + 4;
            int bx = x + (wide() ? 3 : (w - box) / 2), by = y + (wide() ? Math.min(3, (h - box) / 2) : (h - box) / 2);
            if (wide() && lines.isEmpty()) by = y + (h - box) / 2;
            return mx >= bx && my >= by && mx < bx + box && my < by + box;
        }

        static int heightFor(Font font, int width, int size, List<Component> lines) {
            return heightFor(font, width, size, lines, null);
        }

        /** As tall as its lines need, or with {@code rows} (0.1.152) as tall as those rows whatever the lines hold. */
        static int heightFor(Font font, int width, int size, List<Component> lines, @Nullable int[] rows) {
            int box = size + 4;
            if (lines.isEmpty() && rows == null) return box + 6;
            int tw = Math.max(10, width - box - 13);
            int n = 0;
            for (int i = 0; i < lines.size(); i++) n += rows != null && i < rows.length ? rows[i] : Math.max(1, font.split(lines.get(i), tw).size());
            if (rows != null) for (int i = lines.size(); i < rows.length; i++) n += rows[i];
            return Math.max(box + 6, 18 + 10 * n);
        }

        /** The title and the rows of the lines cut to fit {@code tw} (worked out again only when the width changes). */
        private void fit(Font font, Component title, int tw) {
            if (fittedFor == tw && fittedTitle != null) return;
            fittedFor = tw;
            fittedTitle = cut(font, title, tw);
            List<FormattedCharSequence> out = new java.util.ArrayList<>();
            for (int i = 0; i < Math.max(lines.size(), rows.length); i++) {
                List<net.minecraft.network.chat.FormattedText> parts = i < lines.size()
                        ? font.getSplitter().splitLines(lines.get(i), tw, net.minecraft.network.chat.Style.EMPTY) : List.of();
                int r = i < rows.length ? rows[i] : Math.max(1, parts.size());
                for (int k = 0; k < r; k++) {
                    if (k >= parts.size()) {
                        out.add(null);   // a blank row: every card of the set the same
                    } else if (k == r - 1 && parts.size() > r) {
                        out.add(ellipsis(font, parts.get(k), tw));
                    } else {
                        out.add(net.minecraft.locale.Language.getInstance().getVisualOrder(parts.get(k)));
                    }
                }
            }
            fitted = out;
        }

        @Override
        protected boolean isValidClickButton(int button) {
            return clickable && (button == 0 || button == 1);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            right = button == 1;
            return super.mouseClicked(mx, my, button);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            if (!clickable) return;
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
            action.accept(new Press(right, shiftDown()));
        }

        @Override
        public void playDownSound(net.minecraft.client.sounds.SoundManager manager) {
            // played in onClick, only for a clickable item
        }

        @Override
        public boolean keyPressed(int key, int scan, int mods) {
            if (!clickable || !active || !visible || !isFocused()) return false;
            if (key == 257 || key == 32 || key == 335) {
                right = false;
                onClick(0, 0);
                return true;
            }
            return false;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** A text on one line, cut with "…" where it is wider than {@code width} (0.1.152). */
    static FormattedCharSequence cut(Font font, net.minecraft.network.chat.FormattedText text, int width) {
        if (font.width(text) <= width) return net.minecraft.locale.Language.getInstance().getVisualOrder(text);
        return ellipsis(font, text, width);
    }

    /** {@code text} with "…" after it, cut so the two fit {@code width} (0.1.152). */
    static FormattedCharSequence ellipsis(Font font, net.minecraft.network.chat.FormattedText text, int width) {
        int dots = font.width("…");
        net.minecraft.network.chat.FormattedText kept = font.width(text) + dots <= width ? text : font.substrByWidth(text, Math.max(0, width - dots));
        return net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.composite(kept,
                net.minecraft.network.chat.FormattedText.of("…")));
    }

    // ------------------------------------------------------------------ several lines of text

    /** The game's text area with the theme's frame. */
    static final class TextArea extends MultiLineEditBox {
        TextArea(Font font, int x, int y, int w, int h, Component hint, Component message) {
            super(font, x, y, w, h, hint, message);
        }

        /** Whether the wheel turned by {@code delta} would move the text (false at its end, so the area round it scrolls). */
        boolean canScroll(double delta) {
            double s = scrollAmount();
            return delta > 0 ? s > 0 : s < getMaxScrollAmount();
        }

        @Override
        protected void renderBorder(GuiGraphics g, int x, int y, int w, int h) {
            g.fill(x, y, x + w, y + h, isFocused() ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.FIELD_EDGE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, DashboardTheme.FIELD);
        }
    }

    static Component bold(Component c) {
        return Component.empty().withStyle(ChatFormatting.BOLD).append(c);
    }
}
