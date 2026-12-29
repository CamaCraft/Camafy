package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.AboardPlace;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/**
 * Before a position goes out to a player that just got out of a vehicle on a ship, or is sent back to its place aboard:
 * the ship and the place on it ({@link AboardPlace}). Ahead of Valkyrien Skies' own hook here (priority below 1000), which
 * sends a place among a ship's blocks itself and leaves the method.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 900)
public abstract class ServerTeleportAboardMixin {
    @Shadow public ServerPlayer player;
    @Shadow private int awaitingTeleport;

    /** Where the player was before the move in hand; null between moves. Server thread only. */
    @Unique
    @Nullable
    private Vec3 camafy$moveStart;

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void camafy$moveBegins(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (player.server.isSameThread()) camafy$moveStart = player.position();
    }

    @Inject(method = "handleMovePlayer", at = @At("RETURN"))
    private void camafy$moveEnds(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (player.server.isSameThread()) camafy$moveStart = null;
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void camafy$nameTheShip(double x, double y, double z, float yaw, float pitch, Set<RelativeMovement> relative, CallbackInfo ci) {
        int next = awaitingTeleport + 1;
        AboardPlace.sending(player, x, y, z, relative, next == Integer.MAX_VALUE ? 0 : next, camafy$moveStart);
    }
}
