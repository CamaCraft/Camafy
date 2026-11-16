package net.camacraft.camafy.mixin.enchant;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ResultContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An anvil's input and result containers (the enchantment rules at the anvil, 0.1.109). */
@Mixin(ItemCombinerMenu.class)
public interface ItemCombinerMenuAccessor {
    @Accessor("inputSlots")
    Container camafy$inputSlots();

    @Accessor("resultSlots")
    ResultContainer camafy$resultSlots();
}
