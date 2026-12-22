package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Writing JEI's search index needs nothing of the game's: it goes on while the game does. */
@Pseudo
@Mixin(targets = "mezz.jei.common.search.LuceneSearchStorageBuilder", remap = false)
public abstract class LuceneBuildFreeMixin {
    @Inject(method = "build", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$free(CallbackInfoReturnable<?> cir) {
        JeiBeside.enterFree();
    }

    @Inject(method = "build", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$back(CallbackInfoReturnable<?> cir) {
        JeiBeside.exitFree();
    }
}
