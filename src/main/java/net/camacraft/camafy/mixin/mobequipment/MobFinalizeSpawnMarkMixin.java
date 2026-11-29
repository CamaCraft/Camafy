package net.camacraft.camafy.mixin.mobequipment;

import net.camacraft.camafy.mobequipment.MobEquipment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A mob whose spawn is being finalized is noted, to have the mob equipment rules applied once its own equipment is in
 * (0.1.134, patch {@code mob_equipment}; {@link MobEquipment}): the head of {@code Mob.finalizeSpawn}, which every
 * vanilla mob's override reaches through {@code super}. With no rules it reads one field. Plain Mixin.
 */
@Mixin(Mob.class)
public abstract class MobFinalizeSpawnMarkMixin {
    @Inject(method = "finalizeSpawn(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/world/entity/SpawnGroupData;Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/entity/SpawnGroupData;",
            at = @At("HEAD"))
    private void camafy$noteFinalizing(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType type, SpawnGroupData data,
                                       CompoundTag tag, CallbackInfoReturnable<SpawnGroupData> cir) {
        MobEquipment.finalizing((Mob) (Object) this);
    }
}
