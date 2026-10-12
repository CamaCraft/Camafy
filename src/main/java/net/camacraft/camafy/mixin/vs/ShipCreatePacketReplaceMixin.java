package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ResentShips;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Valkyrien Skies 2.4.11's client handler for the server's "create these ships" packet (the coroutine its client network
 * manager launches per packet, {@code EO$e} in that build): before it runs, ships the client already has are taken out
 * so the copy just received replaces them ({@link ResentShips}). VS core's own class, so nothing is remapped; applied
 * only with VS 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(targets = "org.valkyrienskies.core.impl.shadow.EO$e", remap = false)
public abstract class ShipCreatePacketReplaceMixin {

    @Inject(method = "invokeSuspend", at = @At("HEAD"), remap = false)
    private void camafy$replaceResentShips(Object result, CallbackInfoReturnable<Object> cir) {
        ResentShips.beforeCreate(this);
    }
}
