package net.camacraft.camafy.compat.thirst.purity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * What the server holds a client's "I drink the water at this block" against (patch {@code thirst_drink_reach}):
 * the block must be loaded (it is never read otherwise: a read would load or generate its chunk) and within the
 * player's block reach plus a block and a half, as Camafy's own hand drinking asks.
 *
 * @since 0.1.154
 */
public final class HandDrinkGuard {
    private HandDrinkGuard() {}

    public static boolean mayDrinkAt(ServerPlayer player, BlockPos pos) {
        if (pos == null) return false;
        double reach = player.getBlockReach() + 1.5;
        if (!(player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= reach * reach)) return false;
        return player.serverLevel().isLoaded(pos);
    }
}
