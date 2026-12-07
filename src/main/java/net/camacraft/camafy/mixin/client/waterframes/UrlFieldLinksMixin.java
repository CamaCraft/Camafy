package net.camacraft.camafy.mixin.client.waterframes;

import net.camacraft.camafy.client.compat.waterframes.WaterFramesLinksClient;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Patch {@code waterframes_links} (0.1.144): WaterFrames 3's URL box ({@code UrlField}) reads a link the server would
 * refuse as invalid (its screen's add button stays off) and says why in its tooltip ({@link WaterFramesLinksClient}).
 * Plain Mixin, by name ({@code @Pseudo}); applied only with WaterFrames 3 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "me.srrapero720.waterframes.client.ui.screen.widget.UrlField", remap = false)
public abstract class UrlFieldLinksMixin {

    @Shadow(remap = false)
    public abstract String url();

    @Inject(method = "valid()Z", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$notAllowed(CallbackInfoReturnable<Boolean> cir) {
        if (WaterFramesLinksClient.refused(url())) cir.setReturnValue(false);
    }

    @Inject(method = "tooltip()Ljava/util/List;", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$whyNotAllowed(CallbackInfoReturnable<List<Component>> cir) {
        Component why = WaterFramesLinksClient.why(url());
        if (why != null) cir.setReturnValue(List.of(why));
    }
}
