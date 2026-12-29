package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.AboardPlace;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The place among a ship's blocks a player gets up to from a seat ({@link AboardPlace}). Ahead of Valkyrien Skies' own hook
 * here (priority below 1000), which sends the player where it expects the ship in two ticks and leaves the method.
 */
@Mixin(value = ServerPlayer.class, priority = 900)
public abstract class ServerPlayerPutDownMixin {
    @Inject(method = "dismountTo", at = @At("HEAD"))
    private void camafy$putDown(double x, double y, double z, CallbackInfo ci) {
        AboardPlace.puttingDown((ServerPlayer) (Object) this, x, y, z);
    }
}
