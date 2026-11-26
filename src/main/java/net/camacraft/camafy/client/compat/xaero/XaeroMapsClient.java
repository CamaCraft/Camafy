package net.camacraft.camafy.client.compat.xaero;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.xaero.XaeroMapRules;
import net.camacraft.camafy.minigame.MechanicGates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * The client half of {@link XaeroMapRules}: while the server refuses the local player Xaero's World Map
 * ({@code xaeroworldmap:world_map}, told through {@link MechanicGates}), its screen does not open, whether by its key or the
 * minimap's menus (Forge's {@code ScreenEvent.Opening} for {@code xaero.map.gui.GuiMap}, cancelled, and a
 * line above the hotbar says why), and one that is open when the refusal begins is closed. The minimap needs nothing
 * here: the server's effect is what Xaero's minimap asks before it draws.
 *
 * <p>Nothing of the player's own Xaero settings is changed, so nothing has to be put back: the refusals are forgotten
 * when the player leaves the server (Camafy's {@code MechanicGates.clientReset}) and a new server starts with none.
 * With the World Map's screen class not where this was written to find it (World Map 1.47.0), one log line and the
 * screen opens on Xaero's own message under the server's effect. Client thread.
 *
 * @since 0.1.126
 */
public final class XaeroMapsClient {
    private static final String SCREEN = "xaero.map.gui.GuiMap";

    @Nullable private static Class<?> screenClass;
    private static boolean looked;
    private static int refusedOpenings;

    private XaeroMapsClient() {}

    /** Called once from {@link XaeroMapRules#init} on a client. */
    public static void init(IEventBus forge) {
        if (!XaeroMapRules.covers(XaeroMapRules.WORLD_MAP)) return;
        forge.addListener(EventPriority.HIGH, false, ScreenEvent.Opening.class, XaeroMapsClient::onOpening);
        MechanicGates.onClientChange(XaeroMapsClient::refusals);
    }

    /** Whether the server refuses the local player the world map now. */
    public static boolean worldMapRefused() {
        return MechanicGates.refusedHere(XaeroMapRules.WORLD_MAP);
    }

    /** Whether the server refuses the local player the minimap now (the server's effect is what hides it). */
    public static boolean minimapRefused() {
        return MechanicGates.refusedHere(XaeroMapRules.MINIMAP);
    }

    /** How many times the world map's screen was kept from opening in this session (for tests). */
    public static int refusedOpenings() {
        return refusedOpenings;
    }

    private static boolean isWorldMap(@Nullable Screen screen) {
        if (screen == null) return false;
        if (!looked) {
            looked = true;
            try {
                screenClass = Class.forName(SCREEN, false, XaeroMapsClient.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError e) {
                screenClass = null;
                Camafy.LOGGER.warn("[Camafy] Xaero's World Map has no {} ({}): its screen opens under a host's refusal, on Xaero's own message", SCREEN, e.toString());
            }
        }
        return screenClass != null && screenClass.isInstance(screen);
    }

    private static void onOpening(ScreenEvent.Opening event) {
        if (!worldMapRefused() || !isWorldMap(event.getNewScreen())) return;
        event.setCanceled(true);
        refusedOpenings++;
        tell();
    }

    private static void refusals(Set<String> refused) {
        if (!refused.contains(XaeroMapRules.WORLD_MAP.toString())) return;
        Minecraft mc = Minecraft.getInstance();
        if (isWorldMap(mc.screen)) {
            mc.setScreen(null);
            tell();
        }
    }

    private static void tell() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.translatable("camafy.match.world_map_off"), true);
    }
}
