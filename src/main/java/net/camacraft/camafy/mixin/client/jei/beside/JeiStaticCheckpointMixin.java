package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Where JEI's start can stand still for the game: each item of a creative tab, each brew, each entry of its item list. */
@Pseudo
@Mixin(targets = {"mezz.jei.library.plugins.vanilla.ingredients.ItemStackListFactory", "mezz.jei.library.util.BrewingRecipeMakerCommon", "mezz.jei.gui.ingredients.ListElementInfo"}, remap = false, priority = 900)
public abstract class JeiStaticCheckpointMixin {
    @Inject(method = {"safeGetUid", "getOutput", "createFromElement"}, at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$checkpoint(CallbackInfoReturnable<?> cir) {
        JeiBeside.checkpoint();
    }
}
