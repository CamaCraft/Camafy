package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.GenesisTravelMotion;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * The ships VS Genesis 0.7 collects for a travel ({@code ShipCollector.collectConnected}, the overload the teleporter
 * calls): their spin turned with them ({@link GenesisTravelMotion}). Plain Mixin, by name; only with Genesis 0.7.x.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.impl.ShipCollector", remap = false)
public abstract class GenesisShipSpinMixin {

    @Inject(method = "collectConnected(JLorg/joml/Vector3dc;Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)Ljava/util/Map;",
            at = @At("RETURN"), remap = false, require = 0)
    private void camafy$turnSpins(long rootShipId, Vector3dc origin, Vector3dc newPos, Quaterniondc rotation, Vector3dc velocity,
                                  Vector3dc omega, CallbackInfoReturnable<Map<Long, ?>> cir) {
        GenesisTravelMotion.turnSpins(cir.getReturnValue(), rootShipId, rotation);
    }
}
