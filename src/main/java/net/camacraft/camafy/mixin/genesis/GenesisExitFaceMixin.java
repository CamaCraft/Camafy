package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.genesis.GenesisGroundFace;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A ship leaving a planet comes out over the face of the planet its world lies on ({@link GenesisGroundFace}): Genesis puts
 * it over the opposite one. Its place and its turn are both turned over. Plain Mixin, by name, optional, only with Genesis
 * 0.7.x.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.integration.PlanetToSpaceTeleporter", remap = false)
public abstract class GenesisExitFaceMixin {

    @Inject(method = "computeSpaceTarget", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void camafy$overTheGround(@Coerce Object vantage, CallbackInfoReturnable<Vector3d> cir) {
        if (CamafyConfig.genesisGroundFaceAgrees()) cir.setReturnValue(GenesisGroundFace.exitPlace(vantage, cir.getReturnValue()));
    }

    /** {@code tick} works the ship's turn out in the call: the last argument of Genesis' {@code teleportShip}. */
    @ModifyArg(method = "tick", at = @At(value = "INVOKE", target = "Lshipwrights/genesis/teleportation/DimensionTravelTeleporter;teleportShip"),
            remap = false, require = 0)
    private static Quaterniondc camafy$turnedOverTheGround(Quaterniondc rotation) {
        return CamafyConfig.genesisGroundFaceAgrees() ? GenesisGroundFace.exitTurn(rotation) : new Quaterniond(rotation);
    }
}
