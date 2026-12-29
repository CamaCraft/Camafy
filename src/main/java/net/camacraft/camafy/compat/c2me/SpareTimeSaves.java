package net.camacraft.camafy.compat.c2me;

import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * C2ME 0.2.0-alpha.13 means to save changed chunks one by one in the server's spare time, 20 seconds after their last
 * change. It takes a chunk off its list and only then asks the entry which one it was. The list has cleared the entry by
 * then or put another chunk there, so most changes wait for the chunk to unload or for the big save every five minutes, and
 * a crash costs all of them. It also keeps the list locked while it saves: a block entity that asks for a block in an
 * unloaded chunk meanwhile waits for the load, the load waits for the list, since a loaded chunk counts as changed, and the
 * server stands still for good. {@code mixin.c2me.ChunkMapSpareTimeSaveMixin} makes the same round without either (patch
 * {@code c2me_spare_time_saves}). By name: nothing here needs C2ME to compile.
 */
public final class SpareTimeSaves {

    /** How many chunks a world saves this way in one tick. More than a server loads for its players, and no burst after a flight. */
    public static final int PER_TICK = 4;

    @Nullable
    private static final MethodHandle LIST, ADD;
    private static final long DELAY = delay();

    static {
        MethodHandle list = null, add = null;
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(ChunkMap.class, MethodHandles.lookup());
            list = lookup.findGetter(ChunkMap.class, "dirtyChunkPosForAutoSave", Object2LongLinkedOpenHashMap.class);
            add = lookup.findVirtual(ChunkMap.class, "enqueueDirtyChunkPosForAutoSave", MethodType.methodType(void.class, ChunkPos.class));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LoggerFactory.getLogger("Camafy").info("Camafy: C2ME doesn't save chunks in spare time here ({})", e.toString());
        }
        LIST = list;
        ADD = add;
    }

    private SpareTimeSaves() {
    }

    /** C2ME takes any number for its delay. With none, a chunk that has just been saved would come up again at once, and again. */
    private static long delay() {
        try {
            return Math.max(1000L, Class.forName("com.ishland.c2me.opts.scheduling.common.Config", true, ChunkMap.class.getClassLoader()).getField("autoSaveDelayMillis").getLong(null));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return 20000L;
        }
    }

    public static boolean works() {
        return LIST != null && ADD != null;
    }

    /** Takes the chunk off the list that has waited longest; null while that is less than C2ME's delay. */
    @Nullable
    @SuppressWarnings("unchecked")
    public static ChunkPos next(ChunkMap map) {
        try {
            Object2LongLinkedOpenHashMap<ChunkPos> list = (Object2LongLinkedOpenHashMap<ChunkPos>) LIST.invokeExact(map);
            synchronized (list) {
                if (list.isEmpty()) return null;
                ChunkPos first = list.firstKey();
                if (System.currentTimeMillis() - list.getLong(first) < DELAY) return null;
                list.removeFirstLong();
                return first;
            }
        } catch (Throwable t) {
            throw new IllegalStateException("C2ME's list of changed chunks", t);
        }
    }

    /**
     * Whether a chunk waits for its turn. It keeps its place then: C2ME starts the wait again with every change, and a chunk with
     * a farm or a hopper in it, where something changes all the time, was left to the big save.
     */
    @SuppressWarnings("unchecked")
    public static boolean waits(ChunkMap map, ChunkPos pos) {
        try {
            Object2LongLinkedOpenHashMap<ChunkPos> list = (Object2LongLinkedOpenHashMap<ChunkPos>) LIST.invokeExact(map);
            synchronized (list) {
                return list.containsKey(pos);
            }
        } catch (Throwable t) {
            throw new IllegalStateException("C2ME's list of changed chunks", t);
        }
    }

    /** A block changed in a chunk of the server. */
    public static void changed(ChunkMap map, LevelChunk chunk) {
        if (works()) add(map, chunk.getPos());
    }

    /** Puts a chunk at the end of the list, unless it is on it. On any thread. */
    public static void add(ChunkMap map, ChunkPos pos) {
        try {
            ADD.invokeExact(map, pos);
        } catch (Throwable t) {
            throw new IllegalStateException("C2ME's list of changed chunks", t);
        }
    }
}
