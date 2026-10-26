package net.camacraft.camafy.compat.vs.impl;

import com.mojang.datafixers.util.Either;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.camacraft.camafy.compat.fantasy.FantasyWorlds;
import org.jetbrains.annotations.Nullable;
import org.valkyrienskies.mod.common.VS2ChunkAllocator;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Valkyrien Skies 2.4.11's lag spikes, and out-of-memory crashes, when several ships are created or loaded at once
 * ({@code valkyrienSkies.shipyardChunksGenerateAlone}), and what every loaded ship costs each tick after that
 * ({@code valkyrienSkies.shipyardChunksWithoutHalo}).
 *
 * <p>VS keeps a ship's blocks in ordinary chunks far out in the world, the shipyard, and loads each with a forced
 * ticket: the chunk ticks, so the 24 chunks round it have to be there in full too. Vanilla brings a chunk in by its
 * neighbours, whether it is generated or read back from disk (the neighbours are gathered before it looks at what
 * the chunk already is): biomes, surface, carvers and features each want every chunk within 8 at an earlier stage,
 * light wants those within 1. One ship chunk coming in therefore pulled hundreds of chunks through the generator or
 * off the disk, for a patch of the void that VS already keeps free of terrain and structures. Sixty-odd ships made
 * tens of thousands: the server thread lost in chunk scheduling, a heap full of half-made chunks and of the futures
 * that tie them together (measured in the pack, 6 GB heap: 64 three-by-three ships assembled at once lost the server
 * 9.7 s and filled the heap; joining a world saved with 52 ships ran it out).</p>
 *
 * <p><b>Alone.</b> A shipyard chunk's terrain stages run alone. Where vanilla gathers the chunks within 8 of one that
 * is being generated, a shipyard chunk asks for none ({@link #range}); and the stages that would read those neighbours
 * do nothing for it ({@link #generate}): structure references, noise, surface, carvers and features, none of which can
 * put anything into a chunk VS keeps empty. Biomes are still filled from the generator (a ship's grass and water keep
 * their tints). Light is left exactly as vanilla has it: a chunk is lit with its eight neighbours light-initialised,
 * and counts as loaded with them there. Mobs still get their chance to spawn. What a ship's chunks hold, how they are
 * lit, saved and sent is unchanged.</p>
 *
 * <p><b>No halo.</b> A forced ticket also spreads its level outwards, one more a chunk, and vanilla keeps a chunk
 * holder for every chunk whose level allows any stage of generation: 15 chunks out, about 1,150 holders round the
 * twelve chunks VS forces for a small ship, there only so that neighbours could be generated. They hold nothing once
 * shipyard chunks generate alone, but
 * every one is walked each tick: by vanilla's chunk ticking, by its copy of the chunk map whenever a holder comes or
 * goes, and by VS's own search for newly loaded chunks. A shipyard chunk at one of the levels kept only for terrain
 * (35 to 45), and only by spreading from another chunk's ticket, now gets no holder: its level is kept for the ticket
 * tracker in a small map on the ticket manager ({@link HaloLevels}, {@code DistanceManagerTicketTrackerMixin}), so
 * levels spread and retract exactly as before. What remains round a ship chunk is the 24 full chunks ticking needs
 * and, round those, the ring at level 34: a full chunk only counts as loaded once its eight neighbours are
 * light-initialised ({@code ChunkMap.prepareAccessibleChunk}), and a neighbour without a holder fails that for good;
 * C2ME's no-tick view distance ticks and sends block changes by exactly that future (0.1.32's first build cut the
 * ring too, and a lamp lit on a freshly assembled ship stayed dark on the client). About a hundred holders for that
 * small ship. Only holders that were never made are left out: a chunk that has one keeps it and lives on as in
 * vanilla (it is not unloaded a moment earlier than vanilla would), and a chunk with a ticket of its own (anything
 * asking for it by name, at any stage) gets its holder the moment the ticket is added
 * ({@code DistanceManagerShipyardHaloMixin}). Only with "alone" on: neighbours that generation would ask for must
 * exist.</p>
 *
 * <p><b>Worlds made while the server runs</b> (Multiworld's, Fantasy's): 0.1.46 stood both down there, because a ship
 * VS Genesis landed on a Multiworld planet lost its blocks a few ticks after it arrived (the chunk its terrain was copied
 * into replaced by an empty one). The cause was that 0.1.46 had such worlds ticked twice a server tick (Forge's loop and
 * Multiworld's own; {@code compat.fantasy.FantasyWorlds}), so their chunk tickets ran out at twice the speed; with that
 * fixed (0.1.47) the rules applied there too, and the landed ship kept its blocks and its seated rider (harness
 * {@code mw_genesis} with the rules on, a world made that session and one reopened from the save, 2026-10-23). They
 * stand down there again since 2026-10-24: a raft Genesis landed on a moon made with {@code /planet create}, carrying a
 * player who hovered beside it, crashed Valkyrien Skies two seconds later in its chunk watch tracking ("Player not
 * watching chunk that we thought they were", every time with the rules on, never with them off nor on Genesis' own
 * moon; harness {@code cel_unwatch}). {@code -Dcamafy.shipyardChunkRulesInRuntimeWorlds=true} applies them there, for
 * A/B tests.</p>
 *
 * <p>Both switches are read once for each server (a world must not change its mind half-way through a chunk) and can
 * be forced with {@code -Dcamafy.shipyardChunksGenerateAlone=} and {@code -Dcamafy.shipyardChunksWithoutHalo=}
 * (true or false) for A/B tests. Called from the chunk system's threads: nothing here touches a level's state but
 * the chunk in hand.</p>
 */
public final class ShipyardChunkGen {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("Camafy");
    /** The level of a chunk that is there in full ({@code ChunkLevel.byStatus(FullChunkStatus.FULL)}: 33). */
    private static final int FULL_LEVEL = ChunkLevel.byStatus(FullChunkStatus.FULL);
    /** The level of a full chunk's eight neighbours (34): light-initialised, what makes the full chunk count as loaded. */
    private static final int NEIGHBOUR_LEVEL = FULL_LEVEL + 1;

    private static final AtomicLong RANGES = new AtomicLong();
    private static final AtomicLong STAGES = new AtomicLong();
    private static final AtomicLong HOLDERS = new AtomicLong();
    private static final AtomicLong GIVEN = new AtomicLong();

    /** The server the switches were last read for. */
    private static volatile MinecraftServer session;
    private static volatile boolean alone;
    private static volatile boolean noHalo;

    private ShipyardChunkGen() {
    }

    /** Whether the chunk lies in Valkyrien Skies' shipyard (a fixed band of chunk coordinates far out; no level state). */
    public static boolean inShipyard(int chunkX, int chunkZ) {
        return VS2ChunkAllocator.INSTANCE.isChunkInShipyardCompanion(chunkX, chunkZ);
    }

    /** Reads the switches for this server, once (as each of its chunk maps is built, and again wherever they are used). */
    public static void open(MinecraftServer server) {
        if (session == server) return;
        synchronized (ShipyardChunkGen.class) {
            if (session == server) return;
            alone = forced("camafy.shipyardChunksGenerateAlone", CamafyConfig.shipyardChunksGenerateAlone());
            noHalo = alone && forced("camafy.shipyardChunksWithoutHalo", CamafyConfig.shipyardChunksWithoutHalo());
            session = server;
            LOGGER.info("[Camafy] Valkyrien Skies shipyard chunks: generated alone {}, without the ticket halo {} "
                    + "(valkyrienSkies.shipyardChunksGenerateAlone, shipyardChunksWithoutHalo)", alone ? "on" : "off", noHalo ? "on" : "off");
        }
    }

    private static final boolean IN_RUNTIME_WORLDS = "true".equalsIgnoreCase(System.getProperty("camafy.shipyardChunkRulesInRuntimeWorlds"));

    /** Whether these rules apply in {@code level}: everywhere but Fantasy's worlds, unless applied there for a test. */
    public static boolean appliesTo(ServerLevel level) {
        return IN_RUNTIME_WORLDS || !FantasyWorlds.isRuntimeWorld(level);
    }

    private static boolean forced(String property, boolean configured) {
        String value = System.getProperty(property);
        return value == null || value.isBlank() ? configured : Boolean.parseBoolean(value.trim());
    }

    /**
     * How far round the chunk at {@code pos} the generator needs chunks for {@code status}, a stage whose range is
     * {@code vanilla}: none for a terrain stage of a shipyard chunk (with the switch on), vanilla's otherwise. The
     * light stage keeps its neighbours.
     */
    public static int range(ServerLevel level, ChunkPos pos, ChunkStatus status, int vanilla) {
        if (vanilla <= 0 || status == ChunkStatus.LIGHT || !inShipyard(pos.x, pos.z)) return vanilla;
        open(level.getServer());
        if (!alone || !appliesTo(level)) return vanilla;
        RANGES.incrementAndGet();
        return 0;
    }

    /**
     * A stage of a shipyard chunk that was scheduled alone ({@code chunks} is just the chunk, for a stage that takes
     * neighbours), done without them; null for everything else, which runs as vanilla (and C2ME) run it. Decided by
     * what was scheduled, not by the switch.
     */
    @Nullable
    public static CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> generate(
            ChunkStatus status, Executor executor, ServerLevel level, ChunkGenerator generator, List<ChunkAccess> chunks) {
        if (chunks.size() != 1 || status.getRange() <= 0) return null;
        ChunkAccess chunk = chunks.get(0);
        ChunkPos pos = chunk.getPos();
        if (!inShipyard(pos.x, pos.z)) return null;
        if (status == ChunkStatus.LIGHT) return null; // light: vanilla's, with the neighbours vanilla gathers
        STAGES.incrementAndGet();
        if (status == ChunkStatus.BIOMES) {
            // the generator's biomes, as before (what tints a ship's grass, leaves and water)
            WorldGenRegion region = new WorldGenRegion(level, chunks, status, -1);
            return generator.createBiomes(executor, level.getChunkSource().randomState(), Blender.empty(),
                    level.structureManager().forWorldGenRegion(region), chunk).thenApply(done -> finish(done, status));
        }
        // structure references, noise, surface, carvers, features: nothing to do in a chunk VS keeps empty
        return CompletableFuture.completedFuture(finish(chunk, status));
    }

    private static Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure> finish(ChunkAccess chunk, ChunkStatus status) {
        if (chunk instanceof ProtoChunk proto && !proto.getStatus().isOrAfter(status)) proto.setStatus(status);
        return Either.left(chunk);
    }

    /**
     * Whether a shipyard chunk whose tickets only give it one of the terrain levels (35 to 45) is kept without a chunk
     * holder this session ({@code valkyrienSkies.shipyardChunksWithoutHalo}, read when the server's chunk maps are built).
     */
    public static boolean noHalo() {
        return noHalo;
    }

    /**
     * Whether {@code level} is one a chunk is only kept at for other chunks' terrain stages (35 to 45). Level 34 is not:
     * a full chunk needs its eight neighbours there, light-initialised, to count as loaded.
     */
    public static boolean haloLevel(int level) {
        return level > NEIGHBOUR_LEVEL && level <= ChunkLevel.MAX_LEVEL;
    }

    /** Counts a level update of a shipyard chunk that kept no holder (for the pack harness). */
    public static void spared() {
        HOLDERS.incrementAndGet();
    }

    /** Counts a chunk kept without a holder that got one because a ticket of its own was added (for the pack harness). */
    public static void givenHolder() {
        GIVEN.incrementAndGet();
    }

    /**
     * What a level's ticket manager keeps for the shipyard chunks it holds without a chunk holder (implemented on
     * {@code DistanceManager} by {@code DistanceManagerShipyardHaloMixin}). Server thread only.
     */
    public interface HaloLevels {

        /** The ticket levels (34 to 45) of the shipyard chunks kept without a holder, by chunk. */
        it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap camafy$haloLevels();

        /** Whether the chunk has a ticket of its own (as opposed to a level spread from another chunk's). */
        boolean camafy$hasOwnTicket(long pos);

        /** Whether the chunk map holds a chunk holder for the chunk (one that is on its way out counts). */
        boolean camafy$hasHolder(long pos);

        /** Whether this ticket manager's world keeps halo chunks without holders ({@link #appliesTo}; set as its chunk map is built). */
        boolean camafy$haloHere();

        void camafy$setHaloHere(boolean here);
    }

    /** How many times a shipyard chunk was scheduled without its neighbours (for the pack harness). */
    public static long rangesCut() {
        return RANGES.get();
    }

    /** How many generation stages of shipyard chunks were done alone (for the pack harness). */
    public static long stagesAlone() {
        return STAGES.get();
    }

    /** How many level updates of shipyard chunks were answered "not loaded" instead of keeping a holder (for the pack harness). */
    public static long holdersSpared() {
        return HOLDERS.get();
    }

    /** How many chunks kept without a holder got one when a ticket of their own was added (for the pack harness). */
    public static long holdersGiven() {
        return GIVEN.get();
    }
}
