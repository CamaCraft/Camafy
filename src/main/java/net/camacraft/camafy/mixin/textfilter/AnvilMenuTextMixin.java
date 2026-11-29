package net.camacraft.camafy.mixin.textfilter;

import net.camacraft.camafy.chat.TextFilterHooks;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** An item renamed in an anvil (name tags too). Patch {@code text_filters}. */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuTextMixin {
    @ModifyVariable(method = "setItemName", at = @At("HEAD"), argsOnly = true, require = 0)
    private String camafy$filterName(String name) {
        return TextFilterHooks.orEmpty(name);
    }
}
