package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.Celestials;
import net.camacraft.camafy.compat.genesis.GenesisRiders;
import net.camacraft.camafy.compat.genesis.GenesisTravelMotion;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniondc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Each entity VS Genesis 0.7 moves with a ship between a planet and space ({@code EntityTeleporter
 * .teleportEntityAndPassengers}, passengers included): its departure ({@link GenesisTravelMixin}) and its motion carried
 * ({@link GenesisTravelMotion}); an entity VS carries on one of the travel's ships is moved by Camafy instead
 * ({@link GenesisRiders}, patch {@code genesis_riders}), which runs this same method once for it.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.impl.EntityTeleporter", remap = false)
public abstract class GenesisEntityTravelMixin {

    @Inject(method = "teleportEntityAndPassengers(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lorg/joml/Quaterniondc;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), remap = false, require = 0, cancellable = true)
    private static void camafy$entityTravels(Entity entity, ServerLevel newLevel, Vec3 position, Quaterniondc rotation,
                                             CallbackInfoReturnable<Entity> cir) {
        // a rider VS carries on a travelling ship: Camafy places it (this method again, let through) and answers for Genesis
        GenesisRiders.Placed placed = GenesisRiders.place(entity, newLevel, position, rotation);
        if (placed != null) {
            cir.setReturnValue(placed.moved());
            return;
        }
        Celestials.entityTravels(entity);
        GenesisTravelMotion.entityMoving(entity);
    }

    @Inject(method = "teleportEntityAndPassengers(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lorg/joml/Quaterniondc;)Lnet/minecraft/world/entity/Entity;",
            at = @At("RETURN"), remap = false, require = 0)
    private static void camafy$entityTravelled(Entity entity, ServerLevel newLevel, Vec3 position, Quaterniondc rotation,
                                               CallbackInfoReturnable<Entity> cir) {
        GenesisTravelMotion.entityMoved(cir.getReturnValue(), rotation);
    }

    @Inject(method = "teleportEntityAndPassengers(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$entityTravelsUnturned(Entity entity, ServerLevel newLevel, Vec3 position, CallbackInfo ci) {
        Celestials.entityTravels(entity);
    }
}
