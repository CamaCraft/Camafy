package net.camacraft.camafy.mixin.mobequipment;

import net.camacraft.camafy.mobequipment.MobEquipment;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A mob a structure places as it generates (a monument's guardians, a hut's witch, a template's mobs) gets the mob
 * equipment rules as it is put into the chunk being generated, its own equipment in by then (0.1.134, patch
 * {@code mob_equipment}; {@link MobEquipment}): the head of {@code WorldGenRegion.addFreshEntity}, on whichever thread
 * generates the chunk. Only a mob noted at its {@code finalizeSpawn} is looked at; with no rules, or none noted, it reads
 * two fields. Plain Mixin.
 */
@Mixin(WorldGenRegion.class)
public abstract class WorldGenRegionAddMobMixin {
    @Inject(method = "addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"))
    private void camafy$pendingMobEquipment(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        MobEquipment.adding(entity, ((WorldGenRegion) (Object) this).getLevel());
    }
}
