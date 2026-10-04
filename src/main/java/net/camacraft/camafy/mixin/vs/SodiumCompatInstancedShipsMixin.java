package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.client.vs.instancing.InstancedShips;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.core.api.ships.ClientShip;

/**
 * Where Valkyrien Skies 2.4.11 draws a ship's chunk sections under Embeddium: {@code SodiumCompat.vsRenderLayer} goes
 * through the ships' render lists and, for each ship and render pass, sets the ship's model-view matrix and has
 * Embeddium's chunk renderer draw that ship's sections (the body of its {@code forEach}, this synthetic method). A ship
 * that {@link InstancedShips} is drawing as an instance of its family's model is skipped here; its render list is left
 * alone (its block entities are drawn from it, and Embeddium keeps its sections built, so the ship is back the frame it
 * leaves its family). Client only; applied only with Valkyrien Skies 2.4.11, Flywheel 1.0 and Embeddium
 * ({@code CamafyMixinPlugin}); {@code require = 0}: without the method nothing is skipped and nothing is hidden twice
 * (the module then draws its instances over Valkyrien Skies' ships, which {@code InstancedShips} notices: no skipped
 * draws).
 *
 * @since 0.1.31
 */
@Mixin(targets = "org.valkyrienskies.mod.compat.SodiumCompat", remap = false)
public abstract class SodiumCompatInstancedShipsMixin {
    @Inject(method = "lambda$vsRenderLayer$0", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void camafy$skipInstancedShip(@Coerce Object pass, @Coerce Object matrices, double x, double y, double z,
                                                 @Coerce Object renderSectionManager, @Coerce Object commandList,
                                                 ClientShip ship, @Coerce Object renderList, CallbackInfo ci) {
        if (InstancedShips.skipVsDraw(ship.getId())) ci.cancel();
    }
}
