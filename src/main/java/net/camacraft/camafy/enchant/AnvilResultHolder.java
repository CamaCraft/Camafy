package net.camacraft.camafy.enchant;

import net.minecraft.world.inventory.AnvilMenu;
import org.jetbrains.annotations.Nullable;

/**
 * An anvil's result container, told which anvil it belongs to ({@code mixin.enchant.AnvilMenuMarkMixin}) so the result
 * it is given is held to the enchantment rules ({@code mixin.enchant.ResultContainerAnvilMixin}). 0.1.109.
 */
public interface AnvilResultHolder {
    void camafy$setAnvil(@Nullable AnvilMenu anvil);

    @Nullable
    AnvilMenu camafy$anvil();
}
