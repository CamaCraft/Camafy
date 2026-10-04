package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipyardChunkGuard;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Inside one of Valkyrien Skies' world-to-ship checks, a full-status load of a shipyard chunk that isn't loaded and
 * holds none of a ship's blocks, or belongs to a ship VS has unloaded, is answered with an empty chunk instead of
 * loading it on the server thread
 * ({@link ShipyardChunkGuard}, {@code valkyrienSkies.shipyardReadsDontLoad}). Everything else goes on to vanilla's
 * (and C2ME's) {@code getChunk} untouched. Applied only with VS 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheShipyardMixin {

    @Shadow
    @Final
    Thread mainThread;

    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    @Nullable
    public abstract LevelChunk getChunkNow(int chunkX, int chunkZ);

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;",
            at = @At("HEAD"), cancellable = true)
    private void camafy$noEmptyShipyardLoads(int chunkX, int chunkZ, ChunkStatus status, boolean load,
                                            CallbackInfoReturnable<ChunkAccess> cir) {
        if (!load || status != ChunkStatus.FULL || !ShipyardChunkGuard.inShipCheck() || Thread.currentThread() != mainThread) return;
        if (getChunkNow(chunkX, chunkZ) != null) return;
        LevelChunk empty = ShipyardChunkGuard.emptyInstead(level, chunkX, chunkZ);
        if (empty != null) cir.setReturnValue(empty);
    }
}
