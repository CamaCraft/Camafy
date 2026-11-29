package net.camacraft.camafy.mixin.mobequipment;

import net.camacraft.camafy.mobequipment.MobEquipment;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A mob finalized outside Forge's redirected calls (a monster spawner fires Forge's event and calls
 * {@code finalizeSpawn} itself; a mod may too) gets the mob equipment rules as it is added to the world, before players
 * are sent its equipment (0.1.134, patch {@code mob_equipment}; {@link MobEquipment}): the head of
 * {@code ServerLevel.addFreshEntity}. Only a mob noted at its {@code finalizeSpawn} is looked at; with no rules, or none
 * noted, it reads two fields. Plain Mixin.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelAddMobMixin {
    @Inject(method = "addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"))
    private void camafy$pendingMobEquipment(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        MobEquipment.adding(entity, (ServerLevel) (Object) this);
    }
}
