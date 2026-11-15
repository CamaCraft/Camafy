package net.camacraft.camafy.client.compat.nerb;

import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.RecipeBookCategories;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.client.RecipeBookManager;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Recipe collections for the screens of other mods that list recipes from the player's recipe book, while Not Enough
 * Recipe Book has it switched off (0.1.107; switch {@code -Dcamafy.nerbRecipeCollections=false}).
 * <p>
 * NERB (in any mode but {@code DISCOVERED}) cancels {@code ClientRecipeBook.setupCollections}, so the client's recipe
 * book holds no collections, and stops recipes being awarded, so it knows none. That is NERB's point: the vanilla
 * recipe book is gone (its button toggles JEI). Biomancy's Bio-Forge, though, builds its whole recipe list from
 * {@code ClientRecipeBook.getCollection} for its own categories and shows only recipes the book knows: with NERB it
 * listed nothing and could make nothing (Biomancy logs "not compatible with NERB" for this). Here an empty answer of
 * {@code getCollection} for a category of a mod's own recipe type (one with a Forge category finder,
 * {@code RecipeBookManager.findCategories}; vanilla's types are left alone, as are aggregates of vanilla's) is
 * answered with collections built the way vanilla builds them, from the level's recipes, once per level and recipe
 * sync; and the client's book counts every recipe as known, as NERB's {@code DISCOVERED} mode does. The server's
 * recipe book is untouched: the server never asks it for the Bio-Forge.
 */
public final class NerbRecipeCollections {
    private static Map<RecipeBookCategories, List<RecipeCollection>> collections;
    private static ClientLevel builtFor;
    private static Boolean active;

    private NerbRecipeCollections() {
    }

    /** Whether NERB is there and has the recipe book switched off (its DISCOVERED mode builds the collections itself). */
    public static boolean active() {
        Boolean a = active;
        if (a == null) {
            a = ModList.get() != null && ModList.get().isLoaded("nerb") && !nerbDiscoversRecipes();
            active = a;
        }
        return a;
    }

    private static boolean nerbDiscoversRecipes() {
        try {
            Object config = Class.forName("it.hurts.octostudios.nerb.common.init.ConfigRegistry").getField("CONFIG").get(null);
            Object mode = config.getClass().getMethod("getButtonMode").invoke(config);
            return mode != null && "DISCOVERED".equals(String.valueOf(mode));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** The client's recipes are being set up again (a join or a sync after /reload): build afresh when next asked. */
    public static void recipesChanged() {
        collections = null;
        builtFor = null;
        active = null;
    }

    /** The collections for {@code category}, or an empty list when it is not one of a mod's own. */
    public static List<RecipeCollection> collectionsFor(ClientRecipeBook book, RecipeBookCategories category) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return Collections.emptyList();
        if (collections == null || builtFor != level) {
            collections = build(book, level, level.registryAccess());
            builtFor = level;
        }
        return collections.getOrDefault(category, Collections.emptyList());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<RecipeBookCategories, List<RecipeCollection>> build(ClientRecipeBook book, ClientLevel level, RegistryAccess access) {
        // category -> group -> recipes, in the order the recipe manager gives them (vanilla's categorizeAndGroupRecipes)
        Map<RecipeBookCategories, Map<String, List<Recipe<?>>>> grouped = new LinkedHashMap<>();
        int ungrouped = 0;
        for (Recipe<?> recipe : level.getRecipeManager().getRecipes()) {
            if (recipe.isSpecial() || recipe.isIncomplete()) continue;
            RecipeBookCategories category;
            try {
                category = RecipeBookManager.findCategories((RecipeType) recipe.getType(), (Recipe) recipe);
            } catch (RuntimeException e) {
                continue;
            }
            if (category == null) continue;
            String group = recipe.getGroup();
            String key = group == null || group.isEmpty() ? "\u0000" + (ungrouped++) : group;
            grouped.computeIfAbsent(category, c -> new LinkedHashMap<>()).computeIfAbsent(key, k -> new ArrayList<>()).add(recipe);
        }
        Map<RecipeBookCategories, List<RecipeCollection>> out = new LinkedHashMap<>();
        grouped.forEach((category, groups) -> {
            List<RecipeCollection> list = new ArrayList<>();
            for (List<Recipe<?>> recipes : groups.values()) {
                RecipeCollection collection = new RecipeCollection(access, recipes);
                collection.updateKnownRecipes(book);
                list.add(collection);
            }
            out.put(category, list);
        });
        // a search tab holds what its member tabs hold, as in vanilla
        RecipeBookManager.getAggregateCategories().forEach((aggregate, members) -> {
            List<RecipeCollection> list = new ArrayList<>();
            for (RecipeBookCategories member : members) list.addAll(out.getOrDefault(member, Collections.emptyList()));
            if (!list.isEmpty()) out.put(aggregate, list);
        });
        return out;
    }
}
