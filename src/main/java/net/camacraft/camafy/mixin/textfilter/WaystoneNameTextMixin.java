package net.camacraft.camafy.mixin.textfilter;

import net.camacraft.camafy.chat.TextFilterHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A waystone's name (Waystones 14.x, {@code Waystone.setName}). Patch {@code text_filters}; idle without Waystones. */
@Pseudo
@Mixin(targets = "net.blay09.mods.waystones.core.Waystone", remap = false)
public abstract class WaystoneNameTextMixin {
    @ModifyVariable(method = "setName", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private String camafy$filterName(String name) {
        return TextFilterHooks.orStars(name);
    }
}
