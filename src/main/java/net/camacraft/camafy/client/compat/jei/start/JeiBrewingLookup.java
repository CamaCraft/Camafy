package net.camacraft.camafy.client.compat.jei.start;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * JEI's brewing recipes by themselves (patch {@code jei_faster_start}): for every potion and reagent that brew something
 * JEI reads the whole set of recipes found so far for the one equal to the new one, in each of its rounds. The recipes
 * have a hash (their id's), so the equal one is looked up instead.
 */
public final class JeiBrewingLookup {
    private static Collection<?> owner;
    private static Map<Object, Object> known = Map.of();

    private JeiBrewingLookup() {
    }

    /** The recipes of {@code recipes} that can equal {@code recipe}: one or none. */
    public static Stream<?> equalTo(Collection<?> recipes, Object recipe) {
        if (owner != recipes) {
            owner = recipes;
            known = new HashMap<>();
            for (Object r : recipes) known.put(r, r);
        }
        Object found = known.get(recipe);
        return found == null ? Stream.empty() : Stream.of(found);
    }

    public static void added(Collection<?> recipes, Object recipe) {
        if (owner != recipes) return;
        known.remove(recipe);
        known.put(recipe, recipe);
    }

    static void clear() {
        owner = null;
        known = Map.of();
    }
}
