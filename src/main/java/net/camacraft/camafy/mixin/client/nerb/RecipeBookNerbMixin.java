package net.camacraft.camafy.mixin.client.nerb;

import net.camacraft.camafy.client.compat.nerb.NerbRecipeCollections;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.RecipeBook;
import net.minecraft.world.item.crafting.Recipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The client's recipe book counts every recipe as known while Not Enough Recipe Book has the recipe book switched off
 * and awards none (as NERB's own {@code DISCOVERED} mode does), so a mod's screen that lists only known recipes
 * (Biomancy's Bio-Forge) lists them ({@link NerbRecipeCollections}; 0.1.107, switch
 * {@code -Dcamafy.nerbRecipeCollections=false}, applied only with NERB). Only the client's book
 * ({@link ClientRecipeBook}): the server's, which {@code doLimitedCrafting} reads, is left as it is. In the client
 * mixin list, so {@link ClientRecipeBook} is never named on a dedicated server. No coremod of the pack touches these
 * methods.
 */
@Mixin(RecipeBook.class)
public abstract class RecipeBookNerbMixin {

    @Inject(method = "contains(Lnet/minecraft/resources/ResourceLocation;)Z", at = @At("HEAD"), cancellable = true)
    private void camafy$knownById(ResourceLocation id, CallbackInfoReturnable<Boolean> cir) {
        if (id != null && (Object) this instanceof ClientRecipeBook && NerbRecipeCollections.active()) cir.setReturnValue(true);
    }

    @Inject(method = "contains(Lnet/minecraft/world/item/crafting/Recipe;)Z", at = @At("HEAD"), cancellable = true)
    private void camafy$known(Recipe<?> recipe, CallbackInfoReturnable<Boolean> cir) {
        if (recipe != null && (Object) this instanceof ClientRecipeBook && NerbRecipeCollections.active()) cir.setReturnValue(true);
    }
}
