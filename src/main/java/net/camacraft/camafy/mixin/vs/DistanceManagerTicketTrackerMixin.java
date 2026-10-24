package net.camacraft.camafy.mixin.vs;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.camacraft.camafy.compat.vs.impl.ShipyardChunkGen;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No chunk holders for the halo round Valkyrien Skies' ship chunks ({@link ShipyardChunkGen},
 * {@code valkyrienSkies.shipyardChunksWithoutHalo}). The ticket tracker spreads a ticket's level outwards and keeps
 * each chunk's level in its chunk holder, making one for every chunk whose level allows any stage of generation
 * (levels up to 45: 14 chunks out from a forced ship chunk). For a shipyard chunk at a level kept only for other
 * chunks' terrain stages (35 to 45; 34 is a full chunk's light-initialised neighbour and stays) that has no ticket of
 * its own and no holder yet, the level is kept on the ticket manager instead, in a
 * small map ({@link ShipyardChunkGen.HaloLevels}), and the chunk map is told "not loaded": no holder is made. The
 * tracker reads the level back from the map, so levels spread and retract exactly as they did. A chunk that has a
 * holder (it was loaded in full, or asked for by name) keeps it and is levelled, kept and unloaded as in vanilla; a
 * chunk with a ticket of its own, a level of a full chunk or better, and everything outside the shipyard are
 * untouched. Server thread only, as the tracker is. Applied only with Valkyrien Skies 2.4.11
 * ({@code CamafyMixinPlugin}).
 */
@Mixin(targets = "net.minecraft.server.level.DistanceManager$ChunkTicketTracker")
public abstract class DistanceManagerTicketTrackerMixin {

    @Shadow
    @Final
    DistanceManager this$0;

    @Inject(method = "getLevel", at = @At("RETURN"), cancellable = true)
    private void camafy$haloLevel(long pos, CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValueI() <= ChunkLevel.MAX_LEVEL) return;
        Long2ByteOpenHashMap halo = ((ShipyardChunkGen.HaloLevels) this$0).camafy$haloLevels();
        if (halo.isEmpty()) return;
        byte level = halo.get(pos);
        if (level != 0) cir.setReturnValue((int) level);
    }

    @ModifyVariable(method = "setLevel", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int camafy$noHaloHolder(int level, long pos, int levelAgain) {
        ShipyardChunkGen.HaloLevels manager = (ShipyardChunkGen.HaloLevels) this$0;
        Long2ByteOpenHashMap halo = manager.camafy$haloLevels();
        if (ShipyardChunkGen.haloLevel(level) && ShipyardChunkGen.noHalo() && manager.camafy$haloHere()
                && ShipyardChunkGen.inShipyard(ChunkPos.getX(pos), ChunkPos.getZ(pos))
                && !manager.camafy$hasOwnTicket(pos) && !manager.camafy$hasHolder(pos)) {
            halo.put(pos, (byte) level);
            ShipyardChunkGen.spared();
            return ChunkLevel.MAX_LEVEL + 1; // to the chunk map: not loaded
        }
        if (!halo.isEmpty()) halo.remove(pos);
        return level;
    }
}
