package net.camacraft.camafy.mixin.zps;

import net.camacraft.camafy.compat.zps.ZpsChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Zero Point Systems 2.7.1's room manager asks whether a block is loaded before it reads it (patch
 * {@code zps_flames_wait_for_no_chunk}, {@link ZpsChunks}): once a second for every flame it tracks ({@code burnFlames}) and
 * every tick for each active room's anchor ({@code leak}). The game's answer is yes for a chunk that is still loading or
 * being generated, and the block read after it then waits on the server thread for that chunk. The question is answered
 * here from the chunks that are there.
 *
 * <p>Plain Mixin, by name ({@code @Pseudo}: nothing here needs Zero Point Systems to compile or to be installed), the target
 * by its runtime name ({@code m_46805_}: the call ZPS makes, as its jar has it), optional, a priority above the default so
 * that another mod's redirect of the same call wins, and applied only with Zero Point Systems 2.7.x
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "g_mungus.zps.room.RoomManager", remap = false, priority = 1500)
public abstract class ZpsRoomManagerChunkWaitMixin {

    @Redirect(method = {"burnFlames", "leak"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;m_46805_(Lnet/minecraft/core/BlockPos;)Z", remap = false),
            remap = false, require = 0)
    private boolean camafy$onlyChunksThatAreThere(ServerLevel level, BlockPos pos) {
        return ZpsChunks.mayRead(level, pos);
    }
}
