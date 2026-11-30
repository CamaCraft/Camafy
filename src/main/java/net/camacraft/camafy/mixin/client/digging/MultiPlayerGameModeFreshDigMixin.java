package net.camacraft.camafy.mixin.client.digging;

import net.camacraft.camafy.compat.digging.DigSync;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every dig of a block that is still there after a finished dig starts afresh (patch {@code multimine_digging}). The
 * game ends a dig when it finishes and expects the block gone; when it stays (HT's TreeChop's chop, a refused break, a
 * block that came back) holding the button went on counting the old dig: no start packet, and {@code isDestroying}
 * false, so Jade drew no progress bar and the server timed the next finish from the first dig's start. Here the
 * finished dig's block is forgotten once its pause is over, so the game's own path starts the next dig (start packet,
 * Multimine's start, Jade's bar). Plain Mixin, one check at the head; nothing changes for a dig in progress.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeFreshDigMixin {
    @Unique
    private static final BlockPos CAMAFY$NOWHERE = new BlockPos(-1, -1, -1);

    @Shadow private BlockPos destroyBlockPos;
    @Shadow private boolean isDestroying;
    @Shadow private int destroyDelay;
    @Shadow private GameType localPlayerMode;

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"))
    private void camafy$freshDig(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (!isDestroying && destroyDelay <= 0 && pos.equals(destroyBlockPos) && !localPlayerMode.isCreative() && DigSync.on()) {
            destroyBlockPos = CAMAFY$NOWHERE;
        }
    }
}
