package net.camacraft.camafy.mixin.enchant;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.camacraft.camafy.enchant.EnchantSanitizer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraftforge.common.ForgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every stack a loot table rolls (chests, mobs, fishing, archaeology, gifts) held to the enchantment rules for loot, as
 * Forge hands the roll back: after every mod's global loot modifiers, so the ones that roll a table of their own into a
 * chest (Farmer's Delight's, Iron's Spells', Thirst's, End Remastered's) are held too. A loot modifier of Camafy's own
 * would sit in Forge's list among theirs and miss what the later ones add. Both of Forge's {@code modifyLoot} overloads
 * end here.
 *
 * @since 0.1.109
 */
@Mixin(value = ForgeHooks.class, remap = false)
public abstract class ForgeHooksLootRulesMixin {
    @Inject(method = "modifyLoot(Lnet/minecraft/resources/ResourceLocation;Lit/unimi/dsi/fastutil/objects/ObjectArrayList;Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",
            at = @At("RETURN"), remap = false)
    private static void camafy$holdLootToTheRules(ResourceLocation table, ObjectArrayList<ItemStack> generated, LootContext context,
                                                  CallbackInfoReturnable<ObjectArrayList<ItemStack>> cir) {
        EnchantSanitizer.holdLoot(cir.getReturnValue(), context.getRandom());
    }
}
