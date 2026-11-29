package net.camacraft.camafy.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.mixin.ChunkMapStatsAccessor;
import net.camacraft.camafy.mixin.DistanceManagerStatsAccessor;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;

import java.lang.reflect.Field;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /camafy chunks [<dimension>]} (0.1.134): what holds a world's chunks in memory, for a server that runs short
 * of memory or slows down while a pre-generator runs. Per world: the chunk holders (every chunk in memory at any stage
 * of generation) by how far they are loaded (generating, full, ticking, entities ticking), the holders waiting to be
 * saved and unloaded, the chunks that have tickets of their own by ticket type (players, spawn, forced, portals, a
 * pre-generator's, ships), Valkyrien Skies' terrain chunks when VS is there, and the heap. Reads only; a few
 * milliseconds for tens of thousands of chunks. Staff: {@code camafy.command.camafy.chunks} (level 2).
 */
public final class ChunksCommand {
    private ChunksCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("chunks")
                .requires(Permissions.require("camafy", "command.camafy.chunks", 2))
                .executes(ctx -> {
                    int n = 0;
                    StringBuilder out = new StringBuilder();
                    for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
                        if (level.getChunkSource().getLoadedChunksCount() == 0) continue;
                        if (n++ > 0) out.append('\n');
                        out.append(report(level));
                    }
                    out.append('\n').append(heap());
                    ctx.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
                    return n;
                })
                .then(Commands.argument("dimension", DimensionArgument.dimension()).executes(ctx -> {
                    ServerLevel level = DimensionArgument.getDimension(ctx, "dimension");
                    String text = report(level) + "\n" + heap();
                    ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                    return level.getChunkSource().getLoadedChunksCount();
                }));
    }

    /** One world's lines. Server thread. */
    public static String report(ServerLevel level) {
        ChunkMapStatsAccessor map = (ChunkMapStatsAccessor) level.getChunkSource().chunkMap;
        Long2ObjectLinkedOpenHashMap<ChunkHolder> visible = map.camafy$visibleChunkMap();
        EnumMap<FullChunkStatus, Integer> byStatus = new EnumMap<>(FullChunkStatus.class);
        for (ChunkHolder h : visible.values()) byStatus.merge(h.getFullStatus(), 1, Integer::sum);
        Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> tickets = ((DistanceManagerStatsAccessor) map.camafy$distanceManager()).camafy$tickets();
        Map<String, Integer> byType = new HashMap<>();
        for (SortedArraySet<Ticket<?>> set : tickets.values()) {
            for (Ticket<?> t : set) byType.merge(t.getType().toString(), 1, Integer::sum);
        }
        StringBuilder s = new StringBuilder(level.dimension().location().toString()).append(": ")
                .append(String.format(Locale.ROOT, "%,d", visible.size())).append(" chunks in memory (")
                .append(byStatus.getOrDefault(FullChunkStatus.INACCESSIBLE, 0)).append(" generating, ")
                .append(byStatus.getOrDefault(FullChunkStatus.FULL, 0)).append(" full, ")
                .append(byStatus.getOrDefault(FullChunkStatus.BLOCK_TICKING, 0)).append(" ticking, ")
                .append(byStatus.getOrDefault(FullChunkStatus.ENTITY_TICKING, 0)).append(" with entities ticking), ")
                .append(map.camafy$pendingUnloads().size()).append(" waiting to unload; ")
                .append(tickets.size()).append(" with tickets of their own");
        if (!byType.isEmpty()) {
            s.append(" (");
            int i = 0;
            for (Map.Entry<String, Integer> e : byType.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).toList()) {
                if (i++ > 0) s.append(", ");
                if (i > 8) {
                    s.append("...");
                    break;
                }
                s.append(e.getKey()).append(' ').append(e.getValue());
            }
            s.append(')');
        }
        int vs = vsKnownChunks(level);
        if (vs >= 0) s.append("; ").append(vs).append(" in Valkyrien Skies' terrain");
        return s.toString();
    }

    private static Field vsKnown;
    private static boolean vsLooked;

    /** The size of VS 2.4.11's terrain set ({@code vs$knownChunks} on the world), or -1 without it. */
    private static int vsKnownChunks(ServerLevel level) {
        if (!vsLooked) {
            vsLooked = true;
            try {
                vsKnown = ServerLevel.class.getDeclaredField("vs$knownChunks");
                vsKnown.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException e) {
                vsKnown = null;
            }
        }
        if (vsKnown == null) return -1;
        try {
            return vsKnown.get(level) instanceof Map<?, ?> m ? m.size() : -1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    private static String heap() {
        Runtime r = Runtime.getRuntime();
        long used = (r.totalMemory() - r.freeMemory()) >> 20, max = r.maxMemory() >> 20;
        return String.format(Locale.ROOT, "heap: %,d of %,d MiB in use (the collector's young space counts until its next pass)", used, max);
    }
}
