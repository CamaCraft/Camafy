package net.camacraft.camafy.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * A world's tickets by chunk (0.1.134): which chunks something keeps loaded at their own position (players, spawn,
 * forced chunks, a pre-generator's chunks in hand, ships). For {@code /camafy chunks} and the patch
 * {@code vs_terrain_scan}; reads only, on the server thread.
 */
@Mixin(DistanceManager.class)
public interface DistanceManagerStatsAccessor {

    @Accessor("tickets")
    Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> camafy$tickets();
}
