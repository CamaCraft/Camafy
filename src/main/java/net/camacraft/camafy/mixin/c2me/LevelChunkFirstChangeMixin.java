package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.SpareTimeSaves;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * C2ME looks whether a block change made a chunk worth saving just before the chunk is marked as changed, so the first change
 * in a saved chunk got it onto the list only when the light changed as well ({@link SpareTimeSaves}, patch
 * {@code c2me_spare_time_saves}).
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkFirstChangeMixin {

    @Shadow
    @Final
    Level level;

    @Inject(method = "setBlockState", at = @At("RETURN"), require = 0)
    private void camafy$ontoTheList(CallbackInfoReturnable<BlockState> cir) {
        if (cir.getReturnValue() != null && level instanceof ServerLevel server) SpareTimeSaves.changed(server.getChunkSource().chunkMap, (LevelChunk) (Object) this);
    }
}
