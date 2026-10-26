package net.camacraft.camafy.mixin.npc;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Optional;

/** The last entity data field every living entity has (player NPCs send nothing past it). */
@Mixin(LivingEntity.class)
public interface LivingEntityNpcAccessor {
    @Accessor("SLEEPING_POS_ID")
    static EntityDataAccessor<Optional<BlockPos>> camafy$sleepingPos() {
        throw new AssertionError();
    }
}
