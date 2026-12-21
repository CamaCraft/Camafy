package net.camacraft.camafy.compat.thirst.purity;

import net.camacraft.camafy.compat.thirst.Thirst;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * Patch {@code thirst_untagged_water}: a water container of Thirst Was Taken's without any tag gets an empty one
 * before a cooking recipe is matched against it, so the mod's own code (which reads the tag without asking whether
 * there is one) takes it as its default purity instead of throwing.
 *
 * @since 0.1.154
 */
public final class UntaggedWater {
    private UntaggedWater() {}

    public static void beforeCooking(Container container) {
        if (container == null || container.getContainerSize() < 1) return;
        ItemStack input = container.getItem(0);
        if (input.isEmpty() || input.hasTag()) return;
        if (Thirst.isWaterContainer(input)) input.getOrCreateTag();
    }
}
