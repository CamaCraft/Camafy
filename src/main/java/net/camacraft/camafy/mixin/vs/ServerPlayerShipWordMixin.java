package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.AwaitsAnswer;
import net.camacraft.camafy.compat.vs.impl.ShipCarryVs;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/**
 * Counts a player's moves since their client last said which ship it is aboard ({@link ShipCarryVs#told}): a move without
 * that word means it has left the ship. Ahead of Valkyrien Skies' own hook in {@code teleport} (priority below 1000), which
 * may leave the method.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 900)
public abstract class ServerPlayerShipWordMixin implements AwaitsAnswer {
    @Shadow public ServerPlayer player;
    @Shadow @Nullable private Vec3 awaitingPositionFromClient;

    @Override
    public boolean camafy$awaitsAnswer() {
        return awaitingPositionFromClient != null;
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void camafy$countMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!player.server.isSameThread()) return;
        ShipCarryVs.moved(player, packet.hasPosition() ? new Vec3(packet.getX(0.0), packet.getY(0.0), packet.getZ(0.0)) : null);
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"))
    private void camafy$useBroughtAMove(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (player.server.isSameThread()) ShipCarryVs.broughtAMove(player);
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void camafy$wordIsVoid(double x, double y, double z, float yaw, float pitch, Set<RelativeMovement> relative, CallbackInfo ci) {
        ShipCarryVs.sentAway(player);
    }
}
