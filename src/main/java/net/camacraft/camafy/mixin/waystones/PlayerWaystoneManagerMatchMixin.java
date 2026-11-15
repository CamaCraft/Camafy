package net.camacraft.camafy.mixin.waystones;

import net.camacraft.camafy.compat.matchswitches.MatchSwitches;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No Waystones teleport for a player a host refuses it ({@code waystones:teleport}, {@link MatchSwitches}): Waystones
 * 14.1's {@code PlayerWaystoneManager.tryTeleport(IWaystoneTeleportContext)} is where every teleport of the mod starts
 * (a waystone, a warp stone, a scroll). Its own pre-teleport event cannot be cancelled in this version (it is no
 * cancelable Forge event), so the hook answers as a cancelled event would: Waystones' "cancelled" error, which it
 * tells the player. Plain Mixin, by name ({@code @Pseudo}), the context taken as an {@code Object}, optional; applied
 * only with Waystones and not with {@code -Dcamafy.waystonesRules=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.blay09.mods.waystones.core.PlayerWaystoneManager", remap = false)
public abstract class PlayerWaystoneManagerMatchMixin {

    @Inject(method = "tryTeleport", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$refused(@Coerce Object context, CallbackInfoReturnable<Object> cir) {
        Object refusal = net.camacraft.camafy.compat.matchswitches.WaystoneRefusal.of(context);
        if (refusal != null) cir.setReturnValue(refusal);
    }
}
