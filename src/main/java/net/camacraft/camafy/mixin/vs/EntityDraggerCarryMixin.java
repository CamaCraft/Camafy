package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.impl.ShipCarryVs;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.util.EntityDragger;

/**
 * Before Valkyrien Skies 2.4.11's drag pass (end of every server and client tick): bodies that left the deck are let
 * go of in that same pass ({@link ShipCarry}). VS's own method on its Kotlin object, so no remapping; applied only with
 * VS 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(value = EntityDragger.class, remap = false)
public abstract class EntityDraggerCarryMixin {

    @Inject(method = "dragEntitiesWithShips", at = @At("HEAD"), remap = false)
    private void camafy$letGoOffDeck(Iterable<? extends Entity> entities, boolean preTick, CallbackInfo ci) {
        ShipCarryVs.beforeDrag(entities);
    }

    /** After the pass: the carried bodies' own steps of the tick turned with their decks (ShipCarry.stepsTurnWithTheDeck). */
    @Inject(method = "dragEntitiesWithShips", at = @At("RETURN"), remap = false)
    private void camafy$turnTheSteps(Iterable<? extends Entity> entities, boolean preTick, CallbackInfo ci) {
        ShipCarryVs.afterDrag();
    }
}
