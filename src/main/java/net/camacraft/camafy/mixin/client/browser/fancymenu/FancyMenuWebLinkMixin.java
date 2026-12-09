package net.camacraft.camafy.mixin.client.browser.fancymenu;

import net.camacraft.camafy.client.browser.LinkRouting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code browser_links} (0.1.147): FancyMenu 3 opens its "open link" actions and its menus' links with a system
 * command of its own instead of the game's, so they are offered to {@link LinkRouting} here as the game's are.
 * By name ({@code CamafyMixinPlugin} applies it only with FancyMenu 3); {@code require = 0}: a FancyMenu without the
 * method is left alone.
 */
@Pseudo
@Mixin(targets = "de.keksuccino.fancymenu.util.WebUtils", remap = false)
public abstract class FancyMenuWebLinkMixin {
    @Inject(method = "openWebLink(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void camafy$offerToTheGame(String url, CallbackInfo ci) {
        if (LinkRouting.takeOver(url)) ci.cancel();
    }
}
