package net.camacraft.camafy.mixin.digging;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The server's record of a player's dig ({@code compat.digging.DigSync}, patch {@code multimine_digging}): the block
 * being dug and since when, and a break the server still owes the player. Accessors only (nothing injected), so nothing
 * here meets another mod's mixin into the class.
 */
@Mixin(ServerPlayerGameMode.class)
public interface ServerPlayerGameModeDigAccessor {
    @Accessor("isDestroyingBlock")
    boolean camafy$isDestroyingBlock();

    @Accessor("isDestroyingBlock")
    void camafy$setDestroyingBlock(boolean value);

    @Accessor("destroyPos")
    BlockPos camafy$destroyPos();

    @Accessor("destroyPos")
    void camafy$setDestroyPos(BlockPos pos);

    @Accessor("destroyProgressStart")
    int camafy$destroyProgressStart();

    @Accessor("destroyProgressStart")
    void camafy$setDestroyProgressStart(int tick);

    @Accessor("hasDelayedDestroy")
    boolean camafy$hasDelayedDestroy();

    @Accessor("hasDelayedDestroy")
    void camafy$setHasDelayedDestroy(boolean value);

    @Accessor("delayedDestroyPos")
    BlockPos camafy$delayedDestroyPos();
}
