package net.camacraft.camafy.client.screen;

import net.camacraft.camafy.client.gui.theme.ThemedButton;
import net.camacraft.camafy.screen.ScreenNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The buttons a server adds to the merchant screen (0.1.116, {@code screen.MerchantButtons}): the list the server
 * sent for an open trade menu, drawn above the trade window's top right corner in the dashboard look, one row,
 * right to left. A click sends the button's id; the server decides what it does. The list arrives right after the
 * menu opens: when the screen is already built, it is rebuilt once so the buttons show; when it is not yet, the
 * screen's own init adds them.
 */
public final class MerchantButtonsClient {
    private static final int WIDTH = 58, HEIGHT = 16, GAP = 2, ABOVE = 18;

    private static int containerId = -1;
    @Nullable
    private static List<ScreenNet.MerchantButton> buttons;

    private MerchantButtonsClient() {}

    public static void init(IEventBus forge) {
        forge.addListener(MerchantButtonsClient::onInit);
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> clear());
    }

    /** The server's list for a trade menu (on the client thread). */
    public static void onButtons(int id, List<ScreenNet.MerchantButton> list) {
        containerId = id;
        buttons = list;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof MerchantScreen screen && screen.getMenu().containerId == id) {
            screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        }
    }

    private static void clear() {
        containerId = -1;
        buttons = null;
    }

    private static void onInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof MerchantScreen screen)) return;
        List<ScreenNet.MerchantButton> list = buttons;
        if (list == null || screen.getMenu().containerId != containerId) return;
        int id = containerId;
        int right = screen.getGuiLeft() + screen.getXSize();
        int y = screen.getGuiTop() - ABOVE;
        int x = right - WIDTH;
        for (ScreenNet.MerchantButton b : list) {
            ThemedButton button = ThemedButton.of(b.label(), x, y, WIDTH, HEIGHT,
                    btn -> ScreenNet.NET.toServer(new ScreenNet.MerchantClick(id, b.id())));
            button.tooltip(b.tooltip());
            e.addListener(button);
            x -= WIDTH + GAP;
        }
    }

    /** For tests: the ids of the buttons the server sent for the open trade menu. */
    public static List<String> shown() {
        List<ScreenNet.MerchantButton> list = buttons;
        Minecraft mc = Minecraft.getInstance();
        if (list == null || !(mc.screen instanceof MerchantScreen screen) || screen.getMenu().containerId != containerId) return List.of();
        return list.stream().map(ScreenNet.MerchantButton::id).toList();
    }
}
