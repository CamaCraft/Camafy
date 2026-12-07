package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.Celestials;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Each ship VS Genesis 0.7 moves between a planet and space ({@code ShipTeleporter.teleportShip}); see {@link GenesisTravelMixin}. */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.impl.ShipTeleporter", remap = false)
public abstract class GenesisShipTravelMixin {

    @Inject(method = "teleportShip", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$shipTravels(long id, @Coerce Object data, ServerLevel newLevel, @Coerce Object shipWorld, CallbackInfo ci) {
        Celestials.shipTravels(id, data);
    }
}
