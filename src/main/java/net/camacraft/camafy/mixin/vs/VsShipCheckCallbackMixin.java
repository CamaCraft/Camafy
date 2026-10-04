package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipyardChunkGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.valkyrienskies.core.api.util.functions.DoubleTernaryConsumer;

/**
 * Marks the callback of Valkyrien Skies 2.4.11's {@code transformToNearbyShipsAndWorld} (its world-to-ship checks:
 * fire, lava, explosions, ladders, mobs' paths) so {@code ServerChunkCacheShipyardMixin} knows a chunk load comes from
 * one ({@link ShipyardChunkGuard}). VS's own method in its Kotlin file class, so no remapping; applied only with VS
 * 2.4.11 ({@code CamafyMixinPlugin}); {@code require = 0} so a VS without that overload can't stop the game starting.
 */
@Mixin(targets = "org.valkyrienskies.mod.common.VSGameUtilsKt", remap = false)
public abstract class VsShipCheckCallbackMixin {

    @ModifyVariable(method = "transformToNearbyShipsAndWorld(Lnet/minecraft/world/level/Level;DDDDLorg/valkyrienskies/core/api/util/functions/DoubleTernaryConsumer;)V",
            at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private static DoubleTernaryConsumer camafy$markShipCheck(DoubleTernaryConsumer callback) {
        return ShipyardChunkGuard.wrap(callback);
    }
}
