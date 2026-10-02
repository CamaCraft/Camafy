package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Redstone between Valkyrien Skies ships and the world, and between ships: a ship carrying a redstone
 * block lights the world's lamps as it passes, a lamp or a piston on a ship turns on next to a world
 * redstone block or lever, and two ships power each other the same way. Each turns off again when the
 * ship moves on. (A fan mod lets a sulfur cube carry a redstone block about the same way.)
 *
 * <p><b>The model.</b> For redstone, a ship block counts as if it stood in the world cell that holds its
 * centre at the ship's current pose, and a world block appears in the ship cell that holds the world
 * block's centre in the ship's frame. So a world lamp beside the cell a ship's redstone block is in sees
 * that redstone block exactly as if it had been placed there, and a lamp on a ship sees a world redstone
 * block in the cell beside it. Directions come from the cell offsets (the lamp's cell to the redstone
 * block's cell), so a turned or tilted ship works too: each of its blocks counts in whichever cell its
 * centre is in now. A centre must go {@link CamafyConfig#redstoneBridgeHysteresis() a little way} past
 * a cell's face before it counts in the next cell, so a ship resting on a boundary doesn't flicker.
 *
 * <p><b>What is bridged.</b> Only open cells pass a signal: a ship cell that holds air shows the world
 * (or another ship) behind it, and a world cell that holds air, or something a block placed there would
 * replace (water, grass, snow, fire), shows the ship block in it. Any other world block in a cell wins
 * over a ship block whose centre is in the same cell for its neighbours, but if it isn't a full solid block
 * (redstone dust, rails, a liquid that carries power) the two {@linkplain #sameCellSignal share the cell}: a
 * ship's redstone block resting on world dust lights that dust to 15 as if it stood right beside it, and
 * the dust carries the line on (since 0.1.22). The bridge answers vanilla's
 * signal questions ({@code getSignal}, {@code getDirectSignal}, {@code getControlInputSignal}, and so
 * {@code hasNeighborSignal} and the rest), so pistons, lamps, doors, trapdoors, rails, note blocks, TNT,
 * dispensers, repeaters, comparators, torches and modded components that ask the level for their
 * neighbours' signals all see across. And it carries the updates: a world block changing beside a ship's
 * component wakes that component, a ship's emitter changing wakes the world blocks beside its cell, and a
 * ship moving (each server tick, only its redstone blocks and the empty cells around them are followed)
 * wakes both sides when what touches what changes.
 *
 * <p><b>Limits.</b> One hop: a ship block only passes power on to the world if it is a power source itself
 * or a solid block touching a power source or a component on its own ship (a plank under a ship's lever);
 * redstone dust doesn't connect its line to dust across the boundary (it reads the block states of its
 * neighbours, which aren't bridged), though a dust dot powers and is powered across it; scaled ships
 * bridge by cell centres too, so a 1/16 ship's blocks crowd into one world cell. Server side only (the
 * client draws what the server's block states say). At most {@value #MAX_RECS_PER_SHIP} redstone blocks
 * per ship are followed, and a moving ship sends at most {@value #MAX_WAKES_PER_SHIP} updates each way per
 * tick (the rest follow on the next ticks). Off with {@code valkyrienSkies.redstoneBridge}.
 *
 * <p>Uses only Camafy's own ship facade, so it works (as nothing at all) without Valkyrien Skies.
 *
 * @since 0.1.20
 */
public final class ShipRedstone {
    private static final Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** What a hook asks (the vanilla method it stands in for). */
    @ApiStatus.Internal
    public static final int SIGNAL = 0, DIRECT = 1, CONTROL = 2, CONTROL_DIODES = 3;

    private static final long NONE = Long.MIN_VALUE;
    /** Redstone blocks followed per ship at most. */
    static final int MAX_RECS_PER_SHIP = 2048;
    /** A ship's redstone blocks are listed again at least this often (ticks), changes or not. */
    private static final int REBUILD_EVERY = 100;
    /**
     * Updates a moving ship sends per tick at most, each way: world cells woken by its emitters changing cell,
     * and its own components woken by the cells beside them changing. The rest wait for the next tick
     * (round-robin, so a big redstone ship flying fast spreads its updates instead of stalling a tick).
     */
    static final int MAX_WAKES_PER_SHIP = 256;
    /** Bridged questions inside bridged questions (a world block's weak power read from a ship's torch). */
    private static final int MAX_DEPTH = 2;
    /** Bridged updates inside bridged updates. */
    private static final int MAX_EVENT_DEPTH = 8;

    /** Any level has a ship with redstone: the hooks' first, and usually only, test. */
    private static volatile boolean active;
    /** A bug here switched the bridge off (logged once) rather than breaking redstone everywhere. */
    private static volatile boolean broken;
    /** Server thread only. */
    private static int depth;
    private static int eventDepth;

    private static final Map<Level, LevelState> LEVELS = new WeakHashMap<>();
    @Nullable
    private static Level lastLevel;
    @Nullable
    private static LevelState lastState;

    private static final Map<Class<?>, Boolean> REACTS = new ConcurrentHashMap<>();
    private static final String NEIGHBOR_CHANGED_SRG = "m_6861_";
    private static final String NEIGHBOR_CHANGED = remap(NEIGHBOR_CHANGED_SRG);

    private ShipRedstone() {}

    // ---- public ----------------------------------------------------------------------------------

    /** Whether the bridge is on and something on a loaded ship is being followed. */
    public static boolean isActive() {
        return active && !broken;
    }

    /**
     * The ship block a world cell shows for redstone (a block of a loaded ship whose centre is in that
     * cell and that passes power), or null. Server side. For mods that want to know what a redstone
     * question about {@code worldPos} will see.
     */
    @Nullable
    public static BlockPos shipBlockIn(Level level, BlockPos worldPos) {
        LevelState st = stateIfAny(level);
        if (st == null) return null;
        Rec rec = st.occupancy.get(worldPos.asLong());
        return rec == null ? null : BlockPos.of(rec.cell);
    }

    /**
     * The strongest signal (0..15) that ship blocks whose centres are in world cell {@code pos} give into the
     * world block in that same cell: a ship's redstone block resting on world redstone dust, or floating in a
     * liquid that carries power, powers that dust or liquid as if a power source stood right next to it. Only
     * for a world block that {@linkplain #sharesCell shares its cell} (not air or a replaceable block, where the
     * ship block simply counts as standing in the cell, and not a full solid block, which keeps it out). Vanilla's
     * {@code hasNeighborSignal} and {@code getBestNeighborSignal} already include it (dust, rails and the like
     * read it with no help); a mod whose block reads its own inputs some other way (Flow Fun!'s liquid redstone)
     * adds this as one more input. 0 when the bridge is off, Valkyrien Skies isn't installed, no loaded ship
     * carries redstone, or off the server thread; one volatile read in that case, one hash lookup otherwise.
     *
     * @since 0.1.22
     */
    public static int sameCellSignal(Level level, BlockPos pos) {
        if (!active || broken) return 0;
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return 0;
        LevelState st = stateIfAny(server);
        if (st == null || st.empty) return 0;
        Rec first = st.occupancy.get(pos.asLong());
        if (first == null || depth >= MAX_DEPTH) return 0;
        try {
            if (!sharesCell(server, pos, server.getBlockState(pos))) return 0;
            int best = 0;
            depth++;
            try {
                for (Rec rec = first; rec != null && best < 15; rec = rec.nextSameImage) {
                    BlockPos shipPos = BlockPos.of(rec.cell);
                    if (!server.isLoaded(shipPos)) continue;
                    // whichever face of it the world block is taken to touch: the ship block's best weak signal
                    for (Direction d : Direction.values()) {
                        int signal = server.getSignal(shipPos, d);
                        if (signal > best) best = signal;
                        if (best >= 15) break;
                    }
                }
            } finally {
                depth--;
            }
            return best;
        } catch (Throwable t) {
            fail(t);
            return 0;
        }
    }

    // ---- the hooks (LevelShipRedstoneMixin) -------------------------------------------------

    /**
     * The signal a vanilla signal question about {@code pos} should get across a ship's boundary, or -1
     * to let vanilla answer. {@code dir} is vanilla's: from the block asking toward {@code pos}.
     */
    @ApiStatus.Internal
    public static int bridged(Object getter, BlockPos pos, Direction dir, int kind) {
        if (!active || broken) return -1;
        if (!(getter instanceof ServerLevel level) || !level.getServer().isSameThread()) return -1;
        LevelState st = stateIfAny(level);
        if (st == null || st.empty) return -1;
        long key = pos.asLong();
        Port port = st.portsByCell.get(key);
        Rec occupant = port == null ? st.occupancy.get(key) : null;
        if (port == null && occupant == null) return -1;
        if (depth >= MAX_DEPTH) return -1;
        try {
            return port != null ? forward(level, st, port, pos, dir, kind) : reverse(level, occupant, pos, dir, kind);
        } catch (Throwable t) {
            fail(t);
            return -1;
        }
    }

    /** A ship's component asks about an empty cell next to it: the world (or another ship) in that cell answers. */
    private static int forward(ServerLevel level, LevelState st, Port port, BlockPos pos, Direction dir, int kind) {
        if (port.image == NONE) return -1;
        if (!level.getBlockState(pos).isAir()) return -1; // something was put there since the last tick
        ShipState ship = port.ship;
        Rec asker = ship.recByCell.get(BlockPos.offset(pos.asLong(), dir.getOpposite()));
        long askerImage = asker == null ? NONE : asker.image;
        Direction worldDir = towards(askerImage, port.image);
        if (worldDir == null) worldDir = ship.dirToWorld(dir);
        BlockPos target = BlockPos.of(port.image);
        if (!level.isLoaded(target)) return 0;
        depth++;
        try {
            BlockState world = level.getBlockState(target);
            if (!open(world)) return ask(level, target, worldDir, kind);
            // open in the world: another ship's block may be in that cell
            for (Rec other = st.occupancy.get(port.image); other != null; other = other.nextSameImage) {
                if (other.ship == ship) continue;
                BlockPos otherPos = BlockPos.of(other.cell);
                if (!level.isLoaded(otherPos)) continue;
                Direction otherDir = other.ship.shipDirFrom(askerImage != NONE ? askerImage : port.image, other, worldDir);
                return ask(level, otherPos, otherDir, kind);
            }
            return world.isAir() ? 0 : ask(level, target, worldDir, kind);
        } finally {
            depth--;
        }
    }

    /** A world block asks about an open world cell a ship block's centre is in: that ship block answers. */
    private static int reverse(ServerLevel level, Rec rec, BlockPos pos, Direction dir, int kind) {
        if (!open(level.getBlockState(pos))) return -1; // the world's own block in that cell wins
        BlockPos shipPos = BlockPos.of(rec.cell);
        if (!level.isLoaded(shipPos)) return 0;
        long askerCell = BlockPos.offset(pos.asLong(), dir.getOpposite());
        Direction shipDir = rec.ship.shipDirFrom(askerCell, rec, dir);
        depth++;
        try {
            return ask(level, shipPos, shipDir, kind);
        } finally {
            depth--;
        }
    }

    /**
     * Whether a world cell lets a ship block in it count: air, or a block that placing one there would
     * replace (water, grass, snow, fire) and that gives no power itself. A raft on a lake still counts.
     */
    private static boolean open(BlockState world) {
        return world.isAir() || world.canBeReplaced() && !world.isSignalSource();
    }

    /**
     * Whether a ship block whose centre is in a world cell shares it with the world block there, for redstone:
     * the world block isn't {@link #open} (in an open cell the ship block stands in the cell itself) and isn't a
     * full solid block (a ship block can only be in its cell by tunnelling into it). Redstone dust, a liquid
     * that carries power, rails, pressure plates, buttons, torches, doors, carpets and the like.
     */
    private static boolean sharesCell(ServerLevel level, BlockPos pos, BlockState world) {
        return !open(world) && !world.isCollisionShapeFullBlock(level, pos);
    }

    private static int ask(ServerLevel level, BlockPos pos, Direction dir, int kind) {
        return switch (kind) {
            case SIGNAL -> level.getSignal(pos, dir);
            case DIRECT -> level.getDirectSignal(pos, dir);
            case CONTROL -> level.getControlInputSignal(pos, dir, false);
            default -> level.getControlInputSignal(pos, dir, true);
        };
    }

    /** The face direction from one cell to the next, or null when they aren't face neighbours. */
    @Nullable
    private static Direction towards(long from, long to) {
        if (from == NONE || to == NONE) return null;
        int dx = BlockPos.getX(to) - BlockPos.getX(from);
        int dy = BlockPos.getY(to) - BlockPos.getY(from);
        int dz = BlockPos.getZ(to) - BlockPos.getZ(from);
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) return null;
        return Direction.fromDelta(dx, dy, dz);
    }

    // ---- the server tick: follow every ship's redstone blocks ------------------------------------

    @ApiStatus.Internal
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || broken || !(event.level instanceof ServerLevel level)) return;
        try {
            if (!CamafyConfig.redstoneBridge() || !Ships.available()) {
                LevelState st = stateIfAny(level);
                if (st != null) {
                    dropAll(level, st);
                    refreshActive();
                }
                return;
            }
            update(level);
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static void update(ServerLevel level) {
        LevelState st;
        synchronized (LEVELS) {
            st = LEVELS.computeIfAbsent(level, l -> new LevelState());
        }
        lastLevel = level;
        lastState = st;
        long now = level.getGameTime();
        double margin = CamafyConfig.redstoneBridgeHysteresis();
        List<ShipRef> loaded = new ArrayList<>();
        Ships.forEachLoaded(level, loaded::add);
        LongSet seen = new LongOpenHashSet();
        Pending pending = st.pending;
        pending.clear();

        for (ShipRef ref : loaded) {
            long id = ref.id();
            seen.add(id);
            ShipState ship = st.ships.get(id);
            if (ship == null) {
                ship = new ShipState(id, ref);
                st.ships.put(id, ship);
            }
            boolean due = ship.dirty || now >= ship.rebuildAt;
            if (!due && ship.recs.length == 0) continue; // nothing to follow: skip the transforms too
            Matrix4d toWorld = ref.shipToWorld(ShipRef.Pose.TICK);
            Matrix4d toShip = ref.worldToShip(ShipRef.Pose.TICK);
            if (toWorld == null || toShip == null) {
                forget(ship, pending);
                continue;
            }
            ship.toWorld = toWorld;
            ship.toShip = toShip;
            if (due) rebuild(level, ship, pending, now);
            Vector3d v = st.scratch;
            Rec[] recs = ship.recs;
            int budget = MAX_WAKES_PER_SHIP;
            int deferred = -1;
            for (int k = 0, n = recs.length, i = ship.recCursor < n ? ship.recCursor : 0; k < n; k++, i = i + 1 < n ? i + 1 : 0) {
                Rec rec = recs[i];
                long image = cellOf(toWorld, rec.cell, rec.image, margin, v);
                if (image == rec.image) continue;
                if (rec.emitter) {
                    // over this tick's budget: it keeps its old cell, and next tick starts here
                    if (budget < 2) {
                        if (deferred < 0) deferred = i;
                        continue;
                    }
                    // only an emitter that is putting out power changes anything for the world's blocks
                    // (one that switches on or off later wakes them through its own update)
                    if (rec.image == NONE || image == NONE || isHot(level, rec)) {
                        budget -= 2;
                        pending.world(rec.image, rec.block, rec.cell);
                        pending.world(image, rec.block, rec.cell);
                    }
                }
                rec.image = image;
            }
            ship.recCursor = Math.max(deferred, 0);
            Port[] ports = ship.ports;
            budget = MAX_WAKES_PER_SHIP;
            deferred = -1;
            for (int k = 0, n = ports.length, i = ship.portCursor < n ? ship.portCursor : 0; k < n; k++, i = i + 1 < n ? i + 1 : 0) {
                Port port = ports[i];
                long image = cellOf(toWorld, port.cell, port.image, margin, v);
                if (image == port.image) continue;
                if (budget < port.wakes) {
                    if (deferred < 0) deferred = i;
                    continue;
                }
                budget -= port.wakes;
                port.image = image;
                for (Rec rec : port.recs) pending.ship(rec, port);
            }
            ship.portCursor = Math.max(deferred, 0);
        }
        // ships that unloaded or were removed: their emitters leave the world's cells
        for (Iterator<ShipState> it = st.ships.values().iterator(); it.hasNext(); ) {
            ShipState ship = it.next();
            if (seen.contains(ship.id)) continue;
            forget(ship, pending);
            it.remove();
        }
        st.reindex();
        refreshActive();
        pending.flush(level, st);
    }

    /** Clears what a ship had in the world (its emitters' cells get their updates). */
    private static void forget(ShipState ship, Pending pending) {
        for (Rec rec : ship.recs) {
            if (rec.emitter && rec.image != NONE) pending.world(rec.image, rec.block, rec.cell);
            rec.image = NONE;
        }
        for (Port port : ship.ports) port.image = NONE;
        ship.toWorld = null;
        ship.toShip = null;
    }

    /** Lists a ship's redstone blocks and the empty cells around them again (keeping what didn't change). */
    private static void rebuild(ServerLevel level, ShipState ship, Pending pending, long now) {
        ship.dirty = false;
        ship.rebuildAt = now + REBUILD_EVERY + Math.floorMod(ship.id, 20);
        LoadedBlocks blocks = new LoadedBlocks(level);
        Long2ObjectOpenHashMap<Rec> found = new Long2ObjectOpenHashMap<>();
        LongArrayList order = new LongArrayList();
        // the sources and the components (palette-culled: ships without redstone cost next to nothing)
        ship.ref.forEachBlock(ShipRedstone::isComponentState, (pos, state) -> {
            if (found.size() >= MAX_RECS_PER_SHIP) return;
            long cell = pos.asLong();
            Rec rec = new Rec(ship, cell, state.getBlock());
            rec.source = state.isSignalSource();
            rec.receiver = reacts(state.getBlock());
            found.put(cell, rec);
            order.add(cell);
        });
        // solid blocks touching them carry power to and from them (a plank under a lever, beside a door)
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int components = order.size();
        for (int i = 0; i < components && found.size() < MAX_RECS_PER_SHIP; i++) {
            long cell = order.getLong(i);
            for (Direction d : Direction.values()) {
                long next = BlockPos.offset(cell, d);
                if (found.containsKey(next)) continue;
                cursor.set(next);
                BlockState state = blocks.get(cursor);
                if (state.isAir() || !state.isRedstoneConductor(level, cursor)) continue;
                Rec rec = new Rec(ship, next, state.getBlock());
                rec.conductor = true;
                found.put(next, rec);
                order.add(next);
                if (found.size() >= MAX_RECS_PER_SHIP) break;
            }
        }
        // the empty cells around them: where the world shows through
        Long2ObjectOpenHashMap<Port> ports = new Long2ObjectOpenHashMap<>();
        List<Rec> recs = new ArrayList<>(order.size());
        for (int i = 0; i < order.size(); i++) {
            Rec rec = found.get(order.getLong(i));
            List<Port> mine = new ArrayList<>(6);
            for (Direction d : Direction.values()) {
                long next = BlockPos.offset(rec.cell, d);
                if (found.containsKey(next)) continue;
                Port port = ports.get(next);
                if (port == null) {
                    cursor.set(next);
                    if (!blocks.get(cursor).isAir()) continue;
                    port = new Port(ship, next);
                    ports.put(next, port);
                }
                port.add(rec);
                mine.add(port);
            }
            if (mine.isEmpty()) continue; // buried in the hull: nothing outside can reach it
            rec.emitter = rec.source || rec.conductor;
            recs.add(rec);
        }
        Long2ObjectOpenHashMap<Rec> byCell = new Long2ObjectOpenHashMap<>();
        for (Rec rec : recs) byCell.put(rec.cell, rec);
        // keep the cells already worked out (and their hysteresis); what left the world gets its updates
        for (Rec old : ship.recs) {
            Rec kept = byCell.get(old.cell);
            if (kept != null && kept.emitter == old.emitter) {
                kept.image = old.image;
            } else if (old.emitter && old.image != NONE) {
                pending.world(old.image, old.block, old.cell);
            }
        }
        for (Port old : ship.ports) {
            Port kept = ports.get(old.cell);
            if (kept != null) kept.image = old.image;
        }
        List<Port> livePorts = new ArrayList<>(ports.size());
        for (Port port : ports.values()) {
            port.trim(byCell);
            if (port.recs.length > 0) livePorts.add(port);
        }
        ship.recs = recs.toArray(new Rec[0]);
        ship.ports = livePorts.toArray(new Port[0]);
        ship.recByCell = byCell;
        ship.recCursor = 0;
        ship.portCursor = 0;
    }

    /** A block that powers or listens: a power source, or one that reacts to its neighbours changing. */
    static boolean isComponentState(BlockState state) {
        if (state.isAir()) return false;
        return state.isSignalSource() || reacts(state.getBlock());
    }

    /** Whether a block reacts to its neighbours changing (overrides {@code neighborChanged}): how redstone listens. */
    static boolean reacts(Block block) {
        if (block instanceof LiquidBlock) return false;
        if (block instanceof PistonBaseBlock || block instanceof RedstoneLampBlock || block instanceof DoorBlock
                || block instanceof TrapDoorBlock || block instanceof FenceGateBlock || block instanceof BaseRailBlock
                || block instanceof NoteBlock || block instanceof TntBlock || block instanceof DispenserBlock
                || block instanceof HopperBlock || block instanceof BellBlock || block instanceof DiodeBlock
                || block instanceof RedStoneWireBlock || block instanceof RedstoneTorchBlock || block instanceof CommandBlock) {
            return true;
        }
        return REACTS.computeIfAbsent(block.getClass(), ShipRedstone::overridesNeighborChanged);
    }

    /** Whether a ship emitter is putting out any power right now (a lit torch, a lever on, a powered plank). */
    private static boolean isHot(ServerLevel level, Rec rec) {
        BlockPos at = BlockPos.of(rec.cell);
        if (!level.isLoaded(at)) return false;
        if (rec.conductor) return level.getDirectSignalTo(at) > 0;
        BlockState state = level.getBlockState(at);
        for (Direction d : Direction.values()) {
            if (state.getSignal(level, at, d) > 0 || state.getDirectSignal(level, at, d) > 0) return true;
        }
        return false;
    }

    private static boolean overridesNeighborChanged(Class<?> type) {
        for (Class<?> c = type; c != null && c != Block.class && c != BlockBehaviour.class && c != Object.class; c = c.getSuperclass()) {
            for (String name : new String[]{NEIGHBOR_CHANGED, NEIGHBOR_CHANGED_SRG, "neighborChanged"}) {
                try {
                    c.getDeclaredMethod(name, BlockState.class, Level.class, BlockPos.class, Block.class, BlockPos.class, boolean.class);
                    return true;
                } catch (NoSuchMethodException | SecurityException ignored) {
                    // try the next name, then the superclass
                }
            }
        }
        return false;
    }

    private static String remap(String srg) {
        try {
            return ObfuscationReflectionHelper.remapName(cpw.mods.modlauncher.api.INameMappingService.Domain.METHOD, srg);
        } catch (Throwable t) {
            return srg;
        }
    }

    /**
     * The cell holding the centre of ship cell {@code cell} in the world, keeping {@code previous} while the
     * centre is within {@code margin} of it (no flicker on a boundary).
     */
    private static long cellOf(Matrix4d toWorld, long cell, long previous, double margin, Vector3d v) {
        v.set(BlockPos.getX(cell) + 0.5, BlockPos.getY(cell) + 0.5, BlockPos.getZ(cell) + 0.5);
        toWorld.transformPosition(v);
        if (!Double.isFinite(v.x) || !Double.isFinite(v.y) || !Double.isFinite(v.z)) return NONE;
        if (previous != NONE) {
            int px = BlockPos.getX(previous), py = BlockPos.getY(previous), pz = BlockPos.getZ(previous);
            if (v.x >= px - margin && v.x < px + 1 + margin && v.y >= py - margin && v.y < py + 1 + margin
                    && v.z >= pz - margin && v.z < pz + 1 + margin) {
                return previous;
            }
        }
        return BlockPos.asLong(Mth.floor(v.x), Mth.floor(v.y), Mth.floor(v.z));
    }

    // ---- updates as they happen ------------------------------------------------------------------

    /**
     * A block notifying its neighbours: a world block changing wakes the ship components that see its
     * cell, and a ship emitter changing wakes the world blocks around the cell it is in.
     */
    @ApiStatus.Internal
    public static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (!active || broken || !(event.getLevel() instanceof ServerLevel level)) return;
        LevelState st = stateIfAny(level);
        if (st == null || st.empty || eventDepth >= MAX_EVENT_DEPTH) return;
        if (!level.getServer().isSameThread()) return;
        BlockPos pos = event.getPos();
        long key = pos.asLong();
        BlockState state = event.getState();
        eventDepth++;
        try {
            // a world block changed: the ship components reading its cell look again
            for (Port port = st.portsByImage.get(key); port != null; port = port.nextSameImage) {
                wakeShipSide(level, port, state.getBlock());
            }
            // a ship block changed
            Rec rec = st.recsByCell.get(key);
            if (rec != null) {
                if (rec.emitter && rec.image != NONE) wakeWorld(level, rec.image, state.getBlock(), rec.cell);
                if (state.getBlock() != rec.block) rec.ship.dirty = true; // taken away or replaced
                return;
            }
            Port port = st.portsByCell.get(key);
            if (port != null) {
                if (!state.isAir()) {
                    port.ship.dirty = true; // a block went into a cell the world showed through
                } else if (port.image != NONE) {
                    // an empty ship cell updated (the block in front of a repeater): the world block in it, and around it
                    BlockPos image = BlockPos.of(port.image);
                    if (loadedAround(level, image)) {
                        level.neighborChanged(image, state.getBlock(), image);
                        level.updateNeighborsAt(image, state.getBlock());
                    }
                }
                return;
            }
            // a new component, or a block taken from beside one, on a ship: list that ship again next tick
            boolean candidate = isComponentState(state);
            boolean besideRec = false;
            if (!candidate && state.isAir()) {
                for (Direction d : Direction.values()) {
                    Rec beside = st.recsByCell.get(BlockPos.offset(key, d));
                    if (beside != null) {
                        beside.ship.dirty = true;
                        besideRec = true;
                        break;
                    }
                }
            }
            if (candidate && !besideRec && Ships.inShipyard(level, pos)) {
                ShipRef ship = Ships.managing(level, pos);
                ShipState known = ship == null ? null : st.ships.get(ship.id());
                if (known != null) known.dirty = true;
            }
        } catch (Throwable t) {
            fail(t);
        } finally {
            eventDepth--;
        }
    }

    /** The components beside a port look again: a listener re-reads, a solid block passes it on. */
    private static void wakeShipSide(ServerLevel level, Port port, Block cause) {
        BlockPos from = BlockPos.of(port.cell);
        for (Rec rec : port.recs) {
            BlockPos at = BlockPos.of(rec.cell);
            if (!level.isLoaded(at)) continue;
            if (rec.receiver) level.neighborChanged(at, cause, from);
            if (rec.conductor) level.updateNeighborsAt(at, rec.block);
        }
    }

    /**
     * The world blocks around the cell a ship emitter is in (or was in) look again, and so does a world block
     * that {@linkplain #sharesCell shares that cell} with it (dust under a ship's redstone block), told that
     * the ship block at {@code from} changed.
     */
    private static void wakeWorld(ServerLevel level, long cell, Block cause, long from) {
        BlockPos at = BlockPos.of(cell);
        if (!loadedAround(level, at)) return;
        level.updateNeighborsAt(at, cause);
        if (sharesCell(level, at, level.getBlockState(at))) level.neighborChanged(at, cause, from == NONE ? at : BlockPos.of(from));
    }

    private static boolean loadedAround(ServerLevel level, BlockPos at) {
        return level.hasChunksAt(at.getX() - 1, at.getZ() - 1, at.getX() + 1, at.getZ() + 1);
    }

    // ---- lifecycle -------------------------------------------------------------------------------

    @ApiStatus.Internal
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            synchronized (LEVELS) {
                LEVELS.remove(level);
            }
            if (lastLevel == level) {
                lastLevel = null;
                lastState = null;
            }
            refreshActive();
        }
    }

    @ApiStatus.Internal
    public static void onServerStopped(ServerStoppedEvent event) {
        synchronized (LEVELS) {
            LEVELS.clear();
        }
        lastLevel = null;
        lastState = null;
        active = false;
        depth = 0;
        eventDepth = 0;
    }

    /** The bridge was switched off: every emitter leaves the world's cells (lamps go out), then nothing is followed. */
    private static void dropAll(ServerLevel level, LevelState st) {
        Pending pending = st.pending;
        pending.clear();
        for (ShipState ship : st.ships.values()) forget(ship, pending);
        st.ships.clear();
        st.reindex();
        pending.flush(level, st);
    }

    private static void refreshActive() {
        boolean any = false;
        synchronized (LEVELS) {
            for (LevelState st : LEVELS.values()) {
                if (!st.empty) {
                    any = true;
                    break;
                }
            }
        }
        active = any;
    }

    @Nullable
    private static LevelState stateIfAny(Level level) {
        if (level == lastLevel) return lastState;
        LevelState st;
        synchronized (LEVELS) {
            st = LEVELS.get(level);
        }
        if (st != null) {
            lastLevel = level;
            lastState = st;
        }
        return st;
    }

    private static void fail(Throwable t) {
        if (broken) return;
        broken = true;
        active = false;
        LOGGER.error("Camafy: the ship redstone bridge failed and is off until the game restarts", t);
    }

    // ---- state -----------------------------------------------------------------------------------

    private static final class LevelState {
        final Long2ObjectOpenHashMap<ShipState> ships = new Long2ObjectOpenHashMap<>();
        /** World cell -> the emitting ship blocks whose centres are in it (chained by {@code nextSameImage}). */
        final Long2ObjectOpenHashMap<Rec> occupancy = new Long2ObjectOpenHashMap<>();
        /** Ship cell -> the redstone block there. */
        final Long2ObjectOpenHashMap<Rec> recsByCell = new Long2ObjectOpenHashMap<>();
        /** Empty ship cell -> its port. */
        final Long2ObjectOpenHashMap<Port> portsByCell = new Long2ObjectOpenHashMap<>();
        /** World cell -> the ports that show it (chained). */
        final Long2ObjectOpenHashMap<Port> portsByImage = new Long2ObjectOpenHashMap<>();
        final Pending pending = new Pending();
        final Vector3d scratch = new Vector3d();
        boolean empty = true;

        void reindex() {
            occupancy.clear();
            recsByCell.clear();
            portsByCell.clear();
            portsByImage.clear();
            for (ShipState ship : ships.values()) {
                for (Rec rec : ship.recs) {
                    recsByCell.put(rec.cell, rec);
                    rec.nextSameImage = null;
                    if (rec.emitter && rec.image != NONE) rec.nextSameImage = occupancy.put(rec.image, rec);
                }
                for (Port port : ship.ports) {
                    portsByCell.put(port.cell, port);
                    port.nextSameImage = null;
                    if (port.image != NONE) port.nextSameImage = portsByImage.put(port.image, port);
                }
            }
            empty = recsByCell.isEmpty();
        }
    }

    private static final class ShipState {
        final long id;
        final ShipRef ref;
        Rec[] recs = new Rec[0];
        Port[] ports = new Port[0];
        Long2ObjectOpenHashMap<Rec> recByCell = new Long2ObjectOpenHashMap<>();
        @Nullable
        Matrix4d toWorld;
        @Nullable
        Matrix4d toShip;
        boolean dirty = true;
        long rebuildAt;
        /** Where next tick's pass over the recs and ports starts (round-robin under the wake budget). */
        int recCursor;
        int portCursor;

        ShipState(long id, ShipRef ref) {
            this.id = id;
            this.ref = ref;
        }

        /** A ship direction in the world (rotated, snapped to the nearest face). */
        Direction dirToWorld(Direction shipDir) {
            Matrix4d m = toWorld;
            if (m == null) return shipDir;
            Vector3d v = new Vector3d(shipDir.getStepX(), shipDir.getStepY(), shipDir.getStepZ());
            m.transformDirection(v);
            return Direction.getNearest(v.x, v.y, v.z);
        }

        /**
         * The ship-space direction from the cell a world block at {@code askerWorldCell} shows in on this
         * ship toward {@code rec}: from the cell offset when they are face neighbours, else the world
         * direction turned into the ship and snapped.
         */
        Direction shipDirFrom(long askerWorldCell, Rec rec, Direction worldDir) {
            Matrix4d m = toShip;
            if (m == null) return worldDir;
            if (askerWorldCell != NONE) {
                Vector3d v = new Vector3d(BlockPos.getX(askerWorldCell) + 0.5, BlockPos.getY(askerWorldCell) + 0.5,
                        BlockPos.getZ(askerWorldCell) + 0.5);
                m.transformPosition(v);
                if (Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z)) {
                    Direction d = towards(BlockPos.asLong(Mth.floor(v.x), Mth.floor(v.y), Mth.floor(v.z)), rec.cell);
                    if (d != null) return d;
                }
            }
            Vector3d v = new Vector3d(worldDir.getStepX(), worldDir.getStepY(), worldDir.getStepZ());
            m.transformDirection(v);
            return Direction.getNearest(v.x, v.y, v.z);
        }
    }

    /** A ship block that powers or listens, and the world cell its centre is in. */
    private static final class Rec {
        final ShipState ship;
        final long cell;
        final Block block;
        boolean source;
        boolean receiver;
        boolean conductor;
        /** Answers for the world (a source, or a solid block powered on the ship). */
        boolean emitter;
        long image = NONE;
        @Nullable
        Rec nextSameImage;

        Rec(ShipState ship, long cell, Block block) {
            this.ship = ship;
            this.cell = cell;
            this.block = block;
        }
    }

    /** An empty ship cell beside redstone blocks, and the world cell its centre is in. */
    private static final class Port {
        final ShipState ship;
        final long cell;
        Rec[] recs = new Rec[0];
        /** How many of {@link #recs} listen or pass power on: what waking them costs. */
        int wakes;
        long image = NONE;
        @Nullable
        Port nextSameImage;

        Port(ShipState ship, long cell) {
            this.ship = ship;
            this.cell = cell;
        }

        void add(Rec rec) {
            Rec[] grown = java.util.Arrays.copyOf(recs, recs.length + 1);
            grown[recs.length] = rec;
            recs = grown;
        }

        /** Keeps only the redstone blocks that made the list (buried ones were dropped). */
        void trim(Long2ObjectOpenHashMap<Rec> kept) {
            int n = 0;
            for (Rec rec : recs) if (kept.get(rec.cell) == rec) n++;
            if (n != recs.length) {
                Rec[] out = new Rec[n];
                int i = 0;
                for (Rec rec : recs) if (kept.get(rec.cell) == rec) out[i++] = rec;
                recs = out;
            }
            wakes = 0;
            for (Rec rec : recs) if (rec.receiver || rec.conductor) wakes++;
        }
    }

    /** Updates owed after a tick's moves, sent once the indexes show the new cells. */
    private static final class Pending {
        final LongArrayList worldCells = new LongArrayList();
        final List<Block> worldBlocks = new ArrayList<>();
        /** The ship cell of the emitter each world cell is woken for. */
        final LongArrayList worldFrom = new LongArrayList();
        final LongOpenHashSet worldSeen = new LongOpenHashSet();
        final List<Rec> shipRecs = new ArrayList<>();
        final List<Port> shipPorts = new ArrayList<>();
        final java.util.Set<Rec> shipSeen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

        void clear() {
            worldCells.clear();
            worldBlocks.clear();
            worldFrom.clear();
            worldSeen.clear();
            shipRecs.clear();
            shipPorts.clear();
            shipSeen.clear();
        }

        void world(long cell, Block block, long from) {
            if (cell == NONE || !worldSeen.add(cell)) return;
            worldCells.add(cell);
            worldBlocks.add(block);
            worldFrom.add(from);
        }

        void ship(Rec rec, @Nullable Port port) {
            if (!rec.receiver && !rec.conductor) return;
            if (!shipSeen.add(rec)) return;
            shipRecs.add(rec);
            shipPorts.add(port);
        }

        void flush(ServerLevel level, LevelState st) {
            eventDepth++;
            try {
                for (int i = 0; i < worldCells.size(); i++) {
                    wakeWorld(level, worldCells.getLong(i), worldBlocks.get(i), worldFrom.getLong(i));
                }
                for (int i = 0; i < shipRecs.size(); i++) {
                    Rec rec = shipRecs.get(i);
                    BlockPos at = BlockPos.of(rec.cell);
                    if (!level.isLoaded(at)) continue;
                    Port port = shipPorts.get(i);
                    BlockPos from = port != null ? BlockPos.of(port.cell) : at;
                    if (rec.receiver) level.neighborChanged(at, Blocks.AIR, from);
                    if (rec.conductor) level.updateNeighborsAt(at, rec.block);
                }
            } finally {
                eventDepth--;
                clear();
            }
        }
    }

    /** For tests and debugging: how many ship blocks are followed in a level. */
    @ApiStatus.Internal
    public static int followed(Level level) {
        LevelState st = stateIfAny(level);
        return st == null ? 0 : st.recsByCell.size();
    }

}
