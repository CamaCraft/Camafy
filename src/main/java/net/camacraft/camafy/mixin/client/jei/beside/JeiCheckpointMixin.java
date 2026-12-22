package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Where JEI's start can stand still for the game: each ingredient, recipe, tooltip, anvil or grindstone result it looks at. */
@Pseudo
@Mixin(targets = {"mezz.jei.common.ingredients.itemStacks.TypedItemStack", "mezz.jei.library.recipes.RecipeManagerInternal",
        "mezz.jei.gui.ingredients.ListElementInfo", "mezz.jei.library.plugins.vanilla.anvil.AnvilRecipeMaker", "mezz.jei.forge.platform.RecipeHelper",
        "mezz.jei.library.plugins.vanilla.crafting.CategoryRecipeValidator", "mezz.jei.library.ingredients.subtypes.SubtypeManager",
        "mezz.jei.library.plugins.vanilla.ingredients.ItemStackHelper"}, remap = false, priority = 900)
public abstract class JeiCheckpointMixin {
    @Inject(method = {"getIngredient()Lnet/minecraft/world/item/ItemStack;", "addRecipe", "getTooltipStrings", "getAnvilOutput",
            "getGrindstoneResult", "isRecipeValid", "getSubtypeData", "isHiddenFromRecipeViewersByTags(Lnet/minecraft/core/Holder;)Z"},
            at = @At("HEAD"), remap = false, require = 0)
    private void camafy$checkpoint(CallbackInfoReturnable<?> cir) {
        JeiBeside.checkpoint();
    }
}
