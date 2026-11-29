package net.camacraft.camafy.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Reads of a world's chunk map (0.1.134): the chunk holders players and other mods can see, the ones waiting to be
 * saved and unloaded, and its ticket manager. For {@code /camafy chunks} and the patch {@code vs_terrain_scan}
 * ({@code compat.vs.impl.VsTerrainScan}); reads only, any thread that already reads them (the server thread).
 */
@Mixin(ChunkMap.class)
public interface ChunkMapStatsAccessor {

    @Accessor("visibleChunkMap")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> camafy$visibleChunkMap();

    @Accessor("pendingUnloads")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> camafy$pendingUnloads();

    @Invoker("getDistanceManager")
    DistanceManager camafy$distanceManager();

    @Accessor("level")
    net.minecraft.server.level.ServerLevel camafy$level();
}
