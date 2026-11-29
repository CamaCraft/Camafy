package net.camacraft.camafy.client.compat.invmove;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.gui.theme.DashboardScreen;
import net.camacraft.camafy.client.screen.ServerScreenView;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

/**
 * Camafy's screens on InvMove (0.1.137): InvMove lets the player walk with any screen open, which suits inventories
 * but not a form being typed into, a shop, a trade or a dashboard. Camafy registers a module of InvMove's own
 * ({@code me.pieking1215.invmove.module.Module}, its addon interface) that answers for Camafy's screens only and
 * passes every other screen on, so inventories and other mods' screens keep InvMove's behaviour:
 * <ul>
 *   <li>a server screen ({@code screen.ServerScreens}) holds the player still unless its definition says
 *       {@code "walk": true}, and always while a text input of it has the focus;</li>
 *   <li>a dashboard ({@code client.gui.theme.DashboardScreen}: Frontiers', Valkyrien Garages') holds them still.</li>
 * </ul>
 * The module is put first in InvMove's list, so its answer comes before InvMove's own for screens it doesn't know.
 * Reached by reflection (a proxy of InvMove's interface; InvMove is LGPL-3.0 and is not compiled against), only when
 * InvMove is loaded; when its interface is not what this was written for, one log line and nothing else. Switch:
 * {@code -Dcamafy.invMoveScreens=false}.
 */
public final class InvMoveScreens {
    private static final String MODULE = "me.pieking1215.invmove.module.Module";

    private InvMoveScreens() {}

    public static void init(IEventBus modBus) {
        if ("false".equals(System.getProperty("camafy.invMoveScreens")) || !ModList.get().isLoaded("invmove")) return;
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(InvMoveScreens::register));
    }

    /** Whether Camafy holds the player still in a screen (null: not Camafy's, InvMove decides). */
    static Boolean holdsStill(Screen screen) {
        if (screen instanceof ServerScreenView view) return view.holdsPlayerStill();
        if (screen instanceof DashboardScreen) return true;
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void register() {
        try {
            Class<?> module = Class.forName(MODULE);
            Class<?> movement = Class.forName(MODULE + "$Movement");
            Class<?> background = Class.forName(MODULE + "$Background");
            Class<?> config = Class.forName("me.pieking1215.invmove.module.config.ModuleConfig");
            Object pass = movement.getField("PASS").get(null), still = movement.getField("SUGGEST_DISABLE").get(null),
                    walk = movement.getField("SUGGEST_ENABLE").get(null), bgPass = background.getField("PASS").get(null);
            // InvMove's settings screen lists every module's entries: Camafy's has none
            Object movementConfig = config.getConstructor(String.class).newInstance(Camafy.MODID);
            Object backgroundConfig = config.getConstructor(String.class).newInstance(Camafy.MODID);
            InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
                case "getId" -> Camafy.MODID;
                case "shouldAllowMovement" -> {
                    Boolean still2 = args != null && args[0] instanceof Screen s ? holdsStill(s) : null;
                    yield still2 == null ? pass : still2 ? still : walk;
                }
                case "shouldHideBackground" -> bgPass;
                case "getMovementConfig" -> movementConfig;
                case "getBackgroundConfig" -> backgroundConfig;
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> "Camafy's screens";
                default -> method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null;
            };
            Object camafy = Proxy.newProxyInstance(module.getClassLoader(), new Class<?>[]{module}, handler);
            Class<?> invMove = Class.forName("me.pieking1215.invmove.InvMove");
            Object instance = invMove.getMethod("instance").invoke(null);
            boolean first = false;
            if (instance != null) {
                try {
                    ((List<Object>) invMove.getField("modules").get(instance)).add(0, camafy);
                    first = true;
                } catch (UnsupportedOperationException ignored) {
                    // a list that can't take it at the front: InvMove's own registration below
                }
            }
            if (!first) {
                Method registerModule = invMove.getMethod("registerModule", module);
                registerModule.invoke(null, camafy);
            }
            Camafy.LOGGER.info("[Camafy] InvMove: Camafy's server screens and dashboards hold the player still");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] InvMove is not the 0.9.x this was written for ({}): Camafy's screens keep InvMove's behaviour", e.toString());
        }
    }
}
