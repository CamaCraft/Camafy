package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.thirst.purity.UntaggedWater;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code thirst_untagged_water} (0.1.154): Thirst Was Taken 1.4's own mixin on this method reads
 * {@code stack.getTag().contains("Purity")} for every water container a furnace, smoker, blast furnace or campfire is
 * asked to cook, and a water bucket or water bowl nobody gave a tag (from creative mode, a kit, a shop, a recipe of
 * another mod) has none: a {@code NullPointerException} in the block entity's tick, which stops the server and stops
 * it again at every start while the item lies in the furnace. Before the mod's code runs, such a stack gets an empty
 * tag ({@link UntaggedWater}); the mod then reads it as its default purity, as it means to. Plain Mixin, an
 * {@code @Inject} at the head (it stacks with anything else there); applied with Thirst Was Taken only
 * ({@code CamafyMixinPlugin}).
 */
@Mixin(value = AbstractCookingRecipe.class, priority = 900)
public abstract class CookingRecipeUntaggedWaterMixin {

    @Inject(method = "matches(Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;)Z", at = @At("HEAD"), require = 0)
    private void camafy$tagUntaggedWater(Container container, Level level, CallbackInfoReturnable<Boolean> cir) {
        UntaggedWater.beforeCooking(container);
    }
}
