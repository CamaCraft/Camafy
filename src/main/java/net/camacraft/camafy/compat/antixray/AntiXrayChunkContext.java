package net.camacraft.camafy.compat.antixray;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;

/**
 * AntiXray's chunk hooks given the chunk Valkyrien Skies is emptying (0.1.118, patch {@code antixray_ship_moves}).
 *
 * <p>AntiXray 1.4 (the ore-hiding server mod) wraps the block container built in
 * {@code LevelChunkSection(Registry<Biome>)} to seed its palette with the ore states it will hide, and reads the chunk
 * the section belongs to from a thread-local its {@code ChunkAccess} constructor sets round
 * {@code replaceMissingSections} ({@code me.drex.antixray.common.util.Arguments.CHUNK_ACCESS}, with the section's Y in
 * {@code CHUNK_SECTION_INDEX}), with no check for that thread-local being empty. Vanilla builds such a section nowhere
 * else, so the assumption held until Valkyrien Skies 2.4.11's {@code moveTerrainAcrossDimensions} (a ship changing
 * dimension: VS Genesis carrying it into space or down onto a planet, a portal) emptied the ship's old shipyard chunks
 * with {@code LevelChunk.clearChunk}, which replaces every section by a new one outside any chunk constructor: the first
 * section's constructor read the chunk from the empty thread-local and the server stopped with
 * {@code NullPointerException: Cannot read field "levelHeightAccessor" because "chunkAccess" is null} (the owner's
 * server, 2026-11-23 01:32, a ship flown into space).
 *
 * <p>{@link #enter} is called at the head of {@code clearChunk} ({@code mixin.vs.ClearedChunkAntiXrayMixin}) and puts
 * the chunk being emptied and its lowest section's Y where AntiXray's constructor hook reads them, as AntiXray's own
 * chunk constructor would; {@link #exit} puts back what was there at its every return. The emptied sections then get
 * AntiXray's preset states for the chunk's bottom section (which ores they are is immaterial for an empty chunk; the
 * palette only has to be able to hold them). Found by reflection, so a build of AntiXray that keeps them elsewhere
 * leaves the patch standing down with one log line; applied only with AntiXray 1.4.x and Valkyrien Skies 2.4.11
 * ({@code CamafyMixinPlugin}); {@code -Dcamafy.antiXrayShipMoves=false} keeps the mixin out.
 */
public final class AntiXrayChunkContext {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final String ARGUMENTS = "me.drex.antixray.common.util.Arguments";

    private static volatile int state; // 0 unresolved, 1 found, 2 absent
    private static ThreadLocal<Object> chunkAccess;
    private static ThreadLocal<Object> sectionIndex;
    /** What the two thread-locals held when {@link #enter} ran on this thread (null entries: nothing), or null outside a clear. */
    private static final ThreadLocal<Object[]> SAVED = new ThreadLocal<>();
    private static int supplied;

    private AntiXrayChunkContext() {
    }

    /** Valkyrien Skies is about to replace {@code chunk}'s sections: AntiXray's section hook reads the chunk from here. */
    public static void enter(LevelChunk chunk) {
        if (!Patches.isOn("antixray_ship_moves") || !resolve()) return;
        if (chunkAccess.get() != null) return; // inside a chunk constructor already (not VS's path): AntiXray's own context stands
        SAVED.set(new Object[] {chunkAccess.get(), sectionIndex.get()});
        chunkAccess.set(chunk);
        sectionIndex.set(chunk.getMinSection());
        if (supplied++ == 0) {
            LOGGER.info("[Camafy] AntiXray's chunk hooks given the ship chunk Valkyrien Skies is emptying at {} in {} "
                    + "(patch antixray_ship_moves; the first of this run)", chunk.getPos(), chunk.getLevel().dimension().location());
        }
    }

    /** The clear is over (every return of it): what the thread-locals held is back. */
    public static void exit() {
        Object[] saved = SAVED.get();
        if (saved == null) return;
        SAVED.remove();
        chunkAccess.set(saved[0]);
        sectionIndex.set(saved[1]);
    }

    /** How many chunk clears were given the context this run (the harness reads it). */
    public static int supplied() {
        return supplied;
    }

    @SuppressWarnings("unchecked")
    private static boolean resolve() {
        if (state != 0) return state == 1;
        synchronized (AntiXrayChunkContext.class) {
            if (state != 0) return state == 1;
            try {
                Class<?> arguments = Class.forName(ARGUMENTS, false, AntiXrayChunkContext.class.getClassLoader());
                Field chunk = arguments.getField("CHUNK_ACCESS");
                Field index = arguments.getField("CHUNK_SECTION_INDEX");
                chunkAccess = (ThreadLocal<Object>) chunk.get(null);
                sectionIndex = (ThreadLocal<Object>) index.get(null);
                state = chunkAccess != null && sectionIndex != null ? 1 : 2;
            } catch (ReflectiveOperationException | RuntimeException e) {
                state = 2;
            }
            if (state == 2) {
                LOGGER.info("[Camafy] AntiXray's chunk hooks aren't where 1.4.6 keeps them ({}): patch antixray_ship_moves stands down; "
                        + "a ship changing dimension may stop the server if this AntiXray still reads the chunk from an unset thread-local", ARGUMENTS);
            }
            return state == 1;
        }
    }
}
