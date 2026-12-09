package net.camacraft.camafy.mixin.client.browser;

import net.camacraft.camafy.client.browser.LinkRouting;
import net.minecraft.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.URL;

/**
 * Patch {@code browser_links} (0.1.147): every link the game opens ({@code openUri} and {@code openFile} end here too)
 * is offered to {@link LinkRouting} first; a web page it takes opens in the in-game browser instead of the system's.
 * Client only (the config's client list).
 */
@Mixin(Util.OS.class)
public abstract class UtilOsOpenUrlMixin {
    @Inject(method = "openUrl(Ljava/net/URL;)V", at = @At("HEAD"), cancellable = true)
    private void camafy$offerToTheGame(URL url, CallbackInfo ci) {
        if (url != null && LinkRouting.takeOver(url.toString())) ci.cancel();
    }
}
