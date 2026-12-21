package net.camacraft.camafy.mixin.client.restraint;

import net.camacraft.camafy.restraint.BoundPlayers;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A bound player can't sprint ({@link BoundPlayers}, 0.1.158): the game asks this before it starts a sprint and while
 * one lasts (hunger's own rule), so a sprint, held or toggled, ends at once, and with it the swimming stroke. Plain
 * Mixin, client only; nothing while nobody is bound; {@code -Dcamafy.boundPlayers=false} leaves it out.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerBoundSprintMixin {

    @Inject(method = "hasEnoughFoodToStartSprinting", at = @At("HEAD"), cancellable = true)
    private void camafy$boundNoSprint(CallbackInfoReturnable<Boolean> cir) {
        if (!BoundPlayers.anyOnClient()) return;
        BoundPlayers.Binding b = BoundPlayers.of((LocalPlayer) (Object) this);
        if (b != null && !b.may(BoundPlayers.MAY_SPRINT)) cir.setReturnValue(false);
    }
}
