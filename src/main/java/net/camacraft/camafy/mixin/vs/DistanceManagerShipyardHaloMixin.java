package net.camacraft.camafy.mixin.vs;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.compat.vs.impl.ShipyardChunkGen;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/**
 * The ticket manager's half of {@code valkyrienSkies.shipyardChunksWithoutHalo} ({@link ShipyardChunkGen}): it holds
 * the levels of the shipyard chunks kept without a chunk holder ({@code DistanceManagerTicketTrackerMixin} fills and
 * reads them), and gives such a chunk its holder the moment a ticket of its own is added. The tracker only calls
 * {@code setLevel} when a chunk's level changes, and a ticket no stronger than the level the chunk already has by
 * spreading changes nothing: without this, vanilla would find no holder for the chunk it was just asked for ("No chunk
 * holder after ticket has been added"). Done as the tracker itself does it (the same three calls). Applied only with
 * Valkyrien Skies 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(DistanceManager.class)
public abstract class DistanceManagerShipyardHaloMixin implements ShipyardChunkGen.HaloLevels {

    @Shadow
    @Final
    Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> tickets;

    @Shadow
    @Final
    Set<ChunkHolder> chunksToUpdateFutures;

    @Shadow
    @Nullable
    protected abstract ChunkHolder getChunk(long pos);

    @Shadow
    @Nullable
    protected abstract ChunkHolder updateChunkScheduling(long pos, int level, @Nullable ChunkHolder holder, int oldLevel);

    @Unique
    private final Long2ByteOpenHashMap camafy$halo = new Long2ByteOpenHashMap();

    @Unique
    private boolean camafy$haloHere = true;

    @Override
    public boolean camafy$haloHere() {
        return camafy$haloHere;
    }

    @Override
    public void camafy$setHaloHere(boolean here) {
        camafy$haloHere = here;
    }

    @Override
    public Long2ByteOpenHashMap camafy$haloLevels() {
        return camafy$halo;
    }

    @Override
    public boolean camafy$hasOwnTicket(long pos) {
        return tickets.containsKey(pos);
    }

    @Override
    public boolean camafy$hasHolder(long pos) {
        return getChunk(pos) != null;
    }

    @Inject(method = "addTicket(JLnet/minecraft/server/level/Ticket;)V", at = @At("TAIL"))
    private void camafy$holderForOwnTicket(long pos, Ticket<?> ticket, CallbackInfo ci) {
        if (camafy$halo.isEmpty()) return;
        int level = camafy$halo.remove(pos);
        if (level == 0) return;
        ChunkHolder holder = getChunk(pos);
        int old = holder == null ? ChunkLevel.MAX_LEVEL + 1 : holder.getTicketLevel();
        if (old == level) return;
        holder = updateChunkScheduling(pos, level, holder, old);
        if (holder != null) chunksToUpdateFutures.add(holder);
        ShipyardChunkGen.givenHolder();
    }
}
