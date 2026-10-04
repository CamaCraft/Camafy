package net.camacraft.camafy.mixin.client.vs;

import net.camacraft.camafy.client.vs.instancing.InstancedShips;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link InstancedShips} that a block changed on the client: a ship drawn as an instance of its family's model
 * leaves the family at once and Valkyrien Skies draws it again ({@code valkyrienSkies.instancedShips}). Every block
 * change the client applies, from a single block or a section update, passes through this method. Applied only with
 * Valkyrien Skies 2.4.11, Flywheel 1.0 and Embeddium ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.31
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelInstancedShipsMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void camafy$instancedShipBlockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (oldState != newState) InstancedShips.blockChanged((ClientLevel) (Object) this, pos, oldState, newState);
    }
}
