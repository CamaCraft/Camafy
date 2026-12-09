package net.camacraft.camafy.client.browser;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.camacraft.camafy.mixin.client.browser.ConfirmLinkScreenUrlAccessor;
import net.camacraft.camafy.mixin.client.browser.ConfirmScreenCallbackAccessor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * The game's confirm screen for a link gets a third choice (patch {@code browser_links}, 0.1.147): "Open in my
 * browser", under its own buttons, for a link that would otherwise open in the in-game browser. It answers the screen
 * as its "yes" does, with that one link sent to the system browser. The screen's own buttons stay where they are.
 */
final class ConfirmLinkButton {
    static final Component LABEL = Component.translatableWithFallback("camafy.browser.open_in_system", "Open in my browser");

    private ConfirmLinkButton() {}

    static void init(IEventBus forge) {
        forge.addListener(ConfirmLinkButton::onInit);
    }

    private static void onInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof ConfirmLinkScreen screen)) return;
        String url = ((ConfirmLinkScreenUrlAccessor) screen).camafy$url();
        if (url == null || LinkRouting.routeOf(url) != LinkRouting.Route.IN_GAME) return;
        BooleanConsumer callback = ((ConfirmScreenCallbackAccessor) screen).camafy$callback();
        int lowest = -1;
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget w && w.visible) lowest = Math.max(lowest, w.getY() + w.getHeight());
        }
        int y = lowest < 0 ? screen.height / 6 + 120 : lowest + 4;
        if (y + 20 > screen.height - 2) y = screen.height - 22;
        e.addListener(Button.builder(LABEL, b -> LinkRouting.inSystemBrowser(() -> callback.accept(true), url))
                .bounds(screen.width / 2 - 100, y, 200, 20).build());
    }
}
