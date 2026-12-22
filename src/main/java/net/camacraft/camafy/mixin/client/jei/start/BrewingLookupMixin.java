package net.camacraft.camafy.mixin.client.jei.start;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import mezz.jei.api.recipe.vanilla.IJeiBrewingRecipe;
import net.camacraft.camafy.client.compat.jei.start.JeiBrewingLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;
import java.util.stream.Stream;

/** JEI finds the brewing recipe it has already by its hash ({@link JeiBrewingLookup}). */
@Pseudo
@Mixin(targets = "mezz.jei.library.util.BrewingRecipeMakerCommon", remap = false)
public abstract class BrewingLookupMixin {
    @WrapOperation(method = "getNewPotions", at = @At(value = "INVOKE",
            target = "Ljava/util/Collection;stream()Ljava/util/stream/Stream;", remap = false), remap = false, require = 0)
    private static Stream<?> camafy$byHash(Collection<?> recipes, Operation<Stream<?>> original, @Local IJeiBrewingRecipe recipe) {
        return JeiBrewingLookup.equalTo(recipes, recipe);
    }

    @WrapOperation(method = "getNewPotions", at = @At(value = "INVOKE",
            target = "Ljava/util/Collection;add(Ljava/lang/Object;)Z", remap = false), remap = false, require = 0)
    private static boolean camafy$added(Collection<?> recipes, Object recipe, Operation<Boolean> original) {
        boolean added = original.call(recipes, recipe);
        JeiBrewingLookup.added(recipes, recipe);
        return added;
    }
}
