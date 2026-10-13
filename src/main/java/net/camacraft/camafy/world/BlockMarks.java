package net.camacraft.camafy.world;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.data.SavedDataUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Marks on block positions that mods leave for each other (0.1.40): a mod that puts a block somewhere for a reason
 * marks the position with an id of its own, and another mod asks later. Space Events marks the ore of a fallen
 * meteorite ({@code spaceevents:meteorite}); Quality Finds reads the mark when the ore drops and makes the find a
 * rich one. Saved with the dimension ({@code camafy_block_marks}); a few positions, never a chunk's worth.
 *
 * <p>A mark is removed by Camafy when the block is gone: a tick after a player breaks it or an explosion takes it
 * (the drop, where a reader wants the mark, happens in between) and at once when an entity places a block there.
 * A block moved by a piston or set by a command keeps a stale mark, which the next block there inherits; readers
 * that mind can {@link #clear} after reading.
 */
public final class BlockMarks {
    private static final String NAME = "camafy_block_marks";

    private BlockMarks() {}

    /** Marks the position with the id (no-op when it already is). */
    public static void mark(ServerLevel level, BlockPos pos, ResourceLocation mark) {
        data(level).add(mark, pos.asLong());
    }

    public static boolean has(ServerLevel level, BlockPos pos, ResourceLocation mark) {
        Data data = data(level);
        if (data.marks.isEmpty()) return false;
        LongOpenHashSet set = data.marks.get(mark);
        return set != null && set.contains(pos.asLong());
    }

    /** Every mark on the position, sorted; empty when none. */
    public static Set<ResourceLocation> at(ServerLevel level, BlockPos pos) {
        Data data = data(level);
        Set<ResourceLocation> out = new TreeSet<>();
        if (data.marks.isEmpty()) return out;
        long key = pos.asLong();
        for (Map.Entry<ResourceLocation, LongOpenHashSet> e : data.marks.entrySet()) if (e.getValue().contains(key)) out.add(e.getKey());
        return out;
    }

    /** Removes the mark from the position; true when it was there. */
    public static boolean clear(ServerLevel level, BlockPos pos, ResourceLocation mark) {
        return data(level).remove(mark, pos.asLong());
    }

    /** Removes every mark from the position. */
    public static void clearAll(ServerLevel level, BlockPos pos) {
        data(level).removeAll(pos.asLong());
    }

    /** How many positions carry the mark in the level (for tests and commands). */
    public static int count(ServerLevel level, ResourceLocation mark) {
        LongOpenHashSet set = data(level).marks.get(mark);
        return set == null ? 0 : set.size();
    }

    // ---- the marks go when their blocks do -------------------------------------------------------------------

    /** Registered by Camafy's constructor. */
    public static void register() {
        MinecraftForge.EVENT_BUS.register(BlockMarks.class);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        Data data = data(level);
        if (data.marks.isEmpty() || !data.any(event.getPos().asLong())) return;
        long key = event.getPos().asLong();
        // a tick later: the drop, where a reader wants the mark, is rolled right after this event
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> data.removeAll(key)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Data data = data(level);
        if (data.marks.isEmpty()) return;
        LongOpenHashSet gone = new LongOpenHashSet();
        for (BlockPos pos : event.getAffectedBlocks()) {
            long key = pos.asLong();
            if (data.any(key)) gone.add(key);
        }
        if (gone.isEmpty()) return;
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> gone.forEach(data::removeAll)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        Data data = data(level);
        if (!data.marks.isEmpty()) data.removeAll(event.getPos().asLong());
    }

    // ---- storage -----------------------------------------------------------------------------------------------

    private static Data data(ServerLevel level) {
        return SavedDataUtil.get(level, NAME, Data::load, Data::new);
    }

    static final class Data extends SavedData {
        final Map<ResourceLocation, LongOpenHashSet> marks = new LinkedHashMap<>();

        void add(ResourceLocation mark, long key) {
            if (marks.computeIfAbsent(mark, m -> new LongOpenHashSet()).add(key)) setDirty();
        }

        boolean remove(ResourceLocation mark, long key) {
            LongOpenHashSet set = marks.get(mark);
            if (set == null || !set.remove(key)) return false;
            if (set.isEmpty()) marks.remove(mark);
            setDirty();
            return true;
        }

        void removeAll(long key) {
            boolean changed = false;
            for (var it = marks.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (e.getValue().remove(key)) {
                    changed = true;
                    if (e.getValue().isEmpty()) it.remove();
                }
            }
            if (changed) setDirty();
        }

        boolean any(long key) {
            for (LongOpenHashSet set : marks.values()) if (set.contains(key)) return true;
            return false;
        }

        static Data load(CompoundTag tag) {
            Data data = new Data();
            ListTag list = tag.getList("marks", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                ResourceLocation id = ResourceLocation.tryParse(entry.getString("id"));
                if (id == null) continue;
                LongOpenHashSet set = new LongOpenHashSet(entry.getLongArray("positions"));
                if (!set.isEmpty()) data.marks.put(id, set);
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Map.Entry<ResourceLocation, LongOpenHashSet> e : marks.entrySet()) {
                CompoundTag entry = new CompoundTag();
                entry.putString("id", e.getKey().toString());
                entry.put("positions", new LongArrayTag(e.getValue().toLongArray()));
                list.add(entry);
            }
            tag.put("marks", list);
            return tag;
        }
    }

    /** For tests: the marks of a level as id -> count. */
    public static Map<ResourceLocation, Integer> summary(ServerLevel level) {
        Map<ResourceLocation, Integer> out = new HashMap<>();
        for (Map.Entry<ResourceLocation, LongOpenHashSet> e : data(level).marks.entrySet()) out.put(e.getKey(), e.getValue().size());
        return out;
    }
}
