package net.camacraft.camafy.mixin.vs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.compat.vs.ReachAboard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeMod;
import org.spongepowered.asm.mixin.Mixin;

/**
 * What the server asks before it lets a player use or break a block or touch a body: Valkyrien Skies' answer first (it
 * replaces the interface's), then the one from the player's place on its ship ({@link ReachAboard}).
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerReachAboardMixin extends Player {
    private ServerPlayerReachAboardMixin(Level level, BlockPos pos, float yaw, GameProfile profile) {
        super(level, pos, yaw, profile);
    }

    @Override
    public boolean canReach(BlockPos pos, double padding) {
        return super.canReach(pos, padding) || ReachAboard.block((ServerPlayer) (Object) this, pos, getBlockReach() + padding);
    }

    @Override
    public boolean canReachRaw(BlockPos pos, double padding) {
        return super.canReachRaw(pos, padding)
                || ReachAboard.block((ServerPlayer) (Object) this, pos, getAttributeValue(ForgeMod.BLOCK_REACH.get()) + padding);
    }

    @Override
    public boolean isCloseEnough(Entity entity, double distance) {
        return super.isCloseEnough(entity, distance) || ReachAboard.body((ServerPlayer) (Object) this, entity, distance);
    }
}
