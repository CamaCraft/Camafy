package net.camacraft.camafy.mixin.client.camera;

import net.camacraft.camafy.client.camera.FluidInCamera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Any block state that changes in the client level drops every camera fluid {@link FluidInCamera} keeps: {@code Level.setBlock}
 * calls {@code setBlocksDirty} for every state it changes (packets, prediction, a mod's own write), and the client level's
 * override is its only caller-visible step there.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelFluidFrameMixin {
    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void camafy$fluidFrameBlocksChanged(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        FluidInCamera.blocksChanged();
    }
}
