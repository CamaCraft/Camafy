package net.camacraft.camafy.client.compat.jei;

import com.mojang.logging.LogUtils;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.runtime.IJeiKeyMapping;
import mezz.jei.api.runtime.IJeiRuntime;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * JEI 15 asks its cheat handler before the item list's delete handler (15.56.0.205, the main pack's build, and on to
 * 15.63.0.220, in whose router the order is the same; 15.70.0.221 removed the handler): with cheat mode on and an item
 * on the cursor, the list's tooltip says "Click to delete item" but a left click on an item gives
 * that item (under the "Mouse Pickup" give mode it replaces what the cursor held). The mixin
 * {@code client.jei.CheatInputHandlerDeleteFirstMixin} asks {@link #deleteHandlerWouldAct} at the head of
 * {@code CheatInputHandler.handleUserInput} and answers "nothing" there when JEI's own delete handler would act on the
 * input, so JEI's router reaches it. The rule is JEI's own ({@code DeleteItemInputHandler.shouldDeleteItemOnClick} and
 * the checks round it): a container screen, JEI on the server, its left-click mapping, an item on the cursor, the mouse
 * over an item of the ingredient list or of the bookmarks, and under "Mouse Pickup" not the same item (JEI merges that
 * one onto the cursor instead). JEI's internals are reached by reflection; any surprise leaves JEI as shipped, with one
 * warning. Switch: {@code jeiLeftClickDeletesCarriedItem} in camafy-client.toml (read live);
 * {@code -Dcamafy.jeiDeleteClick=false} leaves the mixin out. The mixin applies only up to 15.62, where the handler has
 * this signature ({@code CamafyMixinPlugin}: no {@code IInputTarget} yet); 15.63 changed its interfaces.
 *
 * @since 0.1.76
 */
public final class JeiDeleteClick {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static Method inputIs;           // UserInput.is(IJeiKeyMapping)
    private static Method leftClick;         // IInternalKeyMappings.getLeftClick()
    private static Method serverConnection;  // Internal.getServerConnection()
    private static Method jeiOnServer;       // IConnectionToServer.isJeiOnServer()
    private static Method clientConfigs;     // Internal.getJeiClientConfigs()
    private static Method clientConfig;      // IJeiClientConfigs.getClientConfig()
    private static Method giveMode;          // IClientConfig.getGiveMode()
    private static boolean broken;

    private JeiDeleteClick() {
    }

    /**
     * Whether JEI's delete handler would act on this input if the cheat handler let it through: then the cheat handler
     * stands down. {@code input} is JEI's {@code UserInput}, {@code keyBindings} its {@code IInternalKeyMappings}.
     */
    public static boolean deleteHandlerWouldAct(Screen screen, Object input, Object keyBindings) {
        if (broken || !CamafyClientConfig.jeiLeftClickDeletesCarriedItem()) return false;
        if (!(screen instanceof AbstractContainerScreen<?>)) return false;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return false;
        ItemStack carried = player.containerMenu.getCarried();
        if (carried.isEmpty()) return false;
        if (!(JeiBans.runtime() instanceof IJeiRuntime runtime)) return false;
        try {
            resolve(input);
            if (!(Boolean) inputIs.invoke(input, leftClick.invoke(keyBindings))) return false;
            if (!(Boolean) jeiOnServer.invoke(serverConnection.invoke(null))) return false;
            Optional<ITypedIngredient<?>> under = runtime.getIngredientListOverlay().getIngredientUnderMouse();
            if (under.isEmpty()) under = runtime.getBookmarkOverlay().getIngredientUnderMouse();
            if (under.isEmpty()) return false;
            Object mode = giveMode.invoke(clientConfig.invoke(clientConfigs.invoke(null)));
            if (mode instanceof Enum<?> e && "MOUSE_PICKUP".equals(e.name())) {
                ItemStack cheat = cheatStack(runtime, under.get());
                if (!cheat.isEmpty() && ItemStack.isSameItemSameTags(carried, cheat)) return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            LOGGER.warn("[Camafy] JEI's internals aren't the ones expected; its cheat-mode click is left as shipped: {}", e.toString());
            return false;
        }
    }

    private static <T> ItemStack cheatStack(IJeiRuntime runtime, ITypedIngredient<T> typed) {
        IIngredientHelper<T> helper = runtime.getIngredientManager().getIngredientHelper(typed.getType());
        return helper.getCheatItemStack(typed.getIngredient());
    }

    private static void resolve(Object input) throws ReflectiveOperationException {
        if (inputIs != null) return;
        Class<?> internal = Class.forName("mezz.jei.common.Internal");
        Method is = input.getClass().getMethod("is", IJeiKeyMapping.class);
        leftClick = Class.forName("mezz.jei.common.input.IInternalKeyMappings").getMethod("getLeftClick");
        serverConnection = internal.getMethod("getServerConnection");
        jeiOnServer = Class.forName("mezz.jei.common.network.IConnectionToServer").getMethod("isJeiOnServer");
        clientConfigs = internal.getMethod("getJeiClientConfigs");
        clientConfig = Class.forName("mezz.jei.common.config.IJeiClientConfigs").getMethod("getClientConfig");
        giveMode = clientConfig.getReturnType().getMethod("getGiveMode");
        inputIs = is;   // last: everything above resolved
    }
}
