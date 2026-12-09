package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.vs.ShipFurniture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniondc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Patch {@code ship_cushions}: VS Genesis 0.7 turns each entity it takes along on a ship's travel between a planet and
 * space by the travel's rotation ({@code EntityTeleporter.teleportEntity}, {@code rotateLookAngles}); an entity kept in a
 * ship's shipyard (a cushion, an armour stand, a seat) faces the ship's own way, which the ship's new turn carries, so it
 * is taken across unturned ({@link ShipFurniture#facingThroughTravel}). Its passengers are still turned as Genesis turns
 * them. Plain Mixin, {@code @Pseudo}; only with Genesis 0.7 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.impl.EntityTeleporter", remap = false)
public abstract class GenesisShipyardFacingMixin {

    @ModifyVariable(method = "teleportEntity(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lorg/joml/Quaterniondc;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private static Quaterniondc camafy$shipyardKeepsFacing(Quaterniondc rotation, Entity entity, ServerLevel newLevel, Vec3 newPos,
                                                           Quaterniondc sameRotation) {
        return ShipFurniture.facingThroughTravel(entity, newLevel, rotation);
    }
}
