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

        /**
         * Copies of every stack in these slots with each slot's name (0.1.134), a name unique on the server and stable
         * while the player has the slot (Curios: {@code curios:<slot id>/<index>}). Empty by default: a provider built
         * before it names no slot.
         */
        default List<SlotStack> named(ServerPlayer player) {
            return List.of();
        }

        /**
         * Every named slot {@code player} has, the empty ones with {@link ItemStack#EMPTY} (0.1.134: a staff screen
         * that may fill an empty slot). By default the filled ones ({@link #named}).
         */
        default List<SlotStack> slots(ServerPlayer player) {
            return named(player);
        }

        /**
         * Puts {@code stack} into the named slot of {@code player} when that slot is this provider's, exists, is empty
         * and takes the item (0.1.134); false otherwise, and nothing changed. On true the stack counts as placed (a provider may
         * keep a copy): the caller doesn't use it again.
         */
        default boolean place(ServerPlayer player, String slot, ItemStack stack) {
            return false;
        }

        /** A copy of what is in the named slot, or empty (also when the slot is not this provider's). 0.1.134. */
        default ItemStack get(ServerPlayer player, String slot) {
            return ItemStack.EMPTY;
        }

        /**
         * Sets the named slot to {@code stack} (empty clears it), whatever it held; false when the slot is not this
         * provider's or doesn't exist, or the item can't go there. 0.1.134.
         */
        default boolean set(ServerPlayer player, String slot, ItemStack stack) {
            return false;
        }
    }

    /** A stack in a slot of another mod's, with the slot's name ({@link Provider#named}). 0.1.134. */
    public record SlotStack(String slot, ItemStack stack) {}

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

    /**
     * Copies of everything in every registered slot of {@code player} with each slot's name (0.1.134: a kit saved from a
     * player puts each item back where it was), or null when a provider failed. Slots of a provider that names none are
     * left out: {@link #copy} still has them.
     */
    public static List<SlotStack> named(ServerPlayer player) {
        List<SlotStack> out = new ArrayList<>();
        for (Provider p : PROVIDERS) {
            try {
                for (SlotStack s : p.named(player)) if (s != null && s.slot() != null && s.stack() != null && !s.stack().isEmpty()) out.add(s);
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
                return null;
            }
        }
        return out;
    }

    /** Every named slot of {@code player}, empty ones included ({@link Provider#slots}), or null when a provider failed. 0.1.134. */
    public static List<SlotStack> slots(ServerPlayer player) {
        List<SlotStack> out = new ArrayList<>();
        for (Provider p : PROVIDERS) {
            try {
                for (SlotStack s : p.slots(player)) if (s != null && s.slot() != null) out.add(s.stack() == null ? new SlotStack(s.slot(), ItemStack.EMPTY) : s);
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
                return null;
            }
        }
        return out;
    }

    /** Puts {@code stack} into the named slot when it is empty and takes it ({@link Provider#place}); false when no provider did. 0.1.134. */
    public static boolean place(ServerPlayer player, String slot, ItemStack stack) {
        if (slot == null || stack == null || stack.isEmpty()) return false;
        for (Provider p : PROVIDERS) {
            try {
                if (p.place(player, slot, stack)) return true;
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
            }
        }
        return false;
    }

    /** A copy of what the named slot holds, or empty. 0.1.134. */
    public static ItemStack get(ServerPlayer player, String slot) {
        if (slot == null) return ItemStack.EMPTY;
        for (Provider p : PROVIDERS) {
            try {
                ItemStack s = p.get(player, slot);
                if (s != null && !s.isEmpty()) return s;
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
            }
        }
        return ItemStack.EMPTY;
    }

    /** Sets the named slot to {@code stack} (empty clears it); false when no provider has that slot or took the item. 0.1.134. */
    public static boolean set(ServerPlayer player, String slot, ItemStack stack) {
        if (slot == null) return false;
        for (Provider p : PROVIDERS) {
            try {
                if (p.set(player, slot, stack == null ? ItemStack.EMPTY : stack)) return true;
            } catch (RuntimeException | LinkageError e) {
                failed(p, e);
            }
        }
        return false;
    }

    private static void failed(Provider p, Throwable e) {
        if (FAILED.add(p.getClass())) Camafy.LOGGER.warn("[Camafy] the slots of {} could not be reached (said once)", p.getClass().getName(), e);
    }
}
