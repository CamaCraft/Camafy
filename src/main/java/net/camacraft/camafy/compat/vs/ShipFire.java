package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent.Unload;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Valkyrien Skies ships and fire.
 *
 * <p><b>Ships smother fire</b> ({@code valkyrienSkies.shipsSmotherFire}). A fire block (fire or soul fire, the
 * {@link BaseFireBlock}s; not campfires, which are solid blocks a ship rests on) goes out when a solid block of a
 * ship covers its cell: the block's centre is in that cell, or its lower half reaches into it (a hull resting on
 * burning ground), as placing a block there would put it out, with vanilla's extinguish sound. A hull hovering
 * a block or more over the fire leaves it burning. Ships smaller than three quarters of a block per block
 * (Genesis's 1/16 ships) don't cover a whole cell and smother nothing.
 *
 * <p><b>Ships catch fire</b> ({@code valkyrienSkies.shipsCatchFire}, experimental), like an entity: a ship
 * whose flammable blocks (vanilla's flammability: planks, logs, wool and the rest burn; stone, metal and obsidian
 * don't) touch a world fire block or lava catches fire, for 8 seconds after it last touched fire or 15 after
 * lava (an entity's), drawn with the entity flames over its burning part (Camafy's client half). While it burns,
 * every half second it tries to set its own flammable blocks on real fire (a fire block in an empty cell beside
 * one, more tries the bigger the burning part, each as likely as the block is flammable), and vanilla's fire
 * rules take it from there, as long as {@code doFireTick} is on. It goes out when its time runs out, when it is
 * mostly under water (half its solid blocks or more in water; the real fire blocks on it whose cell is under water
 * go out too), and in the rain (as a burning entity does). A minigame that protects a block keeps fire out of it
 * and in it ({@link MatchPolicies#mayAlter}).
 *
 * <p>Server side, each level's ships looked at every {@value #EVERY} ticks. A ship that isn't burning and has no
 * fire or lava in the world sections round its box (their palettes only) costs nothing more; otherwise its blocks
 * are listed once every {@value #HULL_TICKS} ticks (its solid blocks, and of those and of its flammable blocks the
 * ones on its surface, the only ones that can cover or touch anything; at most {@value #MAX_CELLS} of each, sampled
 * evenly beyond that). Burning ships are saved with the level and sent to the players in it on Camafy's
 * {@code camafy:shipfire} channel ({@link ShipFireNet}).
 *
 * @since 0.1.28
 */
public final class ShipFire {
    /** Ticks between two looks at a level's ships. */
    static final int EVERY = 5;
    /** Ticks a ship's block lists are kept before they are made again. */
    static final int HULL_TICKS = 100;
    /** Solid and flammable cells kept per ship at most (each). */
    static final int MAX_CELLS = 4096;
    /** Fire time after touching a fire block, and lava (ticks): an entity's 8 and 15 seconds. */
    static final int FIRE_TICKS = 160, LAVA_TICKS = 300;
    /** A ship's scale below which it covers too little of a cell to smother its fire. */
    static final double SMOTHER_MIN_SCALE = 0.75;

    private static final byte SOLID = 1, FLAMMABLE = 2;
    private static final Map<BlockState, Byte> FLAGS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Hull>> HULLS = new HashMap<>();
    private static final Map<ServerLevel, LongOpenHashSet> SENT = new HashMap<>();

    /** How many fire blocks ships smothered, and set on ships, this server run (for the harness and the log). */
    private static long smothered, spread;

    private ShipFire() {}

    // ---- API ----------------------------------------------------------------------------------

    /** Whether the ship is on fire (server: its fire ticks; see the client half for clients). */
    public static boolean burning(ServerLevel level, long shipId) {
        return data(level).ticks.get(shipId) > 0;
    }

    /** The ship's remaining fire ticks (0 when not burning). */
    public static int fireTicks(ServerLevel level, long shipId) {
        return Math.max(0, data(level).ticks.get(shipId));
    }

    /** Sets a ship on fire for at least {@code ticks} (as touching fire would), when catching fire is switched on. */
    public static void ignite(ServerLevel level, long shipId, int ticks) {
        if (!CamafyConfig.shipsCatchFire() || ticks <= 0) return;
        Data d = data(level);
        if (d.ticks.get(shipId) < ticks) {
            d.ticks.put(shipId, ticks);
            d.setDirty();
        }
    }

    /** Puts a burning ship out. */
    public static void extinguish(ServerLevel level, long shipId) {
        Data d = data(level);
        if (d.ticks.remove(shipId) > 0) d.setDirty();
    }

    /** Fire blocks smothered by ships this server run. */
    public static long smotheredCount() {
        return smothered;
    }

    /** Fire blocks burning ships set on themselves this server run. */
    public static long spreadCount() {
        return spread;
    }

    // ---- the tick -------------------------------------------------------------------------------

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        boolean smother = CamafyConfig.shipsSmotherFire(), fire = CamafyConfig.shipsCatchFire();
        long now = level.getGameTime();
        if (now % EVERY != 0) return;
        Data data = data(level);
        if (!fire && !data.ticks.isEmpty()) {
            data.ticks.clear();
            data.setDirty();
        }
        if (!smother && !fire) {
            sync(level, data, now);
            return;
        }
        Long2ObjectOpenHashMap<Hull> hulls = HULLS.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
        LongOpenHashSet seen = new LongOpenHashSet();
        Ships.forEachLoaded(level, ref -> {
            seen.add(ref.id());
            try {
                tickShip(level, ref, hulls, data, now, smother, fire);
            } catch (RuntimeException ignored) {
                // a ship half unloaded this tick: looked at again next time
            }
        });
        hulls.keySet().removeIf(id -> !seen.contains(id));
        // a burning ship that isn't loaded keeps its time (saved), as an entity in an unloaded chunk does
        sync(level, data, now);
    }

    private static void tickShip(ServerLevel level, ShipRef ref, Long2ObjectOpenHashMap<Hull> hulls, Data data,
                                 long now, boolean smother, boolean fire) {
        long id = ref.id();
        int ticks = data.ticks.get(id);
        // nothing to do for a ship that isn't burning and has no fire or lava anywhere near it (a palette check of the
        // world sections round its box): its blocks aren't even listed
        boolean near = fireOrLavaNear(level, ref);
        if (!near && ticks <= 0) {
            if (now % 20 == 0) douseOwnFire(level, ref);
            return;
        }
        Hull hull = hulls.get(id);
        if (hull == null || now - hull.builtAt >= HULL_TICKS) {
            hull = Hull.of(ref, now);
            hulls.put(ref.id(), hull);
        }
        if (hull.solid.isEmpty() && hull.flammable.isEmpty()) return;
        Matrix4d toWorld = ref.shipToWorld(ShipRef.Pose.TICK);
        if (toWorld == null) return;
        double scale = ref.scale();
        boolean changed = false;

        // catching: a flammable block's cube (its corners, a little in) in a fire block's cell or in lava
        if (fire && near && !hull.flammable.isEmpty()) {
            int touch = touching(level, hull, toWorld, scale);
            int want = touch == 2 ? LAVA_TICKS : touch == 1 ? FIRE_TICKS : 0;
            if (want > ticks) {
                ticks = want;
                changed = true;
            }
        }
        // smothering: fire in a cell a solid block covers
        if (smother && near && scale >= SMOTHER_MIN_SCALE && !hull.surface.isEmpty()) smother(level, hull, toWorld, scale);

        if (ticks > 0) {
            ticks -= EVERY;
            changed = true;
            if (ticks > 0 && (mostlyUnderWater(level, hull, toWorld) || inRain(level, ref))) {
                ticks = 0;
                level.levelEvent(null, LevelEvent.SOUND_EXTINGUISH_FIRE, BlockPos.containing(ref.position()), 0);
            }
            if (ticks > 0 && now % (2L * EVERY) == 0 && level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)) {
                spread(level, hull, level.getRandom());
            }
        }
        // the ship's own fire blocks under water go out (burning or not: a ship sunk with fire on its deck)
        if (now % 20 == 0) douseOwnFire(level, ref);
        if (changed) {
            if (ticks > 0) data.ticks.put(id, ticks);
            else data.ticks.remove(id);
            data.setDirty();
        }
    }

    /** 0: touches nothing; 1: a fire block; 2: lava. */
    private static int touching(ServerLevel level, Hull hull, Matrix4d toWorld, double scale) {
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        double in = 0.45; // the cube's corners, a little in from its faces
        int found = 0;
        for (int i = 0; i < hull.flammable.size(); i++) {
            long packed = hull.flammable.getLong(i);
            int x = BlockPos.getX(packed), y = BlockPos.getY(packed), z = BlockPos.getZ(packed);
            for (int corner = 0; corner < 8; corner++) {
                p.set(x + 0.5 + ((corner & 1) == 0 ? -in : in), y + 0.5 + ((corner & 2) == 0 ? -in : in),
                        z + 0.5 + ((corner & 4) == 0 ? -in : in));
                toWorld.transformPosition(p);
                cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
                BlockState state = loaded(level, cell);
                if (state == null) continue;
                if (state.getFluidState().is(FluidTags.LAVA)) return 2;
                if (state.getBlock() instanceof BaseFireBlock) found = 1;
            }
        }
        return found;
    }

    private static void smother(ServerLevel level, Hull hull, Matrix4d toWorld, double scale) {
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int i = 0; i < hull.surface.size(); i++) {
            long packed = hull.surface.getLong(i);
            for (int k = 0; k < 2; k++) {
                // the block's centre, and a point just above its lower face (world down): a hull resting on the ground
                p.set(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
                toWorld.transformPosition(p);
                if (k == 1) p.y -= 0.45 * scale;
                cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
                BlockState state = loaded(level, cell);
                if (state == null || !(state.getBlock() instanceof BaseFireBlock)) continue;
                if (!MatchPolicies.mayAlter(level, cell, null)) continue;
                level.removeBlock(cell, false);
                level.levelEvent(null, LevelEvent.SOUND_EXTINGUISH_FIRE, cell, 0);
                smothered++;
            }
        }
    }

    /** Half the ship's solid blocks (or more) with their centres in water. */
    private static boolean mostlyUnderWater(ServerLevel level, Hull hull, Matrix4d toWorld) {
        LongArrayList cells = hull.solid.isEmpty() ? hull.flammable : hull.solid;
        if (cells.isEmpty()) return false;
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int wet = 0;
        int step = Math.max(1, cells.size() / 512);
        int counted = 0;
        for (int i = 0; i < cells.size(); i += step) {
            long packed = cells.getLong(i);
            p.set(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
            toWorld.transformPosition(p);
            cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            BlockState state = loaded(level, cell);
            counted++;
            if (state != null && state.getFluidState().is(FluidTags.WATER)) wet++;
        }
        return counted > 0 && wet * 2 >= counted;
    }

    /** Rain falls on the ship's top (as it puts out a burning entity). */
    private static boolean inRain(ServerLevel level, ShipRef ref) {
        AABB box = ref.worldAabb();
        if (box == null || !level.isRaining()) return false;
        return level.isRainingAt(BlockPos.containing(box.getCenter().x, box.maxY + 0.5, box.getCenter().z));
    }

    /** Sets fire in an empty cell beside some of the ship's flammable blocks. */
    private static void spread(ServerLevel level, Hull hull, RandomSource random) {
        if (hull.flammable.isEmpty()) return;
        int attempts = 1 + Math.min(7, hull.flammableTotal / 100);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int a = 0; a < attempts; a++) {
            long packed = hull.flammable.getLong(random.nextInt(hull.flammable.size()));
            BlockPos block = BlockPos.of(packed);
            BlockState state = level.getBlockState(block);
            int odds = flammability(state);
            if (odds <= 0 || random.nextInt(100) >= odds) continue;
            // up first (fire climbs), then a random side
            Direction dir = random.nextInt(3) == 0 ? Direction.UP : Direction.getRandom(random);
            at.setWithOffset(block, dir);
            if (!level.getBlockState(at).isAir()) continue;
            BlockState fire = BaseFireBlock.getState(level, at);
            if (!fire.canSurvive(level, at) || !MatchPolicies.mayAlter(level, at, null)) continue;
            level.setBlock(at, fire, 11);
            spread++;
        }
    }

    /** The ship's own fire blocks whose cells are under water now go out. */
    private static void douseOwnFire(ServerLevel level, ShipRef ref) {
        Matrix4d toWorld = ref.shipToWorld(ShipRef.Pose.TICK);
        if (toWorld == null) return;
        LongArrayList out = new LongArrayList();
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        ref.forEachBlock(s -> s.getBlock() instanceof BaseFireBlock, (pos, state) -> {
            p.set(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            toWorld.transformPosition(p);
            cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            BlockState world = loaded(level, cell);
            if (world != null && world.getFluidState().is(FluidTags.WATER)) out.add(pos.asLong());
        });
        for (int i = 0; i < out.size(); i++) {
            BlockPos pos = BlockPos.of(out.getLong(i));
            level.removeBlock(pos, false);
            level.levelEvent(null, LevelEvent.SOUND_EXTINGUISH_FIRE, pos, 0);
        }
    }

    // ---- blocks ---------------------------------------------------------------------------------

    /**
     * Whether any world section round the ship's box (a block out) may hold a fire block or lava: their palettes only,
     * so a ship far from fire costs a few lookups.
     */
    private static boolean fireOrLavaNear(ServerLevel level, ShipRef ref) {
        AABB box = ref.worldAabb();
        if (box == null) return false;
        box = box.inflate(1.0);
        int minY = Math.max(level.getMinBuildHeight(), (int) Math.floor(box.minY));
        int maxY = Math.min(level.getMaxBuildHeight() - 1, (int) Math.floor(box.maxY));
        if (minY > maxY) return false;
        for (int cx = (int) Math.floor(box.minX) >> 4; cx <= (int) Math.floor(box.maxX) >> 4; cx++) {
            for (int cz = (int) Math.floor(box.minZ) >> 4; cz <= (int) Math.floor(box.maxZ) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
                    var section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
                    if (section.hasOnlyAir()) continue;
                    if (section.maybeHas(ShipFire::isFireOrLava)) return true;
                }
            }
        }
        return false;
    }

    private static boolean isFireOrLava(BlockState state) {
        return state.getBlock() instanceof BaseFireBlock || state.getFluidState().is(FluidTags.LAVA);
    }

    /** The block at {@code pos} if its chunk is loaded now (never loads one). */
    @Nullable
    private static BlockState loaded(Level level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return null;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static byte flags(BlockState state) {
        Byte cached = FLAGS.get(state);
        if (cached != null) return cached;
        byte f = 0;
        if (!state.isAir() && !(state.getBlock() instanceof BaseFireBlock)) {
            try {
                if (!state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) f |= SOLID;
            } catch (RuntimeException e) {
                f |= SOLID;
            }
            if (flammability(state) > 0) f |= FLAMMABLE;
        }
        FLAGS.put(state, f);
        return f;
    }

    /** Vanilla's chance a block catches (its "burn odds", 0 for blocks that don't burn). */
    public static int flammability(BlockState state) {
        try {
            return state.getFlammability(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
        } catch (RuntimeException e) {
            return 0; // a modded block that needs a real world to say: taken for one that doesn't burn
        }
    }

    /**
     * A ship's blocks (shipyard positions): its solid blocks, those of them on its surface (a side open to the outside:
     * only those can cover a world cell's fire), and its flammable blocks on its surface (only those can touch fire or
     * lava, and only beside those can fire be set), each sampled evenly to at most {@link #MAX_CELLS}.
     */
    private record Hull(LongArrayList solid, LongArrayList surface, LongArrayList flammable, int flammableTotal, long builtAt) {
        static Hull of(ShipRef ref, long now) {
            LongOpenHashSet solids = new LongOpenHashSet();
            LongArrayList flammables = new LongArrayList();
            ref.forEachBlock(s -> flags(s) != 0, (pos, state) -> {
                byte f = flags(state);
                if ((f & SOLID) != 0) solids.add(pos.asLong());
                if ((f & FLAMMABLE) != 0) flammables.add(pos.asLong());
            });
            RandomSource random = RandomSource.create(ref.id() ^ now);
            LongArrayList solid = new LongArrayList(), surface = new LongArrayList(), flammable = new LongArrayList();
            int[] counts = new int[3];
            var it = solids.iterator();
            while (it.hasNext()) {
                long packed = it.nextLong();
                keep(solid, packed, ++counts[0], random);
                if (open(solids, packed)) keep(surface, packed, ++counts[1], random);
            }
            for (int i = 0; i < flammables.size(); i++) {
                long packed = flammables.getLong(i);
                if (open(solids, packed)) keep(flammable, packed, ++counts[2], random);
            }
            return new Hull(solid, surface, flammable, flammables.size(), now);
        }

        /** Whether a side of the block at {@code packed} isn't covered by another solid block of the ship. */
        private static boolean open(LongOpenHashSet solids, long packed) {
            for (Direction d : Direction.values()) {
                if (!solids.contains(BlockPos.offset(packed, d))) return true;
            }
            return false;
        }

        /** Reservoir sampling: every block seen so far equally likely to be kept. */
        private static void keep(LongArrayList list, long packed, int seen, RandomSource random) {
            if (list.size() < MAX_CELLS) {
                list.add(packed);
            } else {
                int slot = random.nextInt(seen);
                if (slot < MAX_CELLS) list.set(slot, packed);
            }
        }
    }

    // ---- clients ----------------------------------------------------------------------------------

    /** Sends the level's burning ships to its players when they change, and every two seconds anyway. */
    private static void sync(ServerLevel level, Data data, long now) {
        LongOpenHashSet burning = new LongOpenHashSet();
        for (Long2IntMap.Entry e : data.ticks.long2IntEntrySet()) {
            if (e.getIntValue() > 0) burning.add(e.getLongKey());
        }
        LongOpenHashSet last = SENT.get(level);
        boolean changed = last == null ? !burning.isEmpty() : !last.equals(burning);
        if (!changed && (burning.isEmpty() || now % 40 != 0)) return;
        SENT.put(level, burning);
        long[] ids = burning.toLongArray();
        for (ServerPlayer player : level.players()) ShipFireNet.sendBurning(player, ids);
    }

    static void onPlayerChangedLevel(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        LongOpenHashSet ids = SENT.get(level);
        ShipFireNet.sendBurning(player, ids == null ? new long[0] : ids.toLongArray());
    }

    static void onLevelUnload(Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            HULLS.remove(level);
            SENT.remove(level);
        }
    }

    static void onServerStopped(ServerStoppedEvent event) {
        HULLS.clear();
        SENT.clear();
        FLAGS.clear();
        smothered = 0;
        spread = 0;
    }

    // ---- saved ----------------------------------------------------------------------------------

    private static Data data(ServerLevel level) {
        return SavedDataUtil.get(level, "camafy_ship_fire", Data::load, Data::new);
    }

    /** Each burning ship's remaining fire ticks, saved with the level. */
    static final class Data extends SavedData {
        final Long2IntOpenHashMap ticks = new Long2IntOpenHashMap();

        static Data load(CompoundTag tag) {
            Data d = new Data();
            ListTag list = tag.getList("ships", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                int t = e.getInt("ticks");
                if (t > 0) d.ticks.put(e.getLong("id"), t);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Long2IntMap.Entry e : ticks.long2IntEntrySet()) {
                if (e.getIntValue() <= 0) continue;
                CompoundTag t = new CompoundTag();
                t.putLong("id", e.getLongKey());
                t.putInt("ticks", e.getIntValue());
                list.add(t);
            }
            tag.put("ships", list);
            return tag;
        }
    }
}
