package net.camacraft.camafy.compat.c2me;

import com.google.common.collect.MapMaker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * C2ME 0.2.0-alpha.13 saves an unloaded chunk on another thread and loses its changes in several ways (patch
 * {@code c2me_chunk_saves}).
 *
 * <p><b>A read before the save.</b> C2ME turns the chunk into data on its thread, and hands the data to its region store
 * only then. A chunk that is loaded again in that moment is read without a look at the save: it comes back as it was
 * saved the time before, or is generated anew when it had never been saved. It takes no more than a look at a block in
 * a chunk nobody watches: the chunk loads for a tick and unloads two ticks later, and who asks for it in that tick gets
 * the old one. A place built in new land right before players are sent there loses all its blocks that way. C2ME holds a
 * lock for the chunk's position until the data are handed over ({@code ChunkMap.chunkLock}, its own field), and a read
 * waits for that lock now ({@code ChunkMapReadAfterSaveMixin}). It gives up on a save that is stuck
 * ({@link #PATIENCE_SECONDS}), and much later on one whose turn hasn't come ({@link #LONGEST_SECONDS}). The store's thread
 * has the same fault on a smaller scale: it answers reads before writes that were handed to it earlier, when both arrive
 * while it is busy with other reads. It takes over the waiting writes before every read. It also handed out the very data
 * it was still writing, which the loaded chunk goes on to change: a read gets a copy ({@code C2meStorageThreadOrderMixin}).</p>
 *
 * <p><b>A chunk that is dropped first.</b> The world drops the chunk while its save waits for C2ME's thread, and its block
 * entities lose what they keep in capabilities. The game's own thread writes those down beforehand ({@link ChunkDraft}).</p>
 *
 * <p><b>A save that asks for blocks.</b> Some block entities look at the blocks round them while they are saved. From
 * C2ME's thread that question loads the chunk. The load reads the chunks beside it too, so it would wait for the very
 * save that asked, or for another one that is still to come: C2ME has a fixed number of threads, and once each of them
 * waits like that nothing is saved, loaded or generated any more, and the server stops at the next chunk it needs.
 * Nothing is loaded for a thread that writes a chunk: it is given the chunks that are being written, wait for it or are
 * in memory as they are ({@link #asWritten}), and the blocks of any other as they were saved last ({@link #asSaved}). C2ME's
 * autosave in spare time asks on the game's own thread, where the chunk is loaded as ever ({@link SpareTimeSaves}).</p>
 *
 * <p><b>A save that is started over.</b> C2ME begins a save again when the chunk was given something more to wait for in
 * the meantime, and a step of the world generation close by does that even to a chunk that is finished and dropped. The
 * chunk counts as saved by then, so the second start does nothing. Such a chunk is given nothing to wait for any more
 * ({@code ChunkHolderFinishedMixin}, {@link #isFinished}), and a second start saves what the first was to save
 * ({@link #asked}). A read waits for it, but not for long where the chunk is unfinished: the step it waits for may need
 * that very read ({@link #UNFINISHED_SECONDS}).</p>
 *
 * <p><b>A block entity that throws.</b> On C2ME's thread it takes the save of the whole chunk with it. It is saved empty
 * now, and the rest of the chunk as it is ({@link #save}), as Forge does in the game's own save.</p>
 */
public final class C2meChunkSaves {

    /** C2ME's {@code asyncSave} by what it takes and returns. */
    public static final String ASYNC_SAVE =
            "(Lnet/minecraft/server/level/ChunkMap;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/server/level/ChunkHolder;)Z";

    private static final Logger LOG = LoggerFactory.getLogger("Camafy");
    /** A save that has begun and takes longer than this is stuck. Players are dropped after 30 s without an answer. */
    private static final long PATIENCE_SECONDS = 20L;
    /**
     * How long a save may wait for its turn. Its chunk would lose its last changes if it was read before, but a server whose
     * thread waits for a minute is stopped by its watchdog.
     */
    private static final long LONGEST_SECONDS = 50L;
    /**
     * How long a read waits for an unfinished chunk's save that itself waits for the world generation beside it. That step may
     * need the chunk that is to be read, and then neither gets on. Given up, the chunk is generated on from its save before.
     */
    private static final long UNFINISHED_SECONDS = 3L;
    private static final AtomicLong WAITS = new AtomicLong();
    /** Set while the read after a wait is made: it goes ahead, whether that save has ended or not. */
    private static final ThreadLocal<Boolean> WAITED = new ThreadLocal<>();
    /** How many saves of C2ME's this thread is inside of. */
    private static final ThreadLocal<Integer> WRITING = new ThreadLocal<>();
    /** The chunks this thread has looked up in the store for the save it is inside of. */
    private static final ThreadLocal<Map<Place, LevelChunk>> LOOKED_UP = new ThreadLocal<>();
    /** Set while {@link #save} calls a block entity's own method. */
    private static final ThreadLocal<Boolean> GUARDED = new ThreadLocal<>();
    /** What the game's thread has written of the chunk this thread is writing. */
    private static final ThreadLocal<ChunkDraft> DRAFT = new ThreadLocal<>();
    /** When the saves that are being written began ({@link System#nanoTime}). */
    private static final Map<Place, Long> BEGUN = new ConcurrentHashMap<>();
    /** The saves that were put off, or whose turn has come, until they begin to write. One without C2ME's lock was broken off or put off: C2ME asks for it again. */
    private static final Map<Place, Owed> OWED = new ConcurrentHashMap<>();
    /** The saves C2ME is asked for, on the game's thread: one can come up in the middle of another. */
    private static final Deque<Asked> ASKED = new ArrayDeque<>();
    /** Whether {@link #asked} is called at all, and whether the log says that it isn't. The game's thread's. */
    private static boolean hooked, told;
    /** Set while the game's thread writes a {@link ChunkDraft}, and whether it asked for a chunk that isn't in memory. Its own. */
    private static boolean drafting, missed;
    /**
     * The finished chunks that were dropped, until C2ME has written them. Weak: a chunk without changes isn't saved, and a
     * save that is given up says nothing.
     */
    private static final Map<Place, LevelChunk> WRITTEN = new MapMaker().weakValues().makeMap();
    private static final AtomicLong ANSWERS = new AtomicLong(), LOOK_UPS = new AtomicLong(), DRAFTS = new AtomicLong(), RESTARTS = new AtomicLong();
    private static final AtomicLong LAST_WARNING = new AtomicLong(System.nanoTime() - TimeUnit.SECONDS.toNanos(PATIENCE_SECONDS));

    private C2meChunkSaves() {
    }

    /** (By the dimension's name: the world itself would be kept in memory by an entry nobody takes out.) */
    private record Place(ResourceKey<Level> dimension, long chunk) {
        static Place of(LevelChunk chunk) {
            return new Place(chunk.getLevel().dimension(), chunk.getPos().toLong());
        }

        static Place of(Save save) {
            return new Place(save.camafy$level().dimension(), save.camafy$chunk().getPos().toLong());
        }
    }

    /** One save of C2ME's ({@code AsyncSerializationManager$Scope}). */
    public interface Save {
        /** The chunk it writes. It may not be finished. */
        ChunkAccess camafy$chunk();

        ServerLevel camafy$level();

        @Nullable
        ChunkDraft camafy$draft();

        /** Where the chunk has block entities, and those. */
        Set<BlockPos> camafy$positions();

        Map<BlockPos, BlockEntity> camafy$blockEntities();

        /** The data of block entities that were never made. */
        Map<BlockPos, CompoundTag> camafy$unmade();

        Map<LightLayer, LayerLightEventListener> camafy$light();
    }

    /**
     * {@code save}: what was to be saved. {@code taken}: C2ME has started it again, and it has the lock or stands in line for
     * it. {@code restarted}: that has happened, or it never will.
     */
    private record Owed(ChunkAccess chunk, @Nullable Save save, boolean taken, CompletableFuture<Void> restarted) {
        Owed(ChunkAccess chunk, @Nullable Save save, boolean taken) {
            this(chunk, save, taken, new CompletableFuture<>());
        }

        /** Whether it waits for the world generation, which may wait for whoever wants to read the chunk. */
        boolean waitsForOthers() {
            return !taken && !(chunk instanceof LevelChunk);
        }
    }

    /** Light as it is at the second start of a save, and as it was at the first where the world has let go of it since. */
    private record Light(LayerLightEventListener now, LayerLightEventListener before) implements LayerLightEventListener {
        @Override
        @Nullable
        public DataLayer getDataLayerData(SectionPos section) {
            DataLayer light = now.getDataLayerData(section);
            return light != null && !light.isEmpty() ? light : before.getDataLayerData(section);
        }

        @Override
        public int getLightValue(BlockPos pos) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void checkBlock(BlockPos pos) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean hasLightWork() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int runLightUpdates() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateSectionStatus(SectionPos section, boolean empty) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setLightEnabled(ChunkPos chunk, boolean on) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void propagateLightSources(ChunkPos chunk) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class Asked {
        final ChunkAccess chunk;
        /** The save of the same chunk that was broken off or put off. */
        @Nullable
        final Owed before;
        boolean putOff;

        Asked(ChunkAccess chunk, @Nullable Owed before) {
            this.chunk = chunk;
            this.before = before;
        }
    }

    // ---- reads ----

    /**
     * What a read of the chunk at {@code pos} has to wait for: the save of it that is still under way. Null when there
     * is none, which is nearly always, and when C2ME's threaded chunk storage is switched off in its settings.
     */
    @Nullable
    public static CompletableFuture<Void> underWay(ChunkMap map, ChunkPos pos) {
        if (Locks.OF == null || WAITED.get() != null) return null;
        try {
            Object locks = Locks.OF.invokeExact(map);
            if (locks == null) return null; // the chunk map is still being made
            Place place = new Place(((Store) map).camafy$storedWorld().dimension(), pos.toLong());
            CompletableFuture<Void> saved = new CompletableFuture<>();
            if (!waitFor(locks, place, pos, saved)) return null;
            WAITS.incrementAndGet();
            lookAgain(saved, place, pos, System.nanoTime(), UNFINISHED_SECONDS);
            return saved;
        } catch (Throwable t) {
            throw new IllegalStateException("C2ME's lock for the chunk at " + pos, t);
        }
    }

    /** Completes {@code saved} once no save of the chunk is under way or was broken off and is still to be started again. False: there is none. */
    private static boolean waitFor(Object locks, Place place, ChunkPos pos, CompletableFuture<Void> saved) throws Throwable {
        Optional<?> free = (Optional<?>) Locks.TRY.invokeExact(locks, (Object) pos);
        if (free.isEmpty()) {
            CompletionStage<?> held = (CompletionStage<?>) Locks.ACQUIRE.invokeExact(locks, (Object) pos);
            held.whenComplete((token, thrown) -> {
                if (token != null) release(token);
                if (OWED.containsKey(place)) waitAgain(locks, place, pos, saved);
                else saved.complete(null);
            });
            return true;
        }
        Locks.RELEASE.invokeExact((Object) free.get());
        Owed owed = OWED.get(place);
        if (owed == null) return false;
        owed.restarted().whenComplete((done, thrown) -> waitAgain(locks, place, pos, saved));
        return true;
    }

    private static void waitAgain(Object locks, Place place, ChunkPos pos, CompletableFuture<Void> saved) {
        if (saved.isDone()) return;
        boolean waits = false;
        try {
            waits = waitFor(locks, place, pos, saved);
        } catch (Throwable t) {
            LOG.error("Camafy: C2ME's lock for the chunk at {}", pos, t);
        }
        if (!waits) saved.complete(null);
    }

    /** Ends the wait for a save that is stuck, or whose turn doesn't come. */
    private static void lookAgain(CompletableFuture<Void> saved, Place place, ChunkPos pos, long since, long inSeconds) {
        CompletableFuture.delayedExecutor(inSeconds, TimeUnit.SECONDS).execute(() -> {
            if (saved.isDone()) return;
            long now = System.nanoTime(), waited = TimeUnit.NANOSECONDS.toSeconds(now - since);
            Long begun = BEGUN.get(place);
            Owed owed = OWED.get(place);
            boolean unfinished = begun == null && owed != null && owed.waitsForOthers();
            long left = unfinished ? UNFINISHED_SECONDS - waited
                    : begun == null ? LONGEST_SECONDS - waited : PATIENCE_SECONDS - TimeUnit.NANOSECONDS.toSeconds(now - begun);
            if (left <= 0L) {
                if (unfinished) LOG.info("Camafy: the unfinished chunk {} waits for the land beside it; it is generated on from its save before", pos);
                else LOG.warn("Camafy: the save of chunk {} {} within {} s; it is read as it was saved before", pos,
                        begun == null ? "didn't get its turn" : "didn't finish", waited);
                giveUp(place, owed);
                saved.complete(null);
                return;
            }
            long last = LAST_WARNING.get();
            if (begun == null && waited >= PATIENCE_SECONDS && now - last > TimeUnit.SECONDS.toNanos(PATIENCE_SECONDS) && LAST_WARNING.compareAndSet(last, now)) {
                LOG.warn("Camafy: C2ME's threads are {} s behind with saving chunks; chunk {} and others wait for their save before they load", waited, pos);
            }
            lookAgain(saved, place, pos, since, Math.min(left, 5L));
        });
    }

    /** Nobody waits for this save any more. One that hasn't been started again isn't made: the chunk goes on from the save before. */
    private static void giveUp(Place place, @Nullable Owed owed) {
        if (owed == null || !OWED.remove(place, owed)) return;
        if (!owed.taken()) owed.chunk().setUnsaved(false);
        owed.restarted().complete(null);
    }

    /** A world is closed, or one of its name begins: no save in it is started again. */
    public static void closed(ServerLevel level) {
        OWED.forEach((place, owed) -> {
            if (place.dimension().equals(level.dimension())) giveUp(place, owed);
        });
    }

    /** Data of a chunk for a read while C2ME goes on to write them. As they are when they change in this moment: whoever reads mustn't stop C2ME's thread. */
    public static CompoundTag copyOf(CompoundTag data) {
        for (int tries = 0; tries < 3; tries++) {
            try {
                return data.copy();
            } catch (RuntimeException e) {
                // a mod changes them on another thread: once more
            }
        }
        return data;
    }

    /** Makes the read that has waited. It doesn't wait a second time, also when the save is stuck and still holds the lock. */
    public static <T> T afterTheWait(Supplier<T> read) {
        WAITED.set(true);
        try {
            return read.get();
        } finally {
            WAITED.remove();
        }
    }

    private static void release(Object token) {
        try {
            Locks.RELEASE.invokeExact(token);
        } catch (Throwable t) {
            throw new IllegalStateException("C2ME's lock", t);
        }
    }

    /** How many reads had to wait for a save (for tests). */
    public static long waits() {
        return WAITS.get();
    }

    // ---- saves ----

    /** The world has dropped a chunk, and its save is to come ({@code ChunkMap.scheduleUnload}, {@code AsyncSerializationManager$Scope}). */
    public static void planned(LevelChunk chunk) {
        WRITTEN.put(Place.of(chunk), chunk);
    }

    /**
     * C2ME is asked to save a chunk ({@code ChunkMap.asyncSave}, on the game's thread). When its save before was broken off
     * this is the second start, and the chunk still has to be saved.
     */
    public static void asked(ServerLevel level, ChunkAccess chunk) {
        hooked = true;
        Owed before = OWED.get(new Place(level.dimension(), chunk.getPos().toLong()));
        if (before != null && before.chunk() == chunk) {
            chunk.setUnsaved(true);
            RESTARTS.incrementAndGet();
        } else before = null;
        ASKED.push(new Asked(chunk, before));
    }

    /** The chunk is still being worked on. C2ME asks again after that, but has marked the chunk as saved by then. */
    public static void putOff(ChunkAccess chunk) {
        Asked asked = ASKED.peek();
        if (asked != null && asked.chunk == chunk) asked.putOff = true;
    }

    /** It has taken the save on, or not. */
    public static void answered(ServerLevel level, ChunkAccess chunk, boolean taken) {
        Asked asked;
        do {
            asked = ASKED.poll();
        } while (asked != null && asked.chunk != chunk); // one before it ended with an exception
        if (asked == null) return;
        Place place = new Place(level.dimension(), chunk.getPos().toLong());
        if (asked.putOff) { // what is to be saved is noted now: the world drops the chunk before C2ME comes back to it
            if (asked.before == null) OWED.put(place, new Owed(chunk, Scopes.note(chunk, level), false));
            return;
        }
        if (asked.before == null) return;
        // whoever wants to read the chunk waits for the lock from here on. A read may be before this save in the line for it: it finds this and looks again
        if (taken) OWED.replace(place, asked.before, new Owed(chunk, asked.before.save(), true));
        else OWED.remove(place, asked.before);
        asked.before.restarted().complete(null);
    }

    /**
     * C2ME has noted what it saves of a chunk ({@code AsyncSerializationManager$Scope}). The save that was broken off or put
     * off is given back where this is its second start: the world has let go of the chunk's light since, and of a finished
     * chunk's block entities.
     */
    @Nullable
    public static Save noted(Save save) {
        ChunkAccess chunk = save.camafy$chunk();
        if (chunk instanceof LevelChunk finished) planned(finished);
        Asked asked = ASKED.peek();
        if (!hooked && !told && save.camafy$level().getServer().isSameThread()) {
            told = true;
            LOG.warn("Camafy: C2ME starts its saves another way here; one that is broken off isn't made again");
        }
        if (asked == null || asked.chunk != chunk) return null;
        return asked.before == null ? null : asked.before.save();
    }

    /** The light for the second start of a save. */
    public static Map<LightLayer, LayerLightEventListener> light(Map<LightLayer, LayerLightEventListener> now, Map<LightLayer, LayerLightEventListener> before) {
        Map<LightLayer, LayerLightEventListener> light = new EnumMap<>(LightLayer.class);
        light.putAll(now);
        before.forEach((layer, of) -> light.merge(layer, of, Light::new));
        return light;
    }

    /** Null on any thread but the game's. */
    @Nullable
    public static ChunkDraft draft(Save save) {
        ServerLevel level = save.camafy$level();
        if (!level.getServer().isSameThread()) return null;
        DRAFTS.incrementAndGet();
        return ChunkDraft.of(level, save.camafy$chunk(), save.camafy$blockEntities().values());
    }

    /** What {@code save} gives on the game's thread, without a load: null when it asked for a chunk that isn't in memory, or threw. */
    @Nullable
    static CompoundTag withoutLoading(Supplier<CompoundTag> save) {
        boolean outer = drafting;
        drafting = true;
        missed = false;
        try {
            CompoundTag saved = save.get();
            return missed ? null : saved;
        } catch (Exception | LinkageError e) {
            return null; // C2ME's thread asks it again, and says so when it throws there as well
        } finally {
            drafting = outer;
        }
    }

    /** Only for the game's thread. */
    public static boolean isDrafting() {
        return drafting;
    }

    /** The chunk at a place for the game's thread while it writes a draft. */
    @Nullable
    public static ChunkAccess whileDrafting(ServerLevel level, int chunkX, int chunkZ, @Nullable ChunkHolder holder, boolean load) {
        ChunkAccess chunk = inMemory(level, chunkX, chunkZ, holder);
        if (chunk != null || !load) return chunk;
        missed = true;
        return SavedChunk.of(level, new ChunkPos(chunkX, chunkZ), null);
    }

    /** The turn of a save has come, on C2ME's thread ({@code Scope.open}). It may still be broken off. */
    public static void opened(Save save) {
        Owed before = OWED.put(Place.of(save), new Owed(save.camafy$chunk(), save, false));
        if (before != null) before.restarted().complete(null);
    }

    /** This thread begins to write a chunk ({@code AsyncSerializationManager.push}). */
    public static void begins(Object save) {
        Integer inside = WRITING.get();
        WRITING.set(inside == null ? 1 : inside + 1);
        if (!(save instanceof Save own)) return;
        Place place = Place.of(own);
        Owed owed = OWED.remove(place);
        if (owed != null) owed.restarted().complete(null);
        DRAFT.set(own.camafy$draft());
        BEGUN.put(place, System.nanoTime());
        if (own.camafy$chunk() instanceof LevelChunk finished) WRITTEN.put(place, finished);
    }

    /** It has written it, or failed to ({@code AsyncSerializationManager.pop}, which C2ME calls in either case). */
    public static void ends(Object save) {
        Integer inside = WRITING.get();
        if (inside == null || inside <= 1) {
            WRITING.remove();
            LOOKED_UP.remove();
        } else WRITING.set(inside - 1);
        DRAFT.remove();
        if (!(save instanceof Save own)) return;
        Place place = Place.of(own);
        BEGUN.remove(place);
        if (own.camafy$chunk() instanceof LevelChunk finished) WRITTEN.remove(place, finished);
    }

    /** This thread has written a chunk ({@code ChunkSerializer.write}): adds what the game's thread has written of it. */
    public static void complete(CompoundTag written) {
        ChunkDraft draft = DRAFT.get();
        if (draft != null) draft.addTo(written);
    }

    /** Whether a question this thread asks now is one of a thread that writes a chunk. */
    public static boolean isAsking() {
        return WRITING.get() != null;
    }

    /**
     * The chunk at a place for a thread that is writing one, when it is in memory: being written itself (this one, or
     * another next to it that asks back), waiting for that, or loaded ({@code holder}, the server's for the place). As it
     * is, without a load. Null for every other chunk.
     */
    @Nullable
    public static ChunkAccess asWritten(Level level, int chunkX, int chunkZ, @Nullable ChunkHolder holder) {
        ChunkAccess chunk = inMemory(level, chunkX, chunkZ, holder);
        if (chunk != null) ANSWERS.incrementAndGet();
        return chunk;
    }

    @Nullable
    private static ChunkAccess inMemory(Level level, int chunkX, int chunkZ, @Nullable ChunkHolder holder) {
        if (holder != null && holder.getLastAvailable() instanceof LevelChunk loaded) return loaded;
        LevelChunk own = WRITTEN.get(new Place(level.dimension(), ChunkPos.asLong(chunkX, chunkZ)));
        return own != null && own.getLevel() == level ? own : null;
    }

    /** A world's {@code ChunkMap}: what was saved last of a chunk, after a save of it that is still under way. */
    public interface Store {
        CompletableFuture<Optional<CompoundTag>> camafy$saved(ChunkPos pos);

        ServerLevel camafy$storedWorld();
    }

    /**
     * A chunk that isn't in memory, for a thread that is writing another one: its blocks as they were saved last, air when it
     * was never made. The same one for the whole save.
     */
    public static ChunkAccess asSaved(ServerLevel level, ChunkPos pos, Store store) {
        Map<Place, LevelChunk> known = LOOKED_UP.get();
        if (known == null) LOOKED_UP.set(known = new HashMap<>());
        Place place = new Place(level.dimension(), pos.toLong());
        LevelChunk chunk = known.get(place);
        if (chunk == null) {
            chunk = SavedChunk.of(level, pos, read(store, pos));
            known.put(place, chunk);
            LOOK_UPS.incrementAndGet();
        }
        return chunk;
    }

    /** The store unpacks its data on C2ME's threads, and this is one of them: another takes its place while it waits. */
    @Nullable
    private static CompoundTag read(Store store, ChunkPos pos) {
        boolean standIn = Pool.waiting(1);
        try {
            return store.camafy$saved(pos).orTimeout(LONGEST_SECONDS + PATIENCE_SECONDS, TimeUnit.SECONDS).join().orElse(null);
        } catch (RuntimeException e) {
            LOG.warn("Camafy: a block entity asked for a block in chunk {} while it was saved, and the chunk couldn't be read; it is told there is none", pos, e);
            return null;
        } finally {
            if (standIn) Pool.waiting(-1);
        }
    }

    /** How many questions of writing threads were answered from memory, and how many chunks were looked up in the store (for tests). */
    public static long[] questions() {
        return new long[]{ANSWERS.get(), LOOK_UPS.get()};
    }

    /** How many chunks the game's thread has written its part of, and how many saves were started a second time (for tests). */
    public static long[] drafts() {
        return new long[]{DRAFTS.get(), RESTARTS.get()};
    }

    /** C2ME's own threads, by name: nothing here needs C2ME to compile. */
    private static final class Pool {
        /** No more stand-ins than this at a time. */
        private static final int MOST = 64;
        @Nullable
        private static final ThreadPoolExecutor THREADS;
        private static final int SIZE;
        private static int waiting;

        static {
            ThreadPoolExecutor threads = null;
            try {
                Class<?> own = Class.forName("com.ishland.c2me.base.common.GlobalExecutors", true, ChunkMap.class.getClassLoader());
                if (own.getField("executor").get(null) instanceof ThreadPoolExecutor pool) threads = pool;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                LOG.warn("Camafy: C2ME's threads aren't where they were ({}); one that waits for a chunk has no stand-in", e.toString());
            }
            THREADS = threads;
            SIZE = threads == null ? 0 : threads.getCorePoolSize();
        }

        /** One more or one fewer of them waits. False when the pool can't grow. */
        static synchronized boolean waiting(int more) {
            if (THREADS == null) return false;
            waiting += more;
            int size = SIZE + Math.min(waiting, MOST);
            if (more > 0) {
                THREADS.setMaximumPoolSize(Math.max(size, THREADS.getCorePoolSize()));
                THREADS.setCorePoolSize(size);
            } else {
                THREADS.setCorePoolSize(size);
                THREADS.setMaximumPoolSize(size);
            }
            return true;
        }
    }

    /** Whether a chunk is finished and has been dropped: nothing changes in it any more, and its save needn't wait for anything. */
    public static boolean isFinished(int ticketLevel, CompletableFuture<ChunkAccess> toSave) {
        return !ChunkLevel.isLoaded(ticketLevel) && toSave.isDone() && !toSave.isCompletedExceptionally() && toSave.getNow(null) instanceof LevelChunk;
    }

    /**
     * What a block entity saves while C2ME's thread writes its chunk: what the game's thread has written of it. One that was
     * left out there and throws is asked again, since it may only have been changed at that moment, and is then saved with
     * nothing but its kind and its place. Null for a save on any other thread, and from inside this one: those go their own way.
     */
    @Nullable
    public static CompoundTag save(BlockEntity blockEntity) {
        if (WRITING.get() == null || GUARDED.get() != null) return null;
        ChunkDraft draft = DRAFT.get();
        CompoundTag drafted = draft == null ? null : draft.of(blockEntity);
        if (drafted != null) return drafted;
        Throwable why = null;
        GUARDED.set(true);
        try {
            for (int tries = 0; tries < 3; tries++) {
                try {
                    return blockEntity.saveWithFullMetadata();
                } catch (Exception | LinkageError e) {
                    why = e;
                }
            }
        } finally {
            GUARDED.remove();
        }
        BlockPos pos = blockEntity.getBlockPos();
        ResourceLocation kind = BlockEntityType.getKey(blockEntity.getType());
        LOG.error("Camafy: the block entity {} at {} threw while its chunk was saved. It is saved empty, the rest of the chunk as it is", kind, pos, why);
        CompoundTag empty = new CompoundTag();
        if (kind != null) empty.putString("id", kind.toString());
        empty.putInt("x", pos.getX());
        empty.putInt("y", pos.getY());
        empty.putInt("z", pos.getZ());
        return empty;
    }

    /** C2ME's note of what it saves of a chunk, made by name: nothing here needs C2ME to compile. */
    private static final class Scopes {
        @Nullable
        private static final MethodHandle NEW;

        static {
            MethodHandle made = null;
            try {
                Class<?> scope = Class.forName("com.ishland.c2me.threading.chunkio.common.AsyncSerializationManager$Scope", true, ChunkMap.class.getClassLoader());
                made = MethodHandles.lookup().findConstructor(scope, MethodType.methodType(void.class, ChunkAccess.class, ServerLevel.class))
                        .asType(MethodType.methodType(Object.class, ChunkAccess.class, ServerLevel.class));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                LOG.warn("Camafy: C2ME notes its chunks another way here ({})", e.toString());
            }
            NEW = made;
        }

        @Nullable
        static Save note(ChunkAccess chunk, ServerLevel level) {
            if (NEW == null) return null;
            try {
                return (Object) NEW.invokeExact(chunk, level) instanceof Save save ? save : null;
            } catch (Throwable t) {
                LOG.error("Camafy: chunk {} couldn't be noted for its save", chunk.getPos(), t);
                return null;
            }
        }
    }

    /** C2ME's {@code ChunkMap.chunkLock} and what can be done with it, by name: nothing here needs C2ME to compile. */
    private static final class Locks {
        @Nullable
        static final MethodHandle OF;
        static final MethodHandle TRY, ACQUIRE, RELEASE;

        static {
            MethodHandle of = null, tryLock = null, acquire = null, release = null;
            try {
                ClassLoader loader = ChunkMap.class.getClassLoader();
                Class<?> named = Class.forName("com.ibm.asyncutil.locks.AsyncNamedLock", false, loader);
                Class<?> token = Class.forName("com.ibm.asyncutil.locks.AsyncLock$LockToken", false, loader);
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                tryLock = lookup.findVirtual(named, "tryLock", MethodType.methodType(Optional.class, Object.class))
                        .asType(MethodType.methodType(Optional.class, Object.class, Object.class));
                acquire = lookup.findVirtual(named, "acquireLock", MethodType.methodType(CompletionStage.class, Object.class))
                        .asType(MethodType.methodType(CompletionStage.class, Object.class, Object.class));
                release = lookup.findVirtual(token, "releaseLock", MethodType.methodType(void.class))
                        .asType(MethodType.methodType(void.class, Object.class));
                of = MethodHandles.privateLookupIn(ChunkMap.class, lookup).findGetter(ChunkMap.class, "chunkLock", named)
                        .asType(MethodType.methodType(Object.class, ChunkMap.class));
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.info("Camafy: C2ME saves its chunks without threads here ({}); nothing to wait for", e.toString());
            }
            OF = of;
            TRY = tryLock;
            ACQUIRE = acquire;
            RELEASE = release;
        }
    }
}
