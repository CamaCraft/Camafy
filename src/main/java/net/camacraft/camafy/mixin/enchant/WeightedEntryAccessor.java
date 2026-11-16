package net.camacraft.camafy.mixin.enchant;

import net.minecraft.util.random.Weight;
import net.minecraft.util.random.WeightedEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A random pick's weight set on an enchantment's candidate (the enchantment rules' {@code weight}, 0.1.109). */
@Mixin(WeightedEntry.IntrusiveBase.class)
public interface WeightedEntryAccessor {
    @Mutable
    @Accessor("weight")
    void camafy$setWeight(Weight weight);
}
