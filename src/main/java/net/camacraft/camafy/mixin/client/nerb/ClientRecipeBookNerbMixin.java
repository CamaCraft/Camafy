package net.camacraft.camafy.mixin.client.nerb;

import net.camacraft.camafy.client.compat.nerb.NerbRecipeCollections;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.RecipeBookCategories;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.crafting.Recipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Another mod's own recipe-book categories get their collections while Not Enough Recipe Book has the recipe book
 * switched off ({@link NerbRecipeCollections}; 0.1.107, switch {@code -Dcamafy.nerbRecipeCollections=false}, applied
 * only with NERB by {@code CamafyMixinPlugin}). Plain Mixin, client only. Priority 900 so the hook at the head of
 * {@code setupCollections} (which NERB cancels at its head) is reached before NERB's.
 */
@Mixin(value = ClientRecipeBook.class, priority = 900)
public abstract class ClientRecipeBookNerbMixin {

    @Inject(method = "setupCollections(Ljava/lang/Iterable;Lnet/minecraft/core/RegistryAccess;)V", at = @At("HEAD"))
    private void camafy$recipesChanged(Iterable<Recipe<?>> recipes, RegistryAccess access, CallbackInfo ci) {
        NerbRecipeCollections.recipesChanged();
    }

    @Inject(method = "getCollection(Lnet/minecraft/client/RecipeBookCategories;)Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void camafy$collectionsWithoutTheBook(RecipeBookCategories category, CallbackInfoReturnable<List<RecipeCollection>> cir) {
        List<RecipeCollection> answer = cir.getReturnValue();
        if ((answer == null || answer.isEmpty()) && NerbRecipeCollections.active()) {
            List<RecipeCollection> built = NerbRecipeCollections.collectionsFor((ClientRecipeBook) (Object) this, category);
            if (!built.isEmpty()) cir.setReturnValue(built);
        }
    }
}
