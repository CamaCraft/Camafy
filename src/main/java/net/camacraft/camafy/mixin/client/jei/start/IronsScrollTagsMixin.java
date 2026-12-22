package net.camacraft.camafy.mixin.client.jei.start;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.camacraft.camafy.client.compat.jei.start.IronsScrollTags;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Iron's arcane anvil recipes take a spell's tag from {@link IronsScrollTags} while JEI starts. The result is unused. */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.jei.ArcaneAnvilJeiRecipe", remap = false)
public abstract class IronsScrollTagsMixin {
    @WrapOperation(method = {"getRecipeItems", "lambda$getRecipeItems$0", "lambda$getRecipeItems$3"}, at = @At(value = "INVOKE",
            target = "Lio/redspace/ironsspellbooks/api/spells/ISpellContainer;createScrollContainer(Lio/redspace/ironsspellbooks/api/spells/AbstractSpell;ILnet/minecraft/world/item/ItemStack;)Lio/redspace/ironsspellbooks/api/spells/ISpellContainer;",
            remap = false), remap = false, require = 0)
    @Coerce
    private static Object camafy$once(@Coerce Object spell, int level, ItemStack stack, Operation<Object> original) {
        if (IronsScrollTags.write(spell, level, stack)) return null;
        Object container = original.call(spell, level, stack);
        IronsScrollTags.learn(spell, level, stack);
        return container;
    }
}
