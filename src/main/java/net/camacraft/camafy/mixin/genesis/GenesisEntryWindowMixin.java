package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.GenesisEntryWindow;
import org.joml.primitives.AABBic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A ship comes in from space where the body looks as it will on arrival ({@link GenesisEntryWindow}), not when it touches it. Plain Mixin, by name, optional, only with Genesis 0.7.x. */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.integration.SpaceToPlanetTeleporter", remap = false)
public abstract class GenesisEntryWindowMixin {
    @Inject(method = "shipOverlapsCelestial", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void camafy$comesInEarlier(@Coerce Object ship, AABBic shipAabb, @Coerce Object body, long ticks, @Coerce Object registry,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && GenesisEntryWindow.within(ship, shipAabb, body, ticks, registry)) cir.setReturnValue(true);
    }
}
