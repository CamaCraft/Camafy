package net.camacraft.camafy.liquid.logging;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fluid-logging: any loggable liquid ({@link #canLog}) can fill a waterloggable block (slabs, stairs,
 * fences, walls, panes, trapdoors, lanterns, chains, any block using vanilla's
 * {@link SimpleWaterloggedBlock}) the way water does, and a block that keeps a liquid at any level
 * itself ({@link FluidLogHost}: Gravity Unbound's plating) can hold one too.
 *
 * <p><b>How.</b> The block keeps vanilla's {@code waterlogged=true} (so every waterlogging rule, shape,
 * tick and update still applies, and no block gains new states), and its chunk records which liquid
 * it really holds ({@link FluidLogChunk}: a sparse map by position, saved with the chunk as the
 * capability {@code camafy:fluid_logs}, sent to clients when they start watching it and on every change). Every
 * fluid lookup by position then answers that liquid at the level the block holds ({@link #substitute}):
 * {@code LevelChunk.getFluidState}, so {@code Level.getFluidState} and everything built on it (entity
 * fluid physics, buckets, flow, reactions, Thirst drinking), the client's chunk meshing (vanilla's and
 * Embeddium's) and the fluid renderers. A lookup that goes through the block state alone
 * ({@code state.getFluidState()}) still sees water; Camafy redirects the ones that matter (meshing, flow,
 * scheduled ticks).
 *
 * <p><b>Placing and taking.</b> A bucket (vanilla's or a liquid mod's {@code BucketItem}), Forge's fluid
 * handlers (pipes and tanks that place into the world) and a liquid's own flow put a loggable liquid's
 * source into an empty waterloggable block, exactly where water would go: sources only, like vanilla
 * (flowing liquid never logs a block); an empty bucket takes it back out as that liquid's bucket.
 * A waterloggable block takes a loggable liquid wherever it would take water (asked with water, so its
 * own rules hold: a double slab takes neither); a block placed into a source of one holds it. Breaking
 * the block pours the liquid out (vanilla places what {@code getFluidState} answers). Blocks that keep
 * liquid their own way take part through {@link FluidLogHost}. The record is dropped whenever the block
 * stops holding water-type liquid (drained, broken, replaced).
 *
 * <p>{@link #holdsLiquid} lets liquid mods leave such blocks alone where a change would replace the block
 * ({@link #removeLiquid} and {@link #setLiquid} change the liquid in place).
 *
 * <p><b>With the mod Fluidlogged</b>, which does the same for more blocks at the same calls, all of this is left to it:
 * nothing is recorded, no liquid is loggable, and the questions and changes above reach the liquids it keeps.
 *
 * @since 0.1.22
 */
public final class FluidLogging {
    private FluidLogging() {}

    /** Whether chunks carry the record: not with Fluidlogged, whose presence keeps this package's mixins out (CamafyMixinPlugin). */
    private static final boolean RECORDS = FluidLogChunk.class.isAssignableFrom(LevelChunk.class);

    /** Chunk NBT key of the record. */
    static final String NBT_KEY = "camafy_fluid_logs";

    private static final Set<Fluid> EXCLUDED = ConcurrentHashMap.newKeySet();

    /** Called once from Camafy's mod constructor. */
    public static void init() {
        FluidLogNet.register();
        if (!RECORDS) return;
        // saved as a chunk capability: Forge writes those inside the chunk serializer itself, which C2ME's
        // asynchronous saving still runs (it skips ChunkMap.save and with it ChunkDataEvent.Save)
        MinecraftForge.EVENT_BUS.addGenericListener(LevelChunk.class, FluidLogging::onAttachChunk);
        MinecraftForge.EVENT_BUS.addListener(FluidLogging::onChunkWatch);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, FluidLogging::onBlockPlaced);
        FluidLogDispensers.init(); // a dispenser's empty bucket takes a logged liquid out as its own bucket
    }

    // ---- which liquids ----

    /** Keeps a liquid (still and flowing) out of blocks: gases, liquids whose behaviour lives in their own block. */
    public static void exclude(Fluid fluid) {
        if (fluid instanceof FlowingFluid flowing) {
            EXCLUDED.add(flowing.getSource());
            EXCLUDED.add(flowing.getFlowing());
        } else if (fluid != null) {
            EXCLUDED.add(fluid);
        }
    }

    /**
     * Whether a liquid can fill a waterloggable block: a flowing-fluid liquid registered with
     * {@link Liquids}, not water (vanilla's own) or lava (vanilla never lava-logs), not hot enough to
     * burn the block ({@link LiquidProperties#isHot()}: 600 K and up), not {@linkplain #exclude excluded},
     * and the {@code liquids.fluidLogging} setting on.
     */
    public static boolean canLog(@Nullable Fluid fluid) {
        if (!RECORDS || !(fluid instanceof FlowingFluid flowing)) return false;
        Fluid source = flowing.getSource();
        if (source.isSame(Fluids.WATER) || source.isSame(Fluids.LAVA) || EXCLUDED.contains(source)) return false;
        LiquidProperties p = Liquids.of(source).orElse(null);
        return p != null && !p.isHot() && CamafyConfig.fluidLogging();
    }

    // ---- reading ----

    /**
     * Whether any chunk, on either side, has held a record since the game started (never reset). Until one
     * has, every lookup below answers "not logged" without reading a chunk: liquid ticks and liquid meshing
     * ask once per neighbour, and a gravity field that woke a whole sea of water made those reads 2.3% of
     * the server thread (in a world with no fluid-logged block at all).
     */
    private static volatile boolean anyRecords;

    /** See {@link #anyRecords}; false only while no chunk has ever held a record. */
    public static boolean anyRecords() {
        return anyRecords;
    }

    /** Called by the chunk whenever it takes a non-empty record map. */
    public static void noteRecords() {
        anyRecords = true;
    }

    /**
     * The liquid (its still form) the block at {@code pos} holds in place of water, or null when it
     * holds water, nothing, or the chunk isn't loaded. Works on a level and on the client's chunk-render
     * views; on a server only from the server thread.
     */
    @Nullable
    public static Fluid loggedAt(BlockGetter getter, BlockPos pos) {
        if (!anyRecords) return null;
        LevelChunk chunk = chunkOf(getter, pos);
        if (chunk == null) return null;
        Long2ObjectMap<Fluid> logs = ((FluidLogChunk) chunk).camafy$fluidLogs();
        return logs == null ? null : logs.get(pos.asLong());
    }

    /** Whether the block at {@code pos} holds a liquid other than water (fluid-logged). */
    public static boolean isLogged(BlockGetter getter, BlockPos pos) {
        return loggedAt(getter, pos) != null;
    }

    /**
     * Whether a block other than a liquid block holds a liquid at {@code pos}: a waterlogged or
     * fluid-logged block, a plate holding a liquid. Changing the liquid there with {@code setBlock} would
     * replace the block; use {@link #removeLiquid} or {@link #setLiquid}.
     */
    public static boolean holdsLiquid(BlockGetter getter, BlockPos pos) {
        BlockState state = getter.getBlockState(pos);
        if (state.getBlock() instanceof LiquidBlock) return false;
        return !(RECORDS ? state.getFluidState() : getter.getFluidState(pos)).isEmpty();
    }

    /**
     * Water a block holds, turned into the logged liquid at the same level (a source stays a source, a
     * plate's flowing level and falling flag carry over). Anything else is returned as it is.
     */
    public static FluidState substitute(FluidState base, @Nullable Fluid logged) {
        if (logged == null || base.isEmpty() || !base.getType().isSame(Fluids.WATER) || !(logged instanceof FlowingFluid liquid)) {
            return base;
        }
        boolean falling = base.hasProperty(FlowingFluid.FALLING) && base.getValue(FlowingFluid.FALLING);
        if (base.isSource()) return liquid.getSource(falling);
        return liquid.getFlowing(Math.max(1, Math.min(8, base.getAmount())), falling);
    }

    /** What a lookup at {@code pos} answers, given what the block state alone says ({@code base}). */
    public static FluidState substituteAt(BlockGetter getter, BlockPos pos, FluidState base) {
        if (!anyRecords || base.isEmpty() || !base.getType().isSame(Fluids.WATER)) return base;
        Fluid logged = loggedAt(getter, pos);
        return logged == null ? base : substitute(base, logged);
    }

    /** The chunk lookup (LevelChunk.getFluidState): no allocation, one map read while the chunk has records. */
    public static FluidState inChunk(Long2ObjectMap<Fluid> logs, FluidState base, int x, int y, int z) {
        if (base.isEmpty() || !base.getType().isSame(Fluids.WATER)) return base;
        Fluid logged = logs.get(BlockPos.asLong(x, y, z));
        return logged == null ? base : substitute(base, logged);
    }

    /** Whether a block state can keep a record: it holds water-type liquid and isn't a liquid block. */
    public static boolean keepsLog(BlockState state) {
        return !(state.getBlock() instanceof LiquidBlock) && state.getFluidState().getType().isSame(Fluids.WATER);
    }

    // ---- writing ----

    /**
     * Records which liquid the block at {@code pos} holds (null forgets it) and tells the clients watching
     * the chunk. For {@link FluidLogHost} blocks, before they encode the liquid in their state. Server side;
     * nothing on a client.
     */
    public static void setHostedFluid(Level level, BlockPos pos, @Nullable Fluid fluid) {
        if (!RECORDS || level.isClientSide()) return;
        Fluid source = fluid instanceof FlowingFluid flowing ? flowing.getSource() : fluid;
        if (source != null && source.isSame(Fluids.WATER)) source = null;
        LevelChunk chunk = level.getChunkAt(pos);
        Long2ObjectMap<Fluid> logs = ((FluidLogChunk) chunk).camafy$fluidLogs();
        Fluid before = logs == null ? null : logs.get(pos.asLong());
        if (Objects.equals(before, source)) return;
        put(chunk, pos.asLong(), source);
        chunk.setUnsaved(true);
        FluidLogNet.sendChange(chunk, pos, source);
    }

    /**
     * Fills an empty waterloggable block with a loggable liquid's source (server; what a bucket does).
     * False when the block can't take it.
     */
    public static boolean log(Level level, BlockPos pos, FluidState source) {
        BlockState state = level.getBlockState(pos);
        if (!source.isSource() || !canLog(source.getType())) return false;
        Fluid still = ((FlowingFluid) source.getType()).getSource();
        if (state.getBlock() instanceof FluidLogHost host) {
            BlockState next = host.withLoggedFluid(state, source);
            if (next == null) return false;
            setHostedFluid(level, pos, still);
            if (!level.setBlock(pos, next, 3)) return false;
            level.scheduleTick(pos, still, still.getTickDelay(level));
            return true;
        }
        if (!(state.getBlock() instanceof SimpleWaterloggedBlock) || !state.hasProperty(BlockStateProperties.WATERLOGGED)
                || state.getValue(BlockStateProperties.WATERLOGGED)) {
            return false;
        }
        return logDefault(level, pos, state, still);
    }

    private static boolean logDefault(Level level, BlockPos pos, BlockState state, Fluid still) {
        // the record first: the block update below already reads the liquid
        setHostedFluid(level, pos, still);
        if (!level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, true), 3)) {
            setHostedFluid(level, pos, null);
            return false;
        }
        level.scheduleTick(pos, still, still.getTickDelay(level));
        return true;
    }

    /**
     * Takes the liquid out of a block that holds one, keeping the block (a waterlogged or fluid-logged
     * block dries, a plate empties). False when nothing at {@code pos} is such a block.
     */
    public static boolean removeLiquid(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof LiquidBlock) return false;
        if (state.getFluidState().isEmpty()) return !RECORDS && FluidloggedMod.change(level, pos, Fluids.EMPTY.defaultFluidState(), 3);
        if (state.getBlock() instanceof FluidLogHost host) {
            BlockState next = host.withLoggedFluid(state, Fluids.EMPTY.defaultFluidState());
            return next != null && level.setBlock(pos, next, 3);
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            return level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), 3);
        }
        return false;
    }

    /**
     * The liquid at {@code pos} is used up (by a reaction, an explosion of it): a block holding it keeps
     * the block and loses the liquid, a liquid block becomes air.
     */
    public static void clearLiquid(Level level, BlockPos pos) {
        if (!removeLiquid(level, pos)) level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
    }

    /**
     * Puts {@code fluid} at {@code pos} the way a liquid's own flow would, keeping a block that holds
     * liquid: a {@link FluidLogHost} takes any level of it, a waterlogged block keeps a source (and dries
     * when the liquid there would turn to a flowing level or vanish); anything else becomes the liquid's
     * own block.
     */
    public static boolean setLiquid(Level level, BlockPos pos, FluidState fluid, int flags) {
        BlockState state = level.getBlockState(pos);
        if (!RECORDS && !(state.getBlock() instanceof LiquidBlock) && state.getFluidState().isEmpty()
                && FluidloggedMod.change(level, pos, fluid, flags)) {
            return true;
        }
        if (state.getBlock() instanceof FluidLogHost host && !(state.getBlock() instanceof LiquidBlock)) {
            BlockState next = host.withLoggedFluid(state, fluid);
            if (next != null) {
                if (!fluid.isEmpty() && canLog(fluid.getType())) setHostedFluid(level, pos, fluid.getType());
                return next == state || level.setBlock(pos, next, flags);
            }
        } else if (!(state.getBlock() instanceof LiquidBlock) && state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED)) {
            if (fluid.isEmpty() || !fluid.isSource()) return removeLiquid(level, pos);
            if (fluid.getType().isSame(level.getFluidState(pos).getType())) return true;
            if (!canLog(fluid.getType()) && !fluid.getType().isSame(Fluids.WATER)) return false;
            setHostedFluid(level, pos, fluid.getType());
            return true;
        }
        return level.setBlock(pos, fluid.createLegacyBlock(), flags);
    }

    // ---- hooks: vanilla's waterlogging, extended (Camafy's mixins call these at each call site) ----

    /**
     * Whether a waterloggable block would take water here: then it takes a loggable liquid's source too.
     * Asking the block itself keeps its own rules (a double slab takes nothing).
     */
    private static boolean takesWater(SimpleWaterloggedBlock block, BlockGetter level, BlockPos pos, BlockState state) {
        return state.hasProperty(BlockStateProperties.WATERLOGGED) && !state.getValue(BlockStateProperties.WATERLOGGED)
                && block.canPlaceLiquid(level, pos, state, Fluids.WATER);
    }

    /**
     * {@code LiquidBlockContainer.canPlaceLiquid} for vanilla-style waterloggable blocks: a loggable
     * liquid's source goes wherever water would. Null: no opinion (water, other liquids, other blocks:
     * the block's own answer stands).
     */
    @Nullable
    public static Boolean canPlaceHook(Object container, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        if (!(container instanceof SimpleWaterloggedBlock block) || !(fluid instanceof FlowingFluid flowing) || !canLog(fluid)) return null;
        if (!state.hasProperty(BlockStateProperties.WATERLOGGED)) return null;
        return fluid == flowing.getSource() && takesWater(block, level, pos, state);
    }

    /** {@code LiquidBlockContainer.placeLiquid} for vanilla-style waterloggable blocks. Null: no opinion. */
    @Nullable
    public static Boolean placeHook(Object container, LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        if (!(container instanceof SimpleWaterloggedBlock block) || fluid.isEmpty() || !(fluid.getType() instanceof FlowingFluid flowing)) return null;
        if (!canLog(flowing) || !state.hasProperty(BlockStateProperties.WATERLOGGED)) return null;
        if (!fluid.isSource() || !takesWater(block, level, pos, state)) return false;
        if (level.isClientSide()) return true;
        if (!(level instanceof Level real)) return false; // a world-generation region: no record there yet
        return logDefault(real, pos, state, flowing.getSource());
    }

    /**
     * {@code BucketPickup.pickupBlock} for vanilla-style waterloggable blocks: a logged liquid comes out
     * as its own bucket (nothing, for a liquid without one). Null: no opinion (the block holds water).
     */
    @Nullable
    public static ItemStack pickupHook(Object pickup, LevelAccessor level, BlockPos pos, BlockState state) {
        if (!(pickup instanceof SimpleWaterloggedBlock) || !state.hasProperty(BlockStateProperties.WATERLOGGED)
                || !state.getValue(BlockStateProperties.WATERLOGGED)) {
            return null;
        }
        Fluid logged = loggedAt(level, pos);
        if (logged == null) return null;
        Item bucket = logged.getBucket();
        if (bucket == null || bucket == Items.AIR) return ItemStack.EMPTY;
        level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), 3);
        if (!state.canSurvive(level, pos)) level.destroyBlock(pos, true);
        return new ItemStack(bucket);
    }

    /**
     * Whether a fluid tick scheduled as water at {@code pos} belongs to the logged liquid there
     * (vanilla's blocks schedule water's tick for whatever they hold).
     */
    public static boolean ticksAsLogged(Level level, BlockPos pos, FluidState current, Fluid scheduled) {
        if (!scheduled.isSame(Fluids.WATER) || current.isEmpty() || current.getType().isSame(Fluids.WATER)) return false;
        Fluid logged = loggedAt(level, pos);
        return logged != null && current.getType().isSame(logged);
    }

    // ---- the record ----

    /** Copy-on-write change of one record (null removes it). */
    static void put(LevelChunk chunk, long key, @Nullable Fluid fluid) {
        FluidLogChunk holder = (FluidLogChunk) chunk;
        Long2ObjectMap<Fluid> before = holder.camafy$fluidLogs();
        if (fluid == null && (before == null || !before.containsKey(key))) return;
        Long2ObjectOpenHashMap<Fluid> next = before == null ? new Long2ObjectOpenHashMap<>() : new Long2ObjectOpenHashMap<>(before);
        if (fluid == null) next.remove(key);
        else next.put(key, fluid);
        holder.camafy$setFluidLogs(next.isEmpty() ? null : next);
    }

    /**
     * Sets one record as the server said (client side: Camafy's packet handler), or with
     * {@code replace} all of a chunk's records at once.
     */
    public static void putRecord(LevelChunk chunk, long key, @Nullable Fluid fluid) {
        if (RECORDS) put(chunk, key, fluid);
    }

    /** Replaces all of a chunk's records (client side: a chunk's records as the server sent them). */
    public static void putRecords(LevelChunk chunk, @Nullable Long2ObjectMap<Fluid> logs) {
        if (RECORDS) ((FluidLogChunk) chunk).camafy$setFluidLogs(logs == null || logs.isEmpty() ? null : logs);
    }

    /** The chunk's block at {@code pos} stopped holding water-type liquid: the record goes (both sides). */
    public static void forget(LevelChunk chunk, BlockPos pos) {
        put(chunk, pos.asLong(), null);
        if (!chunk.getLevel().isClientSide()) chunk.setUnsaved(true);
    }

    @Nullable
    static LevelChunk chunkOf(BlockGetter getter, BlockPos pos) {
        if (getter instanceof LevelChunk chunk) return chunk;
        Level level = getter instanceof Level l ? l : getter instanceof FluidLogView view ? view.camafy$level() : null;
        if (level != null) return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (getter instanceof LevelAccessor accessor) {
            ChunkAccess chunk = accessor.getChunk(pos.getX() >> 4, pos.getZ() >> 4, net.minecraft.world.level.chunk.ChunkStatus.FULL, false);
            return chunk instanceof LevelChunk levelChunk ? levelChunk : null;
        }
        return null;
    }

    /**
     * A waterloggable block placed into a loggable liquid's source holds it, as one placed into water
     * holds water (the block's own placement only looks for water): vanilla blocks are logged with it,
     * a {@link FluidLogHost} that encoded the liquid gets its record.
     */
    private static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof Level level) || level.isClientSide()) return;
        FluidState replaced = event.getBlockSnapshot().getReplacedBlock().getFluidState();
        if (replaced.isEmpty() || !canLog(replaced.getType())) return;
        BlockPos pos = event.getPos();
        BlockState placed = level.getBlockState(pos);
        if (placed.getBlock() instanceof FluidLogHost) {
            if (keepsLog(placed)) setHostedFluid(level, pos, replaced.getType());
        } else if (replaced.isSource() && placed.getBlock() instanceof SimpleWaterloggedBlock block
                && takesWater(block, level, pos, placed)) {
            logDefault(level, pos, placed, ((FlowingFluid) replaced.getType()).getSource());
        }
    }

    // ---- saving, loading, watching ----

    private static final ResourceLocation CAPABILITY_ID = Camafy.id("fluid_logs");

    private static void onAttachChunk(AttachCapabilitiesEvent<LevelChunk> event) {
        LevelChunk chunk = event.getObject();
        event.addCapability(CAPABILITY_ID, new ICapabilitySerializable<CompoundTag>() {
            @Override
            public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable net.minecraft.core.Direction side) {
                return LazyOptional.empty(); // nothing to look up: it only carries the records through saving
            }

            @Override
            public CompoundTag serializeNBT() {
                CompoundTag tag = new CompoundTag();
                save(chunk, tag);
                return tag;
            }

            @Override
            public void deserializeNBT(CompoundTag tag) {
                load(chunk, tag);
            }
        });
    }

    /** Writes a chunk's records into its save data (what a chunk save does). */
    public static void save(LevelChunk chunk, CompoundTag data) {
        Long2ObjectMap<Fluid> logs = ((FluidLogChunk) chunk).camafy$fluidLogs();
        if (logs == null || logs.isEmpty()) {
            data.remove(NBT_KEY);
            return;
        }
        ListTag list = new ListTag();
        for (Long2ObjectMap.Entry<Fluid> e : logs.long2ObjectEntrySet()) {
            ResourceLocation id = BuiltInRegistries.FLUID.getKey(e.getValue());
            CompoundTag entry = new CompoundTag();
            entry.putLong("p", e.getLongKey());
            entry.putString("f", id.toString());
            list.add(entry);
        }
        data.put(NBT_KEY, list);
    }

    /** Reads a chunk's records from its save data (what a chunk load does); none there clears them. */
    public static void load(LevelChunk chunk, CompoundTag data) {
        if (!data.contains(NBT_KEY, Tag.TAG_LIST)) {
            ((FluidLogChunk) chunk).camafy$setFluidLogs(null);
            return;
        }
        ListTag list = data.getList(NBT_KEY, Tag.TAG_COMPOUND);
        Long2ObjectOpenHashMap<Fluid> logs = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(entry.getString("f"));
            Fluid fluid = id == null ? null : BuiltInRegistries.FLUID.getOptional(id).orElse(null);
            // a liquid whose mod is gone: the block keeps plain water
            if (fluid != null && fluid != Fluids.EMPTY) logs.put(entry.getLong("p"), fluid);
        }
        ((FluidLogChunk) chunk).camafy$setFluidLogs(logs.isEmpty() ? null : logs);
    }

    private static void onChunkWatch(ChunkWatchEvent.Watch event) {
        Long2ObjectMap<Fluid> logs = ((FluidLogChunk) event.getChunk()).camafy$fluidLogs();
        if (logs != null && !logs.isEmpty()) FluidLogNet.sendChunk(event.getPlayer(), event.getChunk(), logs);
    }
}
