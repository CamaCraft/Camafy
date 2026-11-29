package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.season.dh.DhLodChunkUpdates;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks the chunk of every block change the client applies for Distant Horizons' LODs (patch
 * {@code dh_lods_follow_changes}, {@link DhLodChunkUpdates}). A single block or a section update both pass through this
 * method; a whole chunk sent again is DH's own (it takes every chunk that arrives).
 *
 * @since 0.1.134
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelDhLodMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void camafy$dhLodBlockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (oldState != newState) DhLodChunkUpdates.blockChanged((ClientLevel) (Object) this, pos, oldState, newState);
    }
}
