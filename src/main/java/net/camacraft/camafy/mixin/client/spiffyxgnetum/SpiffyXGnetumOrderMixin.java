package net.camacraft.camafy.mixin.client.spiffyxgnetum;

import net.camacraft.camafy.client.compat.spiffyhud.SpiffyHudOrder;
import net.minecraftforge.client.event.RenderGuiEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Spiffy x Gnetum's draw of Spiffy HUD's elements in {@code RenderGuiEvent.Pre} is put off to the chat overlay's turn
 * while Gnetum is not caching the HUD (0.1.103, {@link SpiffyHudOrder}; switch {@code -Dcamafy.spiffyHudOrder=false}).
 * Plain Mixin, by name ({@code @Pseudo}), client only, applied only with Spiffy x Gnetum 1.x
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "xyz.kohara.spiffyxgnetum.SpiffyXGnetum", remap = false)
public abstract class SpiffyXGnetumOrderMixin {

    @Inject(method = "onRenderGui(Lnet/minecraftforge/client/event/RenderGuiEvent$Pre;)V", at = @At("HEAD"),
            cancellable = true, remap = false, require = 0)
    private void camafy$putOffWithoutTheCache(RenderGuiEvent.Pre event, CallbackInfo ci) {
        if (SpiffyHudOrder.putOff(this)) ci.cancel();
    }
}
