package net.camacraft.camafy.bans;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The {@code recipe} kind as a lookup filter (0.1.71). The {@link RecipeManager} keeps every recipe it loaded and the
 * server still syncs the whole set, but every lookup that crafts or lists recipes ({@code byType} behind
 * {@code getRecipeFor}, {@code getRecipesFor}, {@code getAllRecipesFor} and {@code getRemainingItemsFor};
 * {@code byKey} behind the recipe book's click and {@code /recipe}; {@code getRecipes} behind the client's recipe book
 * and Create's recipe finder) leaves out the recipes whose result is a banned item, on both sides (the client filters by
 * the list its server sent). Nothing is resent, so JEI (which starts over on every recipes update, nine seconds on the
 * client thread in the main pack, twenty on the owner's machine) is left alone; its own copy of the recipes is hidden
 * through its runtime API instead ({@code client.compat.jei.JeiBans}). Until 0.1.70 the manager was rewritten and the
 * recipes packet resent on every change: the owner, 2026-11-02, "everytime I ban or unban an item on the server, the
 * clients lag extremely bad (freezes for like 20 seconds)".
 *
 * <p>Caches: whether a recipe's result is banned, by recipe id, dropped whenever the list changes
 * ({@link ItemBans#revision()}); the filtered maps live on each manager ({@code mixin.bans.RecipeManagerBansMixin}) and
 * are dropped on a list change or a recipe reload.</p>
 */
public final class BanRecipes {
    private static final Map<ResourceLocation, Boolean> BANNED = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Boolean> HIDDEN_FROM_VIEWERS = new ConcurrentHashMap<>();
    private static volatile int cachedRevision = -1;
    /** The client's registry access (set by {@code client.bans.BansClient}; the server's is found directly). */
    public static volatile @Nullable Supplier<RegistryAccess> clientRegistryAccess;

    private BanRecipes() {
    }

    /** Whether lookups filter at all: the module on and some entry with the recipe kind. */
    public static boolean active() {
        return ItemBans.enabled() && ItemBans.current().has(BanKind.RECIPE);
    }

    /** Whether the recipe's result is banned from recipes (cached by recipe id until the list changes). */
    public static boolean isBanned(Recipe<?> recipe) {
        if (recipe == null) return false;
        freshen();
        ResourceLocation id = recipe.getId();
        Boolean known = id == null ? null : BANNED.get(id);
        if (known != null) return known;
        ItemStack out = result(recipe);
        boolean banned = !out.isEmpty() && ItemBans.current().isBanned(out, BanKind.RECIPE);
        if (id != null) BANNED.put(id, banned);
        return banned;
    }

    /** Whether recipe viewers (JEI) should hide the recipe: its result banned from recipes or from JEI. */
    public static boolean isHiddenFromViewers(Recipe<?> recipe) {
        if (recipe == null) return false;
        freshen();
        ResourceLocation id = recipe.getId();
        Boolean known = id == null ? null : HIDDEN_FROM_VIEWERS.get(id);
        if (known != null) return known;
        ItemStack out = result(recipe);
        BanList list = ItemBans.current();
        boolean hidden = !out.isEmpty() && (list.isBanned(out, BanKind.RECIPE) || list.isBanned(out, BanKind.JEI));
        if (id != null) HIDDEN_FROM_VIEWERS.put(id, hidden);
        return hidden;
    }

    private static void freshen() {
        int revision = ItemBans.revision();
        if (revision == cachedRevision) return;
        synchronized (BANNED) {
            if (revision == cachedRevision) return;
            BANNED.clear();
            HIDDEN_FROM_VIEWERS.clear();
            cachedRevision = revision;
        }
    }

    /** Drops the per-recipe caches (a recipe reload: the same ids may mean other recipes). */
    public static void invalidate() {
        synchronized (BANNED) {
            BANNED.clear();
            HIDDEN_FROM_VIEWERS.clear();
            cachedRevision = -1;
        }
    }

    /** A type's recipes without the banned ones, in the manager's order (the first match wins in {@code getRecipeFor}). */
    public static <T> Map<ResourceLocation, T> filter(Map<ResourceLocation, T> raw) {
        if (raw == null || raw.isEmpty()) return raw;
        Map<ResourceLocation, T> kept = new LinkedHashMap<>(raw.size());
        for (Map.Entry<ResourceLocation, T> e : raw.entrySet()) {
            if (e.getValue() instanceof Recipe<?> recipe && isBanned(recipe)) continue;
            kept.put(e.getKey(), e.getValue());
        }
        return kept.size() == raw.size() ? raw : Collections.unmodifiableMap(kept);
    }

    /** Every recipe but the banned ones. */
    public static Collection<Recipe<?>> filter(Collection<Recipe<?>> raw) {
        if (raw == null || raw.isEmpty()) return raw;
        List<Recipe<?>> kept = new ArrayList<>(raw.size());
        for (Recipe<?> recipe : raw) if (!isBanned(recipe)) kept.add(recipe);
        return kept.size() == raw.size() ? raw : Collections.unmodifiableList(kept);
    }

    /** The recipes a manager loaded, before the filter. */
    public static Collection<Recipe<?>> rawRecipes(RecipeManager manager) {
        return manager instanceof RawRecipes raw ? raw.camafy$rawRecipes() : manager.getRecipes();
    }

    /** How many of a manager's recipes the list in force leaves out. */
    public static int bannedCount(RecipeManager manager) {
        if (!active()) return 0;
        int n = 0;
        for (Recipe<?> recipe : rawRecipes(manager)) if (isBanned(recipe)) n++;
        return n;
    }

    /** The recipes viewers should hide, by vanilla recipe type, from the manager's raw set. */
    public static Map<RecipeType<?>, List<Recipe<?>>> hiddenFromViewers(RecipeManager manager) {
        Map<RecipeType<?>, List<Recipe<?>>> out = new LinkedHashMap<>();
        BanList list = ItemBans.current();
        if (!ItemBans.enabled() || !(list.has(BanKind.RECIPE) || list.has(BanKind.JEI))) return out;
        for (Recipe<?> recipe : rawRecipes(manager)) {
            if (isHiddenFromViewers(recipe)) out.computeIfAbsent(recipe.getType(), t -> new ArrayList<>()).add(recipe);
        }
        return out;
    }

    /** The registry access recipes want for their result: the running server's, else this client's, else none. */
    static RegistryAccess registryAccess() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) return server.registryAccess();
        Supplier<RegistryAccess> client = clientRegistryAccess;
        if (client != null) {
            RegistryAccess access = client.get();
            if (access != null) return access;
        }
        return RegistryAccess.EMPTY;
    }

    /** A recipe's result, empty when the recipe can't say (some modded recipes throw for it). */
    static ItemStack result(Recipe<?> recipe) {
        try {
            ItemStack out = recipe.getResultItem(registryAccess());
            return out == null ? ItemStack.EMPTY : out;
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }
}
