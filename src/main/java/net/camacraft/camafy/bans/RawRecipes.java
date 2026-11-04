package net.camacraft.camafy.bans;

import net.minecraft.world.item.crafting.Recipe;

import java.util.Collection;

/**
 * What {@code mixin.bans.RecipeManagerBansMixin} adds to every {@code RecipeManager}: the recipes as loaded, before
 * the ban filter (the set a server syncs to its clients, and what JEI's recipe hiding is computed from).
 *
 * @since 0.1.71
 */
public interface RawRecipes {
    Collection<Recipe<?>> camafy$rawRecipes();
}
