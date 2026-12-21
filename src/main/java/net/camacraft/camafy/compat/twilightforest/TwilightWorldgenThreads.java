package net.camacraft.camafy.compat.twilightforest;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Twilight Forest 4.3.2508's structures decorated on several threads at once (0.1.152, patch
 * {@code twilight_worldgen_threads}). C2ME decorates chunks in parallel ({@code allowThreadedFeatures}, on by default;
 * neighbours within one chunk wait for each other, chunks further apart don't), and every chunk a structure piece
 * covers calls that piece's {@code postProcess}. Vanilla runs those calls one after another; two pieces of Twilight
 * Forest keep state between them that two threads then share:
 * <ul>
 * <li>The labyrinth's maze ({@code MinotaurMazeComponent}, 112 by 112 blocks, about 7 by 7 chunks, two levels) holds a
 * {@code TFMaze} whose {@code rand} it draws from for every chunk it lays (the torches, {@code TFMaze.shouldTorch}):
 * a {@code LegacyRandomSource} of its own after a restart, the structure start's random (shared by both levels) in the
 * session that placed it. Two chunks of one maze drawing at the same moment trip vanilla's {@code ThreadingDetector}
 * and the server stops with "Accessing LegacyRandomSource from multiple threads". The same call also puts a fresh
 * block picker into the shared maze ({@code wallBlocks}), so a wall block could be taken from another thread's picker
 * before it chose one (air: a hole in the wall). Here a maze piece lays its blocks one chunk at a time
 * ({@link #layMaze}): the other threads wait for it, about a millisecond per chunk, only while labyrinth chunks are
 * decorated. What a maze looks like is what Twilight Forest makes on one thread.</li>
 * <li>{@code TFStructureComponentOld.getStrongholdStones()} hands every lich tower, tower beard and knight stronghold
 * piece one static block picker, which keeps the block it chose between two calls; with two threads a wall could get
 * the other thread's choice (air in a wall, stone bricks in a room). Here each thread gets a picker of its own
 * ({@link #strongholdStones}).</li>
 * </ul>
 * C2ME's own fixes cover vanilla's structure pieces and Twilight Forest's cave carver ({@code MixinTFCavesCarver}),
 * not these. Applied only with Twilight Forest 4.3.2508 ({@code CamafyMixinPlugin}); {@code
 * -Dcamafy.twilightWorldgenThreads=false} leaves the mixins out. To remove it: this class, {@code
 * mixin.twilightforest} and the patch's line in {@code Patches}.
 */
public final class TwilightWorldgenThreads {
    public static final String PATCH = "twilight_worldgen_threads";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");

    private static final Object MAZE_LOCK = new Object();
    /** Set while this thread runs a maze piece's own postProcess inside {@link #layMaze}. */
    private static final ThreadLocal<Boolean> LAYING = new ThreadLocal<>();

    private static final AtomicLong MAZE_CHUNKS = new AtomicLong();
    private static final AtomicLong MAZE_WAITS = new AtomicLong();
    private static final AtomicLong MAZE_WAIT_NANOS = new AtomicLong();
    private static final boolean TRACE = Boolean.getBoolean("camafy.twilightWorldgenTrace");
    private static volatile boolean announced;

    private static final ThreadLocal<StructurePiece.BlockSelector> OWN_STONES = new ThreadLocal<>();
    private static volatile MethodHandle stonesConstructor;
    private static volatile Class<?> stonesClass;
    private static volatile boolean stonesFailed;

    private TwilightWorldgenThreads() {
    }

    private static final class On {
        static final boolean ON = Patches.isOn(PATCH) && !"false".equals(System.getProperty("camafy.twilightWorldgenThreads"));
    }

    public static boolean on() {
        return On.ON;
    }

    /** Whether this thread is inside a maze piece's own postProcess, run by {@link #layMaze}. */
    public static boolean laying() {
        return LAYING.get() == Boolean.TRUE;
    }

    /**
     * Runs {@code body}, a maze piece's own postProcess, while no other thread runs one. One lock for every labyrinth:
     * both levels of a freshly placed maze share one random, and labyrinths are few and far apart.
     */
    public static void layMaze(Runnable body) {
        long before = System.nanoTime();
        synchronized (MAZE_LOCK) {
            long waited = System.nanoTime() - before;
            long n = MAZE_CHUNKS.incrementAndGet();
            if (waited > 100_000L) {
                MAZE_WAITS.incrementAndGet();
                MAZE_WAIT_NANOS.addAndGet(waited);
            }
            if (!announced) {
                announced = true;
                LOGGER.info("[Camafy] Twilight Forest's labyrinth mazes are laid one chunk at a time (patch {}): C2ME decorates chunks on several threads", PATCH);
            }
            if (TRACE && n % 50 == 0) {
                LOGGER.info("[Camafy] Twilight Forest maze chunks laid: {} ({} waited, {} ms waiting in all)", n, MAZE_WAITS.get(),
                        MAZE_WAIT_NANOS.get() / 1_000_000L);
            }
            LAYING.set(Boolean.TRUE);
            try {
                body.run();
            } finally {
                LAYING.remove();
            }
        }
    }

    /** Maze chunks laid, of them how many waited for another thread, and the milliseconds waited in all (the tests). */
    public static long[] mazeCounts() {
        return new long[] {MAZE_CHUNKS.get(), MAZE_WAITS.get(), MAZE_WAIT_NANOS.get() / 1_000_000L};
    }

    /**
     * This thread's own copy of Twilight Forest's shared stronghold-stone picker, or {@code shared} itself when no copy
     * can be made (the class lost its no-argument constructor in a later build: one log line, then the shared one).
     */
    public static StructurePiece.BlockSelector strongholdStones(StructurePiece.BlockSelector shared) {
        if (shared == null || stonesFailed) return shared;
        StructurePiece.BlockSelector own = OWN_STONES.get();
        if (own != null && own.getClass() == shared.getClass()) return own;
        try {
            MethodHandle ctor = stonesConstructor;
            if (ctor == null || stonesClass != shared.getClass()) {
                ctor = MethodHandles.publicLookup().findConstructor(shared.getClass(), MethodType.methodType(void.class));
                stonesClass = shared.getClass();
                stonesConstructor = ctor;
            }
            own = (StructurePiece.BlockSelector) ctor.invoke();
            OWN_STONES.set(own);
            return own;
        } catch (Throwable t) {
            stonesFailed = true;
            LOGGER.warn("[Camafy] Twilight Forest's stronghold stone picker couldn't be copied per thread ({}); its towers share one again", t.toString());
            return shared;
        }
    }
}
