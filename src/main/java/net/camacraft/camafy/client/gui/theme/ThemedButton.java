package net.camacraft.camafy.client.gui.theme;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** A button in the {@link DashboardTheme} look, wherever it is drawn; {@link #selected} marks the chosen segment of a row. */
public class ThemedButton extends Button {
    private boolean selected;

    public ThemedButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    public static ThemedButton of(Component message, int x, int y, int width, int height, OnPress onPress) {
        return new ThemedButton(x, y, width, height, message, onPress);
    }

    public ThemedButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public ThemedButton tooltip(@Nullable Component tooltip) {
        setTooltip(tooltip == null ? null : Tooltip.create(tooltip));
        return this;
    }

    public ThemedButton active(boolean active) {
        this.active = active;
        return this;
    }

    public boolean isSelected() {
        return selected;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        DashboardTheme.button(g, this, alpha, selected);
    }
}
