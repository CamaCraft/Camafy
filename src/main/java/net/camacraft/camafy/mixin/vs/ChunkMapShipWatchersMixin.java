package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipChunkWatchers;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * A chunk map sends its chunks only to players in its own level ({@link ShipChunkWatchers}). Two points: the players it
 * answers for a chunk, where Valkyrien Skies 2.4.11's handler (priority 1100) adds the watchers of a ship chunk at that
 * position in any dimension (priority 1200: after it), and the send of a whole chunk to one player, which other paths
 * reach with a player chosen earlier (C2ME's deferred sends, VS's watch tasks). Applied only with VS 2.4.11
 * ({@code CamafyMixinPlugin}).
 */
@Mixin(value = ChunkMap.class, priority = 1200)
public abstract class ChunkMapShipWatchersMixin {

    @Shadow
    @Final
    ServerLevel level;

    @Inject(method = "getPlayers", at = @At("RETURN"), cancellable = true)
    private void camafy$onlyThisLevelsPlayers(ChunkPos pos, boolean onlyOnWatchDistanceEdge,
                                             CallbackInfoReturnable<List<ServerPlayer>> cir) {
        List<ServerPlayer> kept = ShipChunkWatchers.ofLevel(level, pos, cir.getReturnValue());
        if (kept != null) cir.setReturnValue(kept);
    }

    @Inject(method = "playerLoadedChunk", at = @At("HEAD"), cancellable = true)
    private void camafy$onlyToThisLevelsPlayers(ServerPlayer player, MutableObject<ClientboundLevelChunkWithLightPacket> cache,
                                               LevelChunk chunk, CallbackInfo ci) {
        if (ShipChunkWatchers.sendsAcross(level, chunk, player)) ci.cancel();
    }
}
