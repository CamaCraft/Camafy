package net.camacraft.camafy.mixin.client.jei.start;

import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The tag these get is JEI's own already: copied by {@code TypedItemStack.create}, or the tag of another of them, which
 * nothing changes. The second copy is left out.
 */
@Pseudo
@Mixin(targets = {"mezz.jei.common.ingredients.itemStacks.NormalizedTypedItemStack",
        "mezz.jei.common.ingredients.itemStacks.FullTypedItemStack"}, remap = false)
public abstract class TypedItemStackOneCopyMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "copyTag(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;", remap = false), remap = false, require = 0)
    private CompoundTag camafy$asItIs(CompoundTag tag) {
        return tag;
    }
}
