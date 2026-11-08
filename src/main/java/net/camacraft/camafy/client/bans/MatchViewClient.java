package net.camacraft.camafy.client.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The client half of {@code camafy:matchview}: the set of items the server wants this player's JEI to show while
 * they are in a minigame, applied through {@code client.compat.jei.JeiBans} (every stack whose item isn't in the set
 * is taken out of JEI's list, and put back when the view clears or the player logs out). Since 0.1.82.
 */
public final class MatchViewClient {
    private static @Nullable Set<ResourceLocation> allowed;

    private MatchViewClient() {
    }

    /** A view from the server, on the client thread. */
    public static void onView(boolean active, List<String> items) {
        if (!active) {
            allowed = null;
        } else {
            Set<ResourceLocation> set = new HashSet<>();
            for (String id : items) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl != null) set.add(rl);
            }
            allowed = set;
        }
        Camafy.LOGGER.info("[Camafy] JEI match view: {}", allowed == null ? "cleared" : allowed.size() + " item(s)");
        if (ModPresence.isLoaded("jei")) net.camacraft.camafy.client.compat.jei.JeiBans.reapply();
    }

    /** Logging out: the whole list back. */
    public static void clear() {
        if (allowed == null) return;
        allowed = null;
        if (ModPresence.isLoaded("jei")) net.camacraft.camafy.client.compat.jei.JeiBans.reapply();
    }

    public static boolean isActive() {
        return allowed != null;
    }

    /** Whether the view lets this stack's item show (true when no view is set). */
    public static boolean allows(ItemStack stack) {
        Set<ResourceLocation> set = allowed;
        if (set == null) return true;
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id != null && set.contains(id);
    }

    public static int size() {
        Set<ResourceLocation> set = allowed;
        return set == null ? -1 : set.size();
    }
}
