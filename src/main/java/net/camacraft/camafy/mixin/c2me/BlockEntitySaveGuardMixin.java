package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A block entity that throws while C2ME's thread saves its chunk is saved empty instead of costing the whole chunk its
 * changes ({@link C2meChunkSaves#save}, patch {@code c2me_chunk_saves}). The method itself runs in full inside that call.
 */
@Mixin(BlockEntity.class)
public abstract class BlockEntitySaveGuardMixin {

    @Inject(method = "saveWithFullMetadata", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$aloneIfItThrows(CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag saved = C2meChunkSaves.save((BlockEntity) (Object) this);
        if (saved != null) cir.setReturnValue(saved);
    }
}
