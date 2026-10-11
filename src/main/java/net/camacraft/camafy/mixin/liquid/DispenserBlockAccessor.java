package net.camacraft.camafy.mixin.liquid;

import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.DispenserBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** The dispenser's behaviours by item, so fluid-logging can wrap the empty bucket's ({@code FluidLogDispensers}). */
@Mixin(DispenserBlock.class)
public interface DispenserBlockAccessor {
    @Accessor("DISPENSER_REGISTRY")
    static Map<Item, DispenseItemBehavior> camafy$registry() {
        throw new AssertionError();
    }
}
