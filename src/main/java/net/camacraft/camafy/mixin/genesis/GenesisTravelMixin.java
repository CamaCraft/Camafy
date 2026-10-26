package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.Celestials;
import net.camacraft.camafy.world.ClosedDimensions;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * VS Genesis 0.7's travel between a planet and space ({@code DimensionTravelTeleporter.teleportShip}): which way a call
 * goes and from which planet, held for the ship and entity teleports it makes inside it ({@link GenesisShipTravelMixin},
 * {@link GenesisEntityTravelMixin}), which record departures for {@link Celestials#departure}; and a travel into a world
 * Camafy keeps closed ({@link ClosedDimensions}) refused whole. Plain Mixin, by name,
 * optional; only with Genesis 0.7.x ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.DimensionTravelTeleporter", remap = false)
public abstract class GenesisTravelMixin {

    @Inject(method = "teleportShip", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$travelStarts(@Coerce Object ship, @Coerce Object direction, ServerLevel oldLevel, ServerLevel newLevel,
                                            @Coerce Object newPosition, @Coerce Object newRotation, CallbackInfo ci) {
        // a closed world (Camafy's worlds.closedDimensions): no landing there, the ship and its riders stay where they are
        if (ClosedDimensions.isClosed(newLevel)) {
            ClosedDimensions.tellRiders(oldLevel, ship, newLevel.dimension().location());
            ci.cancel();
            return;
        }
        Celestials.travelStarts(String.valueOf(direction), oldLevel, newLevel);
    }

    @Inject(method = "teleportShip", at = @At("RETURN"), remap = false, require = 0)
    private static void camafy$travelEnds(@Coerce Object ship, @Coerce Object direction, ServerLevel oldLevel, ServerLevel newLevel,
                                          @Coerce Object newPosition, @Coerce Object newRotation, CallbackInfo ci) {
        Celestials.travelEnds();
    }
}
