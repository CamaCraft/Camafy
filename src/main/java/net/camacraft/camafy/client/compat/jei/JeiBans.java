package net.camacraft.camafy.client.compat.jei;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.bans.BanKind;
import net.camacraft.camafy.bans.BanList;
import net.camacraft.camafy.bans.BanRecipes;
import net.camacraft.camafy.bans.ItemBans;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The {@code jei} and {@code recipe} kinds in JEI, through its runtime API and never a restart: banned item stacks
 * taken out of JEI's ingredient list ({@code removeIngredientsAtRuntime}) and put back when a ban goes; the recipes
 * whose result is banned from recipes or from JEI hidden ({@code IRecipeManager.hideRecipes}) for vanilla's recipe
 * types (crafting, smelting, blasting, smoking, campfire, stonecutting, smithing) and unhidden when the ban goes.
 * JEI hands its runtime to {@link CamafyJeiPlugin} when it starts (after a world's recipes arrive) and takes it back
 * on a reload; each time the list in force is applied afresh. Loaded only with JEI present ({@code BansClient} gates
 * every call).
 *
 * @since 0.1.70
 */
public final class JeiBans {
    private static @Nullable IJeiRuntime runtime;
    private static final List<ItemStack> hidden = new ArrayList<>();
    private static final Map<mezz.jei.api.recipe.RecipeType<?>, List<Recipe<?>>> hiddenRecipes = new LinkedHashMap<>();
    private static final Map<RecipeType<?>, mezz.jei.api.recipe.RecipeType<?>> JEI_TYPES = new HashMap<>();

    static {
        JEI_TYPES.put(RecipeType.CRAFTING, RecipeTypes.CRAFTING);
        JEI_TYPES.put(RecipeType.SMELTING, RecipeTypes.SMELTING);
        JEI_TYPES.put(RecipeType.BLASTING, RecipeTypes.BLASTING);
        JEI_TYPES.put(RecipeType.SMOKING, RecipeTypes.SMOKING);
        JEI_TYPES.put(RecipeType.CAMPFIRE_COOKING, RecipeTypes.CAMPFIRE_COOKING);
        JEI_TYPES.put(RecipeType.STONECUTTING, RecipeTypes.STONECUTTING);
        JEI_TYPES.put(RecipeType.SMITHING, RecipeTypes.SMITHING);
    }

    private JeiBans() {
    }

    static void runtimeAvailable(IJeiRuntime newRuntime) {
        runtime = newRuntime;
        hiddenRecipes.clear(); // a new runtime's recipes come from the filtered lookups; the jei-only ones are hidden again below
        apply(ItemBans.current());
    }

    /** JEI is restarting: what was hidden stays remembered until it is seen back in a list. */
    static void runtimeUnavailable() {
        runtime = null;
        hiddenRecipes.clear();
    }

    /**
     * Puts back what an earlier list hid (only the stacks JEI's list really lacks: a restarted JEI may keep or drop
     * runtime removals) and unhides its recipes, then hides every stack and recipe the list bans. On the client thread.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void apply(BanList list) {
        IJeiRuntime r = runtime;
        if (r == null) return;
        try {
            IIngredientManager manager = r.getIngredientManager();
            if (!hidden.isEmpty()) {
                Set<ItemStack> present = ItemStackLinkedSet.createTypeAndTagSet();
                present.addAll(manager.getAllItemStacks());
                List<ItemStack> back = new ArrayList<>();
                for (ItemStack stack : hidden) if (!present.contains(stack)) back.add(stack);
                if (!back.isEmpty()) manager.addIngredientsAtRuntime(VanillaTypes.ITEM_STACK, back);
                hidden.clear();
            }
            IRecipeManager recipes = r.getRecipeManager();
            if (!hiddenRecipes.isEmpty()) {
                for (Map.Entry<mezz.jei.api.recipe.RecipeType<?>, List<Recipe<?>>> e : hiddenRecipes.entrySet()) {
                    recipes.unhideRecipes((mezz.jei.api.recipe.RecipeType) e.getKey(), (List) e.getValue());
                }
                hiddenRecipes.clear();
            }
            // a minigame's view (0.1.82): only its items stay, whatever the bans say
            if (net.camacraft.camafy.client.bans.MatchViewClient.isActive()) {
                List<ItemStack> outside = new ArrayList<>();
                for (ItemStack stack : manager.getAllItemStacks()) {
                    if (!net.camacraft.camafy.client.bans.MatchViewClient.allows(stack)) outside.add(stack);
                }
                if (!outside.isEmpty()) {
                    manager.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, outside);
                    hidden.addAll(outside);
                }
            }
            boolean enchantRules = net.camacraft.camafy.enchant.EnchantControl.hidesAnything(); // books the enchantment rules take out (0.1.109)
            if (!ItemBans.enabled() && !enchantRules) return;
            Player player = Minecraft.getInstance().player;
            if ((ItemBans.enabled() && list.has(BanKind.JEI)) || enchantRules) {
                List<ItemStack> hide = new ArrayList<>();
                for (ItemStack stack : manager.getAllItemStacks()) {
                    if (ItemBans.isBanned(stack, BanKind.JEI, player)) hide.add(stack);
                }
                if (!hide.isEmpty()) {
                    manager.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hide);
                    hidden.addAll(hide);
                }
            }
            Minecraft mc = Minecraft.getInstance();
            if (ItemBans.enabled() && mc.level != null && (list.has(BanKind.RECIPE) || list.has(BanKind.JEI))) {
                for (Map.Entry<RecipeType<?>, List<Recipe<?>>> e : BanRecipes.hiddenFromViewers(mc.level.getRecipeManager()).entrySet()) {
                    mezz.jei.api.recipe.RecipeType<?> jeiType = JEI_TYPES.get(e.getKey());
                    if (jeiType == null || e.getValue().isEmpty()) continue;
                    recipes.hideRecipes((mezz.jei.api.recipe.RecipeType) jeiType, (List) e.getValue());
                    hiddenRecipes.put(jeiType, e.getValue());
                }
            }
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] item bans: JEI's lists couldn't be changed: {}", e.toString());
        }
    }

    /** The list in force applied again (a match view set or cleared). On the client thread. @since 0.1.82 */
    public static void reapply() {
        apply(ItemBans.current());
    }

    /** JEI's runtime while it has one (the harness reads it), else null. */
    public static @Nullable Object runtime() {
        return runtime;
    }

    /** How many stacks are hidden from JEI now. */
    public static int hiddenCount() {
        return hidden.size();
    }

    /** How many recipes are hidden from JEI now. */
    public static int hiddenRecipeCount() {
        int n = 0;
        for (List<Recipe<?>> l : hiddenRecipes.values()) n += l.size();
        return n;
    }
}
