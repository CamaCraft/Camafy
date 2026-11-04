package net.camacraft.camafy.mixin.bans;

import net.camacraft.camafy.bans.BanRecipes;
import net.camacraft.camafy.bans.ItemBans;
import net.camacraft.camafy.bans.RawRecipes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The {@code recipe} kind of an item ban as a lookup filter (0.1.71, {@code bans.BanRecipes}): the recipes stay loaded
 * and synced, but {@code byType} (behind {@code getRecipeFor}, {@code getRecipesFor}, {@code getAllRecipesFor},
 * {@code getRemainingItemsFor} and the crafting menus, furnaces and stonecutters that call them), {@code byKey} (the
 * recipe book's click, {@code /recipe}) and {@code getRecipes} (the client's recipe book, Create's recipe finder)
 * answer without the recipes whose result is banned. The filtered maps are kept on the manager and dropped when the
 * list changes or the recipes are reloaded; with no recipe ban in force every injection returns at once. Plain RETURN
 * injections, both sides.
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerBansMixin implements RawRecipes {
    @Shadow
    private Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes;

    @Unique
    private Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> camafy$filteredByType = new ConcurrentHashMap<>();
    @Unique
    private volatile Collection<Recipe<?>> camafy$filteredAll;
    @Unique
    private int camafy$cacheRevision = -1;
    @Unique
    private Object camafy$cacheFrom;

    @Unique
    private synchronized void camafy$freshen() {
        int revision = ItemBans.revision();
        if (revision == camafy$cacheRevision && camafy$cacheFrom == recipes) return;
        camafy$filteredByType = new ConcurrentHashMap<>();
        camafy$filteredAll = null;
        camafy$cacheRevision = revision;
        camafy$cacheFrom = recipes;
    }

    @Inject(method = "byType", at = @At("RETURN"), cancellable = true)
    private void camafy$filterByType(RecipeType<?> type, CallbackInfoReturnable<Map<ResourceLocation, Recipe<?>>> cir) {
        if (!BanRecipes.active()) return;
        camafy$freshen();
        Map<ResourceLocation, Recipe<?>> raw = cir.getReturnValue();
        if (raw == null || raw.isEmpty()) return;
        Map<ResourceLocation, Recipe<?>> filtered = camafy$filteredByType.computeIfAbsent(type, t -> BanRecipes.filter(raw));
        if (filtered != raw) cir.setReturnValue(filtered);
    }

    @Inject(method = "byKey", at = @At("RETURN"), cancellable = true)
    private void camafy$filterByKey(ResourceLocation id, CallbackInfoReturnable<Optional<? extends Recipe<?>>> cir) {
        if (!BanRecipes.active()) return;
        Optional<? extends Recipe<?>> found = cir.getReturnValue();
        if (found != null && found.isPresent() && BanRecipes.isBanned(found.get())) cir.setReturnValue(Optional.empty());
    }

    @Inject(method = "getRecipes", at = @At("RETURN"), cancellable = true)
    private void camafy$filterAll(CallbackInfoReturnable<Collection<Recipe<?>>> cir) {
        if (!BanRecipes.active()) return;
        camafy$freshen();
        Collection<Recipe<?>> all = camafy$filteredAll;
        if (all == null) {
            all = BanRecipes.filter(cir.getReturnValue());
            camafy$filteredAll = all;
        }
        cir.setReturnValue(all);
    }

    @Override
    public Collection<Recipe<?>> camafy$rawRecipes() {
        List<Recipe<?>> out = new ArrayList<>();
        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> all = recipes;
        if (all != null) for (Map<ResourceLocation, Recipe<?>> byType : all.values()) out.addAll(byType.values());
        return out;
    }
}
