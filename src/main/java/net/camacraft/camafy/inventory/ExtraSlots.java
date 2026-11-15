package net.camacraft.camafy.inventory;

import net.camacraft.camafy.Camafy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * Slots a player carries items in outside the game's own inventory (trinket slots, a worn backpack's), for the code
 * that must reach everything a player has on them (0.1.89). Camafy knows only the game's inventory, so what sat in
 * another mod's slots was out of its reach: a combat body left a logged-out player's trinkets with the player, and an
 * item ban swept a trinket slot only while its screen was open. A mod that knows such slots registers a
 * {@link Provider} (Camafy NPCs does for Curios); the combat bodies and the item bans go through here.
 * A provider that throws is left out of that call and named once in the log.
 */
public final class ExtraSlots {
    /** One mod's slots on a player. Server side. */
    public interface Provider {
        /** Copies of every stack in these slots of {@code player}. */
        List<ItemStack> copy(ServerPlayer player);

        /** Empties these slots of {@code player}. */
        void clear(ServerPlayer player);

        /** Removes every stack in these slots that {@code test} accepts; how many stacks went. */
        int removeIf(ServerPlayer player, Predicate<ItemStack> test);
    }

    private static final List<Provider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final java.util.Set<Class<?>> FAILED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private ExtraSlots() {}

    public static void register(Provider provider) {
        if (provider != null && !PROVIDERS.contains(provider)) PROVIDERS.add(provider);
    }

    /** Whether any mod has registered slots: without one there is nothing beyond the game's inventory to reach. */
    public static boolean any() {
        return !PROVIDERS.isEmpty();
    }

    /** Copies of everything in every registered slot of {@code player}, or null when a provider failed (nothing is known then). */
    public static List<ItemStack> copy(ServerPlayer player) {
        List<ItemStack> out = new ArrayList<>();
        for (Provider p : PROVIDERS) {
            try {
                for (ItemStack stack : p.copy(player)) if (stack != null && !stack.isEmpty()) out.add(stack);
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
                return null;
            }
        }
        return out;
    }

    public static void clear(ServerPlayer player) {
        for (Provider p : PROVIDERS) {
            try {
                p.clear(player);
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
            }
        }
    }

    public static int removeIf(ServerPlayer player, Predicate<ItemStack> test) {
        int n = 0;
        for (Provider p : PROVIDERS) {
            try {
                n += p.removeIf(player, test);
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
            }
        }
        return n;
    }

    private static void failed(Provider p, Throwable e) {
        if (FAILED.add(p.getClass())) Camafy.LOGGER.warn("[Camafy] the slots of {} could not be reached (said once)", p.getClass().getName(), e);
    }
}
