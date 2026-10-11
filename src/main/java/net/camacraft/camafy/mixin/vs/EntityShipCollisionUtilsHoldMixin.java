package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.LoadingShipHolds;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.joml.primitives.AABBd;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.mod.common.util.EntityShipCollisionUtils;

/**
 * Valkyrien Skies 2.4.11's per-ship test inside {@code isCollidingWithUnloadedShips} (the lambda given to its
 * {@code allMatch}: true when the ship can't hold the body, false when it holds it) answers "can't hold" for a ship
 * whose blocks are out of the body's reach ({@link LoadingShipHolds}). VS's own method, so no remapping; applied only
 * with VS 2.4.11 ({@code CamafyMixinPlugin}); {@code require = 0} so a VS without that lambda can't stop the game
 * starting.
 */
@Mixin(value = EntityShipCollisionUtils.class, remap = false)
public abstract class EntityShipCollisionUtilsHoldMixin {

    @Inject(method = "isCollidingWithUnloadedShips$lambda$3(Lnet/minecraft/world/entity/Entity;Lorg/joml/primitives/AABBd;Lnet/minecraft/world/level/Level;Lorg/valkyrienskies/core/api/ships/Ship;)Z",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void camafy$onlyAtItsBlocks(Entity entity, AABBd box, Level level, Ship ship, CallbackInfoReturnable<Boolean> cir) {
        if (LoadingShipHolds.enabled() && LoadingShipHolds.farFromBlocks(entity, box, ship)) cir.setReturnValue(true);
    }
}
