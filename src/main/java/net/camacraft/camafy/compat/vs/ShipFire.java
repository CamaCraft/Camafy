package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.liquid.LiquidFire;
import net.camacraft.camafy.liquid.coating.Coating;
import net.camacraft.camafy.liquid.coating.Coatings;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent.Unload;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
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
 * don't) touch a world fire block, a burning liquid ({@link LiquidFire#isBurning}: Flow Fun!'s burning fuels, since
 * 0.1.34) or lava catches fire. It doesn't catch at a touch: the contact has to last, about
 * a second for planks in fire (500 ticks over the block's burn and ignite odds, between a quarter second and two),
 * a quarter of that in lava, three times as long for a ship that is wet ({@link Coatings#ofShip}: afloat, rained on)
 * and no time at all for one carrying a fuel's coat, which also burns on blocks that don't (its coat burns, hotter
 * and longer). A fuel-coated ship doesn't even have to touch: like a coated entity it catches from any flame within its
 * coat's reach ({@link Coatings#flameReach}, gasoline's two blocks; {@link Coatings#isFlame}'s blocks, a torch or a
 * campfire too, and burning bodies), measured from its blocks, at the block nearest the flame (since 0.1.35; not in
 * the rain). The fire starts where the ship touched and spreads over it from there: a burning part round each
 * such place, growing by the block's ignite odds (planks three quarters of a block a second, wool two blocks),
 * with the entity flames drawn on that part (Camafy's client half) and the rest of the ship still whole.
 * It burns for 8 seconds after it last touched fire or 15 after lava (an entity's). While it burns, every half
 * second it tries to set its own flammable blocks in the burning part on real fire (a fire block in an empty cell
 * beside one, more tries the bigger the ship, each as likely as the block is flammable), and vanilla's fire rules
 * take it from there, as long as {@code doFireTick} is on; and whatever lives and stands on or touches the burning
 * part is set alight and hurt as by a fire block (not the fire-immune; fire resistance takes the damage), and every
 * half second it lights a burnable liquid its burning part is in or beside (a fuel pool, {@link LiquidFire#ignite};
 * since 0.1.34), as a burning entity falling into it does. It goes
 * out when its time runs out, when it is mostly under water (half its solid blocks or more in water; the real fire
 * blocks on it whose cell is under water go out too), in the rain (as a burning entity does), and when something
 * takes its fire time away ({@link #reduceFireTicks}: Full Stop's wind of its own speed). A minigame that protects
 * a block keeps fire out of it and in it ({@link MatchPolicies#mayAlter}); the burn itself is the world's, like a
 * fire block's, and asks nobody.
 *
 * <p><b>Since 0.1.36</b>: a fire block on the ship itself (flint and steel used on it, fire spread onto it) and fire
 * against one of its blocks' faces count as touching fire too, and the block that caught takes real fire at once (with
 * {@code doFireTick}); a burning ship sets empty world cells round its burning blocks alight by vanilla's odds and
 * catches another ship within a block of air of its burning part ({@code valkyrienSkies.fireSpreadsAcrossShips}, with
 * {@code doFireTick} only; the fire blocks themselves spread between ships and the world through
 * {@code mixin.vs.FireBlockShipSpreadMixin}); and a ship carrying a burnable liquid heats while fire or lava is against
 * its hull or while it burns, and lights that fuel when hot ({@link #heat}), as it does the fuel its fire reaches.
 *
 * <p>Server side, each level's ships looked at every {@value #EVERY} ticks. A ship that isn't burning and has no
 * fire or lava in the world sections round its box (their palettes only) costs nothing more; otherwise its blocks
 * are listed once every {@value #HULL_TICKS} ticks (its solid blocks, and of those and of its flammable blocks the
 * ones on its surface, the only ones that can cover or touch anything; at most {@value #MAX_CELLS} of each, sampled
 * evenly beyond that). Burning ships are saved with the level, burning parts and all, and sent to the players in
 * it on Camafy's {@code camafy:shipfire} channel ({@link ShipFireNet}).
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
    /** Burning parts kept per ship at most, and the radius (blocks) a new one starts with. */
    static final int MAX_SEEDS = 8;
    static final float SEED_RADIUS = 0.75F;
    /** A fuel-coated ship's fire: this many times the growth and the spread tries, and this many fire ticks more per point of the coat's flammability. */
    static final float COAT_BOOST = 3.0F;
    static final int COAT_TICKS_PER_FLAMMABILITY = 4;
    /** A fuel-coated ship's look for a flame within its coat's reach: world cells read and flames weighed at most. */
    static final int REACH_CELL_BUDGET = 16384, REACH_FLAMES = 24;
    /** Blocks a flame may be beyond the reach and still count (a ship's pose is never exact). */
    static final double REACH_MARGIN = 0.01;
    /**
     * Ship to ship (0.1.36): a burning block's centre this far (blocks, world) from a flammable block of another ship
     * reaches it: touching blocks are a block apart, a block of air between them two.
     */
    static final double SHIP_REACH = 2.05;
    /** Burning blocks a look may set the world alight from (0.1.36), and the odds out of which a cell round one catches. */
    static final int WORLD_SPREAD_BLOCKS = 4, WORLD_SPREAD_ODDS = 350;
    /** Ticks of heat (fire against the hull, lava twice as fast, the ship's own fire) that light the fuel it carries (0.1.36). */
    static final int HEAT_TO_LIGHT_FUEL = 100;
    /** Burnable liquid blocks a ship's hull keeps (to light when it is heated, or when its fire reaches them). */
    static final int MAX_FUEL = 64;

    private static final byte SOLID = 1, FLAMMABLE = 2, FUEL = 4;
    private static final long NONE = Long.MIN_VALUE;
    private static final Map<BlockState, Byte> FLAGS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Hull>> HULLS = new HashMap<>();
    private static final Map<ServerLevel, LongOpenHashSet> SENT = new HashMap<>();
    /** Per ship: a flammable block of it beside a fire block on it (shipyard, packed), looked for once a second (0.1.36). */
    private static final Map<ServerLevel, Long2LongOpenHashMap> OWN_FIRE = new HashMap<>();
    /** Per ship carrying fuel: ticks of heat so far (0.1.36). */
    private static final Map<ServerLevel, Long2IntOpenHashMap> HEAT = new HashMap<>();

    /** How many fire blocks ships smothered, and set on ships, this server run (for the harness and the log). */
    private static long smothered, spread, burned, caught, litLiquids, reachCaught, worldLit, shipToShip, fuelHeated;

    private ShipFire() {}

    // ---- API ----------------------------------------------------------------------------------

    /** Whether the ship is on fire (server: its fire ticks; see the client half for clients). */
    public static boolean burning(ServerLevel level, long shipId) {
        Fire f = data(level).fires.get(shipId);
        return f != null && f.ticks > 0;
    }

    /** The ship's remaining fire ticks (0 when not burning). */
    public static int fireTicks(ServerLevel level, long shipId) {
        Fire f = data(level).fires.get(shipId);
        return f == null ? 0 : Math.max(0, f.ticks);
    }

    /**
     * Sets the whole ship on fire at once for at least {@code ticks}, when catching fire is switched on (a command,
     * a test; touching fire catches where it touched and spreads: {@link #ignite(ServerLevel, long, int, BlockPos)}).
     */
    public static void ignite(ServerLevel level, long shipId, int ticks) {
        ignite(level, shipId, ticks, null);
    }

    /**
     * Sets a ship on fire for at least {@code ticks}, starting at one of its blocks ({@code shipyardAt}, from where
     * the fire spreads over it) or, with {@code null}, all of it at once. Only when catching fire is switched on.
     *
     * @since 0.1.33
     */
    public static void ignite(ServerLevel level, long shipId, int ticks, @Nullable BlockPos shipyardAt) {
        if (!CamafyConfig.shipsCatchFire() || ticks <= 0) return;
        Data d = data(level);
        Fire f = d.fires.computeIfAbsent(shipId, k -> new Fire());
        if (f.ticks < ticks) f.ticks = ticks;
        if (shipyardAt == null) f.whole = true;
        else addSeed(f, shipyardAt.asLong(), growth(level.getBlockState(shipyardAt)));
        d.setDirty();
    }

    /** Puts a burning ship out. */
    public static void extinguish(ServerLevel level, long shipId) {
        Data d = data(level);
        if (d.fires.remove(shipId) != null) d.setDirty();
    }

    /**
     * Takes {@code ticks} off a burning ship's remaining fire time (wind, a splash): at 0 it is out, with vanilla's
     * extinguish sound. Returns what is left; 0 and nothing done for a ship that isn't burning.
     *
     * @since 0.1.33
     */
    public static int reduceFireTicks(ServerLevel level, long shipId, int ticks) {
        Data d = data(level);
        Fire f = d.fires.get(shipId);
        if (f == null || f.ticks <= 0) return 0;
        if (ticks <= 0) return f.ticks;
        f.ticks -= ticks;
        d.setDirty();
        if (f.ticks > 0) return f.ticks;
        d.fires.remove(shipId);
        ShipRef ref = Ships.byId(level, shipId);
        if (ref != null && ref.position() != null) {
            level.levelEvent(null, LevelEvent.SOUND_EXTINGUISH_FIRE, BlockPos.containing(ref.position()), 0);
        }
        return 0;
    }

    /**
     * Sets a burning ship's remaining fire time outright (0 or less: out, silently). Nothing happens for a ship
     * that isn't burning: {@link #ignite} sets one alight.
     *
     * @since 0.1.33
     */
    public static void setFireTicks(ServerLevel level, long shipId, int ticks) {
        Data d = data(level);
        Fire f = d.fires.get(shipId);
        if (f == null || f.ticks <= 0) return;
        if (ticks <= 0) d.fires.remove(shipId);
        else f.ticks = ticks;
        d.setDirty();
    }

    /**
     * How much of a burning ship burns, 0..1: the share of its flammable surface blocks inside its burning parts
     * (1 once the fire has spread all over it; 0 for a ship that isn't burning). Worked out each time the ship is
     * looked at.
     *
     * @since 0.1.33
     */
    public static float burningShare(ServerLevel level, long shipId) {
        Fire f = data(level).fires.get(shipId);
        return f == null || f.ticks <= 0 ? 0.0F : f.share;
    }

    /** Fire blocks smothered by ships this server run. */
    public static long smotheredCount() {
        return smothered;
    }

    /** Fire blocks burning ships set on themselves this server run. */
    public static long spreadCount() {
        return spread;
    }

    /** Times a burning ship set alight or hurt something on it this server run. */
    public static long burnedCount() {
        return burned;
    }

    /** Times a ship caught fire from a touch this server run. */
    public static long caughtCount() {
        return caught;
    }

    /**
     * Times a burning ship lit a burnable liquid ({@link LiquidFire}) it was in or beside this server run.
     *
     * @since 0.1.34
     */
    public static long liquidsLitCount() {
        return litLiquids;
    }

    /**
     * Times a fuel-coated ship caught from a flame within its coat's reach ({@link Coatings#flameReach}) without
     * touching it, this server run.
     *
     * @since 0.1.35
     */
    public static long reachCaughtCount() {
        return reachCaught;
    }

    /**
     * A burning ship's burning parts for a test: each one's block (shipyard), radius and growth a tick, flattened
     * as {@code x, y, z, radius, rate}; empty for a ship that isn't burning or burns all over.
     */
    public static double[] burningParts(ServerLevel level, long shipId) {
        Fire f = data(level).fires.get(shipId);
        if (f == null || f.ticks <= 0) return new double[0];
        double[] out = new double[5 * f.seeds.size()];
        for (int i = 0; i < f.seeds.size(); i++) {
            Seed seed = f.seeds.get(i);
            out[5 * i] = BlockPos.getX(seed.block);
            out[5 * i + 1] = BlockPos.getY(seed.block);
            out[5 * i + 2] = BlockPos.getZ(seed.block);
            out[5 * i + 3] = seed.radius;
            out[5 * i + 4] = seed.rate;
        }
        return out;
    }

    /**
     * Fire blocks burning ships set in the world beside them (with doFireTick on and
     * {@code valkyrienSkies.fireSpreadsAcrossShips}) this server run.
     *
     * @since 0.1.36
     */
    public static long worldLitCount() {
        return worldLit;
    }

    /** Times a ship caught from another burning ship beside it this server run. @since 0.1.36 */
    public static long shipToShipCount() {
        return shipToShip;
    }

    /** Times a heated ship lit the fuel it carries (a sealed tank on a ship in a fire) this server run. @since 0.1.36 */
    public static long fuelHeatedCount() {
        return fuelHeated;
    }

    /** A ship's heat (0.1.36): ticks of fire against its hull, towards {@value #HEAT_TO_LIGHT_FUEL}; 0 for a ship carrying no fuel. */
    public static int heat(ServerLevel level, long shipId) {
        Long2IntOpenHashMap heat = HEAT.get(level);
        return heat == null ? 0 : heat.get(shipId);
    }

    /** Ticks of unbroken contact with fire a ship that hasn't caught yet has had (0 for any other). */
    public static int contactTicks(ServerLevel level, long shipId) {
        Fire f = data(level).fires.get(shipId);
        return f == null || f.ticks > 0 ? 0 : f.contact;
    }

    // ---- the tick -------------------------------------------------------------------------------

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return; // frozen (/tick): fires stand still
        boolean smother = CamafyConfig.shipsSmotherFire(), fire = CamafyConfig.shipsCatchFire();
        long now = level.getGameTime();
        if (now % EVERY != 0) return;
        Data data = data(level);
        if (!fire && !data.fires.isEmpty()) {
            data.fires.clear();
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
        Long2LongOpenHashMap own = OWN_FIRE.get(level);
        if (own != null) own.keySet().removeIf(id -> !seen.contains(id));
        Long2IntOpenHashMap heat = HEAT.get(level);
        if (heat != null) heat.keySet().removeIf(id -> !seen.contains(id));
        // a burning ship that isn't loaded keeps its time (saved), as an entity in an unloaded chunk does
        sync(level, data, now);
    }

    private static void tickShip(ServerLevel level, ShipRef ref, Long2ObjectOpenHashMap<Hull> hulls, Data data,
                                 long now, boolean smother, boolean fire) {
        long id = ref.id();
        Fire f = data.fires.get(id);
        // a host's own fire rule for the place the ship is in (0.1.91; CamaCraft Frontiers' zones with fire spread off):
        // there a ship neither catches nor goes on burning, so it burns nobody and sets nothing alight
        if (fire && ref.position() != null && !MatchPolicies.fireMayTakeHold(level, BlockPos.containing(ref.position()))) {
            if (f != null) {
                data.fires.remove(id);
                data.setDirty();
                f = null;
            }
            fire = false;
        }
        // nothing to do for a ship that isn't burning and has no fire or lava anywhere near it (a palette check of the
        // world sections round its box): its blocks aren't even listed
        boolean near = fireOrLavaNear(level, ref);
        // fire blocks on the ship itself (flint and steel used on it, fire spread onto it): the flammable block beside
        // one touches fire as a block beside world fire would (0.1.36); looked for once a second, when those under
        // water also go out
        long own = ownFire(level, ref, now);
        if (!fire) own = NONE;
        // a fuel's coat catches from any flame within its reach, as a coated entity's does (0.1.35): a torch, a
        // campfire, fire, lava, a burning liquid or a burning entity that far from the ship's blocks
        Coating coat = fire ? Coatings.ofShip(level, id).orElse(null) : null;
        double reach = coat != null && coat.flammable() && Coatings.enabled() && (f == null || f.ticks <= 0)
                ? Coatings.flameReach(coat.flammability()) : 0.0;
        boolean flameInReach = reach > 0.0 && flameNear(level, ref, reach + REACH_MARGIN);
        // another burning ship beside it is catching it (0.1.36: counted by that ship's look)
        boolean shipContact = f != null && f.ticks <= 0 && now - f.lastContact <= 2L * EVERY;
        if (!near && own == NONE && !flameInReach && !shipContact && (f == null || f.ticks <= 0)) {
            if (f != null) {
                data.fires.remove(id); // it was catching and left the fire in time
                data.setDirty();
            }
            Long2IntOpenHashMap heat = HEAT.get(level);
            if (heat != null) heat.remove(id); // out of the fire: it cools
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

        // catching: a block's cube (its corners, a little in) in a fire block's cell or in lava, for long enough; or
        // a flammable block of the ship beside a fire block on the ship (0.1.36)
        if (fire && (near || own != NONE)) {
            boolean fuel = coat != null && coat.flammable();
            // a fuel's coat burns on any block; otherwise only the ship's flammable blocks can catch
            LongArrayList cells = fuel || (f != null && f.coat) ? hull.surface : hull.flammable;
            long[] where = new long[1];
            int touch = cells.isEmpty() || !near ? 0 : touching(level, cells, toWorld, where);
            if (touch == 0 && own != NONE) {
                touch = 1;
                where[0] = own;
            }
            if (touch != 0) {
                if (f == null) {
                    f = new Fire();
                    data.fires.put(id, f);
                }
                f.lastContact = now;
                int want = touch == 2 ? LAVA_TICKS : FIRE_TICKS;
                BlockState at = level.getBlockState(BlockPos.of(where[0]));
                if (f.ticks > 0) {
                    // already burning: its time starts again, and the fire takes hold here too
                    if (f.ticks < want) f.ticks = want;
                    addSeed(f, where[0], growth(at) * f.boost);
                } else {
                    f.contact += EVERY;
                    if (f.contact >= catchDelay(at, touch == 2, coat)) catchAt(level, id, f, where[0], want, coat, toWorld);
                }
                changed = true;
            } else if (f != null && f.ticks <= 0 && now - f.lastContact > 2L * EVERY) {
                data.fires.remove(id); // it let go of the fire before it caught
                f = null;
                changed = true;
            }
        }
        // a fuel's coat within its reach of a flame: alight at once, at the ship's block nearest the flame
        if (fire && flameInReach && (f == null || f.ticks <= 0) && !hull.surface.isEmpty() && !inRain(level, ref)) {
            long[] where = new long[1];
            if (flameWithinReach(level, ref, hull.surface, toWorld, scale, reach, where)) {
                if (f == null) {
                    f = new Fire();
                    data.fires.put(id, f);
                }
                f.lastContact = now;
                catchAt(level, id, f, where[0], FIRE_TICKS, coat, toWorld);
                reachCaught++;
                changed = true;
            }
        }
        // smothering: fire in a cell a solid block covers
        if (smother && near && scale >= SMOTHER_MIN_SCALE && !hull.surface.isEmpty()) smother(level, hull, toWorld, scale);
        // heat (0.1.36): a ship carrying fuel (a tank of gasoline) with fire or lava against its hull, or burning itself,
        // heats up, and once hot enough its fuel lights (sealed in, it bursts: the liquid's own rules)
        if (fire && !hull.fuel.isEmpty()) heat(level, hull, toWorld, f, near, now, id);

        if (f != null && f.ticks > 0) {
            f.ticks -= EVERY;
            changed = true;
            for (Seed seed : f.seeds) seed.radius = Math.min(512.0F, seed.radius + seed.rate * EVERY);
            if (f.ticks > 0 && (mostlyUnderWater(level, hull, toWorld) || inRain(level, ref))) {
                f.ticks = 0;
                level.levelEvent(null, LevelEvent.SOUND_EXTINGUISH_FIRE, BlockPos.containing(ref.position()), 0);
            }
            if (f.ticks > 0) {
                LongArrayList burning = f.coat ? hull.surface : hull.flammable;
                f.share = share(f, burning);
                if (now % (2L * EVERY) == 0 && level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)) {
                    spread(level, hull, f, level.getRandom());
                }
                burnEntities(level, ref, f, burning, toWorld, scale);
                if (now % (2L * EVERY) == 0) {
                    lightLiquids(level, ref, f, burning, toWorld);
                    lightOwnFuel(level, f, hull);
                    // the fire reaches past the ship (0.1.36): the world's flammable blocks beside its burning part may
                    // catch, and another ship within a block of air of it catches as from fire; none of it with
                    // doFireTick off
                    if (CamafyConfig.fireSpreadsAcrossShips() && level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)) {
                        spreadOut(level, ref, f, hull, toWorld, data, hulls, now);
                    }
                }
            } else {
                data.fires.remove(id);
            }
        }
        if (changed) data.setDirty();
    }

    /**
     * Ticks a block has to stay in fire before its ship catches: 500 over the block's burn and ignite odds (planks 20
     * ticks, wool and leaves 6, logs 40 at most), a quarter of it in lava, three times as long on a wet ship, none
     * for one that carries a fuel's coat.
     */
    static int catchDelay(BlockState at, boolean lava, @Nullable Coating coat) {
        if (coat != null && coat.flammable()) return 0;
        int odds = flammability(at) + igniteOdds(at);
        int delay = odds <= 0 ? 40 : Mth.clamp(Math.round(500.0F / odds), 5, 40);
        if (lava) delay = Math.max(EVERY, delay / 4);
        if (coat != null && coat.wet()) delay *= 3;
        return delay;
    }

    /**
     * The ship catches at its block {@code where} (shipyard) for {@code ticks}: longer and hotter in a fuel's coat,
     * which is what burns now (taken off). The fire starts there and spreads.
     */
    private static void catchAt(ServerLevel level, long id, Fire f, long where, int ticks, @Nullable Coating coat, Matrix4d toWorld) {
        f.contact = 0;
        f.ticks = ticks;
        if (coat != null && coat.flammable()) {
            f.coat = true;
            f.boost = COAT_BOOST;
            f.ticks += coat.flammability() * COAT_TICKS_PER_FLAMMABILITY;
            Coatings.clearShip(level, id); // the coat is what burns now
        }
        addSeed(f, where, growth(level.getBlockState(BlockPos.of(where))) * f.boost);
        // the block that caught takes real fire at once (0.1.36), with doFireTick on: a lone plank shows its flames as a
        // block; the rest of the ship's block fire comes from spreading
        if (level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)) setAlightBeside(level, BlockPos.of(where));
        Vector3d p = new Vector3d(BlockPos.getX(where) + 0.5, BlockPos.getY(where) + 0.5, BlockPos.getZ(where) + 0.5);
        toWorld.transformPosition(p);
        level.playSound(null, p.x, p.y, p.z, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1.0F,
                0.8F + level.getRandom().nextFloat() * 0.4F);
        caught++;
    }

    /** Whether a flame may be within {@code reach} of the ship's box: the palettes of the world sections round it, and burning bodies in it. */
    private static boolean flameNear(ServerLevel level, ShipRef ref, double reach) {
        if (near(level, ref, Coatings::isFlame, reach)) return true;
        AABB box = ref.worldAabb();
        return box != null && !level.getEntities((net.minecraft.world.entity.Entity) null, box.inflate(reach), ShipFire::burningBody).isEmpty();
    }

    private static boolean burningBody(net.minecraft.world.entity.Entity e) {
        return e.isAlive() && e.isOnFire() && !e.isSpectator();
    }

    /**
     * Whether a flame ({@link Coatings#isFlame}'s blocks, or a burning body) is within {@code reach} blocks of one of
     * the ship's blocks in {@code cells}: the largest gap along the ship's axes between the block's cube and the
     * flame's cell (or the body's box), as an entity's box grown by the reach meets a flame's cell. {@code where[0]}:
     * the ship block nearest a flame. Only loaded chunks, only the sections round the ship's grown box whose palettes
     * may hold a flame, at most {@value #REACH_CELL_BUDGET} cells read and {@value #REACH_FLAMES} flames weighed a look.
     */
    private static boolean flameWithinReach(ServerLevel level, ShipRef ref, LongArrayList cells, Matrix4d toWorld, double scale,
                                            double reach, long[] where) {
        AABB box = ref.worldAabb();
        Matrix4d toShip = ref.worldToShip(ShipRef.Pose.TICK);
        if (box == null || toShip == null || cells.isEmpty() || !(scale > 0.0)) return false;
        // a hair more than the reach: a flame's cell exactly the reach off the box's low side would be floored away
        box = box.inflate(reach + REACH_MARGIN);
        DoubleArrayList flames = new DoubleArrayList(); // x, y, z, half size (world)
        int minX = Mth.floor(box.minX), maxX = Mth.floor(box.maxX), minZ = Mth.floor(box.minZ), maxZ = Mth.floor(box.maxZ);
        int minY = Math.max(level.getMinBuildHeight(), Mth.floor(box.minY)), maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(box.maxY));
        int budget = REACH_CELL_BUDGET;
        scan:
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
                    if (section.hasOnlyAir() || !section.maybeHas(Coatings::isFlame)) continue;
                    int x0 = Math.max(minX, cx << 4), x1 = Math.min(maxX, (cx << 4) + 15);
                    int y0 = Math.max(minY, sy << 4), y1 = Math.min(maxY, (sy << 4) + 15);
                    int z0 = Math.max(minZ, cz << 4), z1 = Math.min(maxZ, (cz << 4) + 15);
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int x = x0; x <= x1; x++) {
                                if (--budget < 0) break scan;
                                if (!Coatings.isFlame(section.getBlockState(x & 15, y & 15, z & 15))) continue;
                                flames.add(x + 0.5);
                                flames.add(y + 0.5);
                                flames.add(z + 0.5);
                                flames.add(0.5);
                                if (flames.size() >= 4 * REACH_FLAMES) break scan;
                            }
                        }
                    }
                }
            }
        }
        for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, box, ShipFire::burningBody)) {
            if (flames.size() >= 4 * (REACH_FLAMES + 8)) break;
            AABB body = e.getBoundingBox();
            flames.add(body.getCenter().x);
            flames.add(body.getCenter().y);
            flames.add(body.getCenter().z);
            flames.add(0.5 * Math.max(body.getXsize(), Math.max(body.getYsize(), body.getZsize())));
        }
        if (flames.isEmpty()) return false;
        double best = Double.MAX_VALUE;
        Vector3d c = new Vector3d();
        for (int k = 0; k < flames.size(); k += 4) {
            c.set(flames.getDouble(k), flames.getDouble(k + 1), flames.getDouble(k + 2));
            toShip.transformPosition(c);
            double half = 0.5 + flames.getDouble(k + 3) / scale; // the ship block's half and the flame's, in the ship's blocks
            for (int i = 0; i < cells.size(); i++) {
                long packed = cells.getLong(i);
                double gx = Math.abs(BlockPos.getX(packed) + 0.5 - c.x) - half;
                double gy = Math.abs(BlockPos.getY(packed) + 0.5 - c.y) - half;
                double gz = Math.abs(BlockPos.getZ(packed) + 0.5 - c.z) - half;
                double gap = Math.max(0.0, Math.max(gx, Math.max(gy, gz))) * scale;
                if (gap < best) {
                    best = gap;
                    where[0] = packed;
                }
            }
        }
        return best <= reach + REACH_MARGIN;
    }

    /** How fast a burning part grows from a block (blocks a tick): half a block a second, and its ignite odds over 20. */
    static float growth(BlockState at) {
        return (float) ((0.5 + igniteOdds(at) / 20.0) / 20.0);
    }

    /** A new burning part at a block, unless the block is in one already or the ship has {@link #MAX_SEEDS}. */
    private static void addSeed(Fire f, long packed, float rate) {
        if (f.whole) return;
        for (Seed seed : f.seeds) {
            if (seed.within(packed, 1.5F)) return;
        }
        if (f.seeds.size() >= MAX_SEEDS) return;
        f.seeds.add(new Seed(packed, SEED_RADIUS, rate));
    }

    /** The share of {@code cells} inside the fire's burning parts. */
    private static float share(Fire f, LongArrayList cells) {
        if (f.whole) return 1.0F;
        if (cells.isEmpty()) return 0.0F;
        int in = 0;
        for (int i = 0; i < cells.size(); i++) {
            if (f.burns(cells.getLong(i))) in++;
        }
        return in / (float) cells.size();
    }

    /**
     * Whatever lives and stands on or touches the ship's burning part is set alight and hurt, as by a fire block
     * (vanilla's {@code BaseFireBlock.entityInside}: eight seconds of fire, one point of fire damage).
     */
    private static void burnEntities(ServerLevel level, ShipRef ref, Fire f, LongArrayList cells, Matrix4d toWorld, double scale) {
        AABB box = ref.worldAabb();
        if (box == null || cells.isEmpty()) return;
        List<LivingEntity> near = level.getEntitiesOfClass(LivingEntity.class, box.inflate(0.75),
                e -> e.isAlive() && !e.isSpectator());
        if (near.isEmpty()) return;
        Matrix4d toShip = ref.worldToShip(ShipRef.Pose.TICK);
        if (toShip == null) return;
        double reach = 0.5 * scale + 0.2; // from a burning block's centre to the body's box: on it, or against its side
        Vector3d c = new Vector3d(), p = new Vector3d();
        for (LivingEntity e : near) {
            AABB body = e.getBoundingBox();
            c.set((body.minX + body.maxX) * 0.5, (body.minY + body.maxY) * 0.5, (body.minZ + body.maxZ) * 0.5);
            toShip.transformPosition(c);
            // in the ship's frame the body is within this of its centre (its box's half diagonal) plus a block
            double r = 0.5 * Math.sqrt(2.0 * body.getXsize() * body.getXsize() + body.getYsize() * body.getYsize()) / scale + 1.0;
            boolean touched = false;
            for (int i = 0; i < cells.size() && !touched; i++) {
                long packed = cells.getLong(i);
                double dx = BlockPos.getX(packed) + 0.5 - c.x, dy = BlockPos.getY(packed) + 0.5 - c.y, dz = BlockPos.getZ(packed) + 0.5 - c.z;
                if (dx * dx + dy * dy + dz * dz > r * r || !f.burns(packed)) continue;
                p.set(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
                toWorld.transformPosition(p);
                double ox = Math.max(0.0, Math.max(body.minX - p.x, p.x - body.maxX));
                double oy = Math.max(0.0, Math.max(body.minY - p.y, p.y - body.maxY));
                double oz = Math.max(0.0, Math.max(body.minZ - p.z, p.z - body.maxZ));
                touched = ox * ox + oy * oy + oz * oz <= reach * reach;
            }
            if (!touched) continue;
            // a player fire can't hurt (creative): vanilla keeps its fire at one tick, so it ran out between two of these
            // looks and the player was set alight again every EVERY ticks, and Lively Lighting's flame sound and
            // particles played each time (the owner, 2026-10-12); nothing burns it, as nothing hurts it
            if (e instanceof net.minecraft.world.entity.player.Player player && player.getAbilities().invulnerable) continue;
            if (!e.fireImmune()) {
                e.setRemainingFireTicks(e.getRemainingFireTicks() + 1);
                if (e.getRemainingFireTicks() < 8 * 20) e.setSecondsOnFire(8);
            }
            e.hurt(level.damageSources().inFire(), 1.0F);
            burned++;
        }
    }

    /**
     * A burning ship lights the burnable liquids (Flow Fun!'s fuels, {@link LiquidFire}) its burning blocks are in or
     * beside, as a burning entity lights the pool it falls into: the world cell of each burning block's centre and
     * that cell's six neighbours, once the world sections round its box hold such a liquid (their palettes); a few
     * tries a look, and the pool's own fire spreads from there.
     */
    private static void lightLiquids(ServerLevel level, ShipRef ref, Fire f, LongArrayList cells, Matrix4d toWorld) {
        if (cells.isEmpty() || !near(level, ref, LiquidFire::isUnlit)) return;
        Vector3d p = new Vector3d();
        LongOpenHashSet seen = new LongOpenHashSet();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos(), at = new BlockPos.MutableBlockPos();
        int tries = 0;
        for (int i = 0; i < cells.size(); i++) {
            long packed = cells.getLong(i);
            if (!f.burns(packed)) continue;
            p.set(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
            toWorld.transformPosition(p);
            cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            for (int k = 0; k < 7; k++) {
                if (k == 0) at.set(cell);
                else at.setWithOffset(cell, Direction.from3DDataValue(k - 1));
                if (!seen.add(at.asLong())) continue;
                BlockState state = loaded(level, at);
                if (state == null || !LiquidFire.isUnlit(state) || !MatchPolicies.mayAlter(level, at, null)) continue;
                if (LiquidFire.ignite(level, at.immutable())) {
                    litLiquids++;
                    return;
                }
                if (++tries >= 8) return;
            }
        }
    }

    /**
     * 0: touches nothing; 1: a fire block or a burning liquid; 2: lava. {@code where[0]}: the ship block that touches it.
     * A block touches what its cube reaches into (its corners, a little in from its faces) and, since 0.1.36, what lies
     * against one of its faces (the centre of each face, a little out): a plank beside a fire, as a world plank beside
     * one catches.
     */
    private static int touching(ServerLevel level, LongArrayList cells, Matrix4d toWorld, long[] where) {
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        double in = 0.45; // the cube's corners, a little in from its faces
        double out = 0.55; // the faces' centres, a little out
        int found = 0;
        for (int i = 0; i < cells.size(); i++) {
            long packed = cells.getLong(i);
            int x = BlockPos.getX(packed), y = BlockPos.getY(packed), z = BlockPos.getZ(packed);
            for (int corner = 0; corner < 14; corner++) {
                if (corner < 8) {
                    p.set(x + 0.5 + ((corner & 1) == 0 ? -in : in), y + 0.5 + ((corner & 2) == 0 ? -in : in),
                            z + 0.5 + ((corner & 4) == 0 ? -in : in));
                } else {
                    Direction d = Direction.from3DDataValue(corner - 8);
                    p.set(x + 0.5 + d.getStepX() * out, y + 0.5 + d.getStepY() * out, z + 0.5 + d.getStepZ() * out);
                }
                toWorld.transformPosition(p);
                cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
                BlockState state = loaded(level, cell);
                if (state == null) continue;
                if (state.getFluidState().is(FluidTags.LAVA)) {
                    where[0] = packed;
                    return 2;
                }
                if (found == 0 && (state.getBlock() instanceof BaseFireBlock || LiquidFire.isBurning(state))) {
                    found = 1;
                    where[0] = packed;
                }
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

    /** Sets fire in an empty cell beside some of the ship's flammable blocks in its burning part. */
    private static void spread(ServerLevel level, Hull hull, Fire f, RandomSource random) {
        if (hull.flammable.isEmpty()) return;
        int attempts = Math.round((1 + Math.min(7, hull.flammableTotal / 100)) * f.boost);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int a = 0; a < attempts; a++) {
            // a block of the burning part: a few picks, as the part may be a small corner of a big ship
            long packed = 0L;
            boolean inPart = false;
            for (int pick = 0; pick < 8 && !inPart; pick++) {
                packed = hull.flammable.getLong(random.nextInt(hull.flammable.size()));
                inPart = f.burns(packed);
            }
            if (!inPart) continue;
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

    /**
     * The ship's own fire blocks, once a second (0.1.36; between, what the last look found): those whose cells are under
     * water go out, and the first beside a flammable block of the ship gives that block (shipyard, packed), the place the
     * ship touches fire; {@link #NONE} for none. A ship with no fire block costs a palette look per section.
     */
    private static long ownFire(ServerLevel level, ShipRef ref, long now) {
        Long2LongOpenHashMap cache = OWN_FIRE.computeIfAbsent(level, l -> {
            Long2LongOpenHashMap m = new Long2LongOpenHashMap();
            m.defaultReturnValue(NONE);
            return m;
        });
        if (now % 20 != 0) return cache.get(ref.id());
        Matrix4d toWorld = ref.shipToWorld(ShipRef.Pose.TICK);
        LongArrayList out = new LongArrayList();
        long[] found = {NONE};
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        ref.forEachBlock(s -> s.getBlock() instanceof BaseFireBlock, (pos, state) -> {
            if (toWorld != null) {
                p.set(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                toWorld.transformPosition(p);
                cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
                BlockState world = loaded(level, cell);
                if (world != null && world.getFluidState().is(FluidTags.WATER)) {
                    out.add(pos.asLong());
                    return;
                }
            }
            if (found[0] != NONE) return;
            for (Direction d : Direction.values()) {
                n.setWithOffset(pos, d);
                BlockState beside = loaded(level, n);
                if (beside != null && (flags(beside) & FLAMMABLE) != 0) {
                    found[0] = n.asLong();
                    return;
                }
            }
        });
        for (int i = 0; i < out.size(); i++) {
            BlockPos pos = BlockPos.of(out.getLong(i));
            level.removeBlock(pos, false);
            level.levelEvent(null, LevelEvent.SOUND_EXTINGUISH_FIRE, pos, 0);
        }
        if (found[0] == NONE) cache.remove(ref.id());
        else cache.put(ref.id(), found[0]);
        return found[0];
    }

    /** Sets a fire block in an empty cell beside the block at {@code block} (shipyard): above it first. */
    private static void setAlightBeside(ServerLevel level, BlockPos block) {
        for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN}) {
            BlockPos at = block.relative(d);
            BlockState here = loaded(level, at);
            if (here == null || !here.isAir()) continue;
            BlockState fire = BaseFireBlock.getState(level, at);
            if (!fire.canSurvive(level, at) || !MatchPolicies.mayAlter(level, at, null)) continue;
            level.setBlock(at, fire, 11);
            spread++;
            return;
        }
    }

    /**
     * A burning ship's fire reaches past it (0.1.36): from a few of its burning blocks (their centres in the world),
     * an empty world cell round each that has a flammable block beside it catches by vanilla's odds for fire's
     * neighbourhood (its ignite odds, 40 and the difficulty, over 30, in a hundred: planks about one in fifty a try,
     * wool one in thirty), never inside another ship's block; and another ship whose flammable blocks (any block, coated
     * in a fuel) come within {@link #SHIP_REACH} of the burning part counts as touching fire: as fast as from a fire
     * block when they touch, half as fast across a block of air.
     */
    private static void spreadOut(ServerLevel level, ShipRef ref, Fire f, Hull hull, Matrix4d toWorld, Data data,
                                  Long2ObjectOpenHashMap<Hull> hulls, long now) {
        LongArrayList burning = f.coat ? hull.surface : hull.flammable;
        if (burning.isEmpty()) return;
        RandomSource random = level.getRandom();
        DoubleArrayList hot = new DoubleArrayList();
        Vector3d p = new Vector3d();
        int stride = Math.max(1, burning.size() / 128);
        for (int i = random.nextInt(stride); i < burning.size(); i += stride) {
            long packed = burning.getLong(i);
            if (!f.burns(packed)) continue;
            p.set(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
            toWorld.transformPosition(p);
            hot.add(p.x);
            hot.add(p.y);
            hot.add(p.z);
        }
        if (hot.isEmpty()) return;
        spreadToWorld(level, hot, random);
        AABB box = ref.worldAabb();
        if (box == null) return;
        for (ShipRef other : Ships.intersecting(level, box.inflate(SHIP_REACH))) {
            if (other.id() == ref.id()) continue;
            if (other.position() != null && !MatchPolicies.fireMayTakeHold(level, BlockPos.containing(other.position()))) continue;
            Fire fo = data.fires.get(other.id());
            if (fo != null && fo.ticks > 0) continue;
            Hull h = hulls.get(other.id());
            if (h == null || now - h.builtAt >= HULL_TICKS) {
                h = Hull.of(other, now);
                hulls.put(other.id(), h);
            }
            Coating oc = Coatings.ofShip(level, other.id()).orElse(null);
            LongArrayList cells = oc != null && oc.flammable() ? h.surface : h.flammable;
            Matrix4d ow = other.shipToWorld(ShipRef.Pose.TICK);
            if (cells.isEmpty() || ow == null) continue;
            double best = Double.MAX_VALUE;
            long bestCell = 0L;
            int ostride = Math.max(1, cells.size() / 128);
            Vector3d q = new Vector3d();
            for (int j = 0; j < cells.size(); j += ostride) {
                long packed = cells.getLong(j);
                q.set(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
                ow.transformPosition(q);
                for (int k = 0; k < hot.size(); k += 3) {
                    double dx = q.x - hot.getDouble(k), dy = q.y - hot.getDouble(k + 1), dz = q.z - hot.getDouble(k + 2);
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 < best) {
                        best = d2;
                        bestCell = packed;
                    }
                }
            }
            if (best > SHIP_REACH * SHIP_REACH) continue;
            if (fo == null) {
                fo = new Fire();
                data.fires.put(other.id(), fo);
            }
            fo.lastContact = now;
            fo.contact += best <= 1.1 * 1.1 ? 2 * EVERY : EVERY;
            BlockState at = loaded(level, BlockPos.of(bestCell));
            if (at != null && fo.contact >= catchDelay(at, false, oc)) {
                catchAt(level, other.id(), fo, bestCell, FIRE_TICKS, oc, ow);
                shipToShip++;
            }
            data.setDirty();
        }
    }

    /**
     * Empty world cells round some of the burning blocks ({@code hot}: their centres, x y z) catch as round a fire block:
     * every cell from a block below to two above, in vanilla's odds for fire's neighbourhood scaled from its 30-40 tick
     * fire tick to this half-second look ({@value #WORLD_SPREAD_ODDS} instead of 100: a burning ship sets its
     * surroundings alight about as fast as a fire block does).
     */
    private static void spreadToWorld(ServerLevel level, DoubleArrayList hot, RandomSource random) {
        int blocks = hot.size() / 3;
        int tries = Math.min(WORLD_SPREAD_BLOCKS, blocks);
        int difficulty = level.getDifficulty().getId();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        for (int t = 0; t < tries; t++) {
            int k = random.nextInt(blocks) * 3;
            int cx = Mth.floor(hot.getDouble(k)), cy = Mth.floor(hot.getDouble(k + 1)), cz = Mth.floor(hot.getDouble(k + 2));
            for (int c = 0; c < 36; c++) {
                // round the block, a little more upward (fire climbs)
                cell.set(cx + c % 3 - 1, cy + c / 9 - 1, cz + c / 3 % 3 - 1);
                BlockState here = loaded(level, cell);
                if (here == null || !here.isAir()) continue;
                int odds = 0;
                for (Direction d : Direction.values()) {
                    n.setWithOffset(cell, d);
                    BlockState beside = loaded(level, n);
                    if (beside == null || beside.isAir()) continue;
                    try {
                        odds = Math.max(odds, beside.getFireSpreadSpeed(level, n, d.getOpposite()));
                    } catch (RuntimeException ignored) {
                        // a modded block that can't say
                    }
                }
                int bar = WORLD_SPREAD_ODDS + (cell.getY() - cy > 1 ? WORLD_SPREAD_ODDS : 0);
                if (odds <= 0 || random.nextInt(bar) > (odds + 40 + difficulty * 7) / 30) continue;
                if (level.isRainingAt(cell)) continue;
                BlockState fire = BaseFireBlock.getState(level, cell);
                if (!fire.canSurvive(level, cell) || !MatchPolicies.mayAlter(level, cell, null)
                        || !MatchPolicies.fireMayTakeHold(level, cell)) continue;
                if (Ships.touchesShipBlock(level, new AABB(cell).deflate(0.25))) continue; // a ship's block is there
                level.setBlock(cell, fire, 11);
                worldLit++;
            }
        }
    }

    /**
     * A ship carrying fuel (Flow Fun!'s gasoline in a tank) heats while fire or lava is against its hull (a face of one of
     * its solid surface blocks), lava twice as fast, or while it burns itself, and cools out of it; at
     * {@value #HEAT_TO_LIGHT_FUEL} ticks of heat its fuel lights ({@link LiquidFire#ignite}: a pool open to the air
     * catches, one sealed in bursts, by the liquid's own rules) and the heat starts again from half.
     */
    private static void heat(ServerLevel level, Hull hull, Matrix4d toWorld, @Nullable Fire f, boolean near, long now, long id) {
        Long2IntOpenHashMap heats = HEAT.computeIfAbsent(level, l -> new Long2IntOpenHashMap());
        int add = 0;
        if (near && !hull.surface.isEmpty()) {
            int t = againstHull(level, hull.surface, toWorld);
            add = t == 2 ? 2 * EVERY : t == 1 ? EVERY : 0;
        }
        if (f != null && f.ticks > 0) add = Math.max(add, EVERY);
        int h = heats.get(id);
        h = add > 0 ? h + add : Math.max(0, h - EVERY);
        if (h >= HEAT_TO_LIGHT_FUEL) {
            for (int i = 0; i < hull.fuel.size(); i++) {
                BlockPos at = BlockPos.of(hull.fuel.getLong(i));
                if (LiquidFire.ignite(level, at)) {
                    fuelHeated++;
                    break;
                }
            }
            h = HEAT_TO_LIGHT_FUEL / 2;
        }
        if (h <= 0) heats.remove(id);
        else heats.put(id, h);
    }

    /** 0: nothing hot against the hull; 1: fire or a burning liquid in a cell beside one of its blocks' faces; 2: lava. */
    private static int againstHull(ServerLevel level, LongArrayList surface, Matrix4d toWorld) {
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int found = 0;
        int stride = Math.max(1, surface.size() / 512);
        for (int i = 0; i < surface.size(); i += stride) {
            long packed = surface.getLong(i);
            for (Direction d : Direction.values()) {
                p.set(BlockPos.getX(packed) + 0.5 + d.getStepX() * 0.95, BlockPos.getY(packed) + 0.5 + d.getStepY() * 0.95,
                        BlockPos.getZ(packed) + 0.5 + d.getStepZ() * 0.95);
                toWorld.transformPosition(p);
                cell.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
                BlockState state = loaded(level, cell);
                if (state == null) continue;
                if (state.getFluidState().is(FluidTags.LAVA)) return 2;
                if (state.getBlock() instanceof BaseFireBlock || LiquidFire.isBurning(state)) found = 1;
            }
        }
        return found;
    }

    /** A burning ship lights the burnable liquid it carries where its fire has reached (fuel poured on its deck). */
    private static void lightOwnFuel(ServerLevel level, Fire f, Hull hull) {
        for (int i = 0; i < hull.fuel.size(); i++) {
            long packed = hull.fuel.getLong(i);
            if (!f.burns(packed)) continue;
            if (LiquidFire.ignite(level, BlockPos.of(packed))) {
                litLiquids++;
                return;
            }
        }
    }

    // ---- blocks ---------------------------------------------------------------------------------

    /**
     * Whether any world section round the ship's box (a block out) may hold a fire block, a burning liquid or lava:
     * their palettes only, so a ship far from fire costs a few lookups.
     */
    private static boolean fireOrLavaNear(ServerLevel level, ShipRef ref) {
        return near(level, ref, ShipFire::isFireOrLava);
    }

    /** Whether any world section round the ship's box (a block out) may hold a block state {@code test} accepts (palettes only). */
    private static boolean near(ServerLevel level, ShipRef ref, java.util.function.Predicate<BlockState> test) {
        return near(level, ref, test, 1.0);
    }

    /** Whether any world section round the ship's box grown by {@code grow} may hold a block state {@code test} accepts (palettes only). */
    private static boolean near(ServerLevel level, ShipRef ref, java.util.function.Predicate<BlockState> test, double grow) {
        AABB box = ref.worldAabb();
        if (box == null) return false;
        box = box.inflate(grow);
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
                    if (section.maybeHas(test)) return true;
                }
            }
        }
        return false;
    }

    private static boolean isFireOrLava(BlockState state) {
        return state.getBlock() instanceof BaseFireBlock || state.getFluidState().is(FluidTags.LAVA) || LiquidFire.isBurning(state);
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
            if (LiquidFire.isUnlit(state)) f |= FUEL;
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

    /** Vanilla's chance fire spreads to a block (its "ignite odds": planks 5, wool and leaves 30; 0 for blocks that don't burn). */
    public static int igniteOdds(BlockState state) {
        try {
            return state.getFireSpreadSpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * A ship's blocks (shipyard positions): its solid blocks, those of them on its surface (a side open to the outside:
     * only those can cover a world cell's fire), and its flammable blocks on its surface (only those can touch fire or
     * lava, and only beside those can fire be set), each sampled evenly to at most {@link #MAX_CELLS}.
     */
    private record Hull(LongArrayList solid, LongArrayList surface, LongArrayList flammable, int flammableTotal, LongArrayList fuel,
                        long builtAt) {
        static Hull of(ShipRef ref, long now) {
            LongOpenHashSet solids = new LongOpenHashSet();
            LongArrayList flammables = new LongArrayList();
            LongArrayList fuel = new LongArrayList();
            ref.forEachBlock(s -> flags(s) != 0, (pos, state) -> {
                byte f = flags(state);
                if ((f & SOLID) != 0) solids.add(pos.asLong());
                if ((f & FLAMMABLE) != 0) flammables.add(pos.asLong());
                if ((f & FUEL) != 0 && fuel.size() < MAX_FUEL) fuel.add(pos.asLong());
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
            return new Hull(solid, surface, flammable, flammables.size(), fuel, now);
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

    /** Sends the level's burning ships, with their burning parts, to its players when the set changes, and every second anyway. */
    private static void sync(ServerLevel level, Data data, long now) {
        LongOpenHashSet burning = new LongOpenHashSet();
        for (Long2ObjectMap.Entry<Fire> e : data.fires.long2ObjectEntrySet()) {
            if (e.getValue().ticks > 0) burning.add(e.getLongKey());
        }
        LongOpenHashSet last = SENT.get(level);
        boolean changed = last == null ? !burning.isEmpty() : !last.equals(burning);
        if (!changed && (burning.isEmpty() || now % 20 != 0)) return;
        SENT.put(level, burning);
        ShipFireNet.Burning message = message(data);
        for (ServerPlayer player : level.players()) ShipFireNet.send(player, message);
    }

    private static ShipFireNet.Burning message(Data data) {
        List<ShipFireNet.Ship> ships = new ArrayList<>();
        for (Long2ObjectMap.Entry<Fire> e : data.fires.long2ObjectEntrySet()) {
            Fire f = e.getValue();
            if (f.ticks <= 0) continue;
            long[] blocks = new long[f.seeds.size()];
            float[] radii = new float[blocks.length], rates = new float[blocks.length];
            for (int i = 0; i < blocks.length; i++) {
                Seed seed = f.seeds.get(i);
                blocks[i] = seed.block;
                radii[i] = seed.radius;
                rates[i] = seed.rate;
            }
            ships.add(new ShipFireNet.Ship(e.getLongKey(), f.whole, f.coat, blocks, radii, rates));
        }
        return new ShipFireNet.Burning(ships);
    }

    static void onPlayerChangedLevel(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        ShipFireNet.send(player, message(data(level)));
    }

    static void onLevelUnload(Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            HULLS.remove(level);
            SENT.remove(level);
            OWN_FIRE.remove(level);
            HEAT.remove(level);
        }
    }

    static void onServerStopped(ServerStoppedEvent event) {
        HULLS.clear();
        SENT.clear();
        FLAGS.clear();
        OWN_FIRE.clear();
        HEAT.clear();
        worldLit = 0;
        shipToShip = 0;
        fuelHeated = 0;
        smothered = 0;
        spread = 0;
        burned = 0;
        caught = 0;
        litLiquids = 0;
        reachCaught = 0;
    }

    // ---- saved ----------------------------------------------------------------------------------

    private static Data data(ServerLevel level) {
        return SavedDataUtil.get(level, "camafy_ship_fire", Data::load, Data::new);
    }

    /** One burning part of a ship: the block it started at (shipyard), its radius now and its growth a tick. */
    static final class Seed {
        final long block;
        float radius;
        final float rate;

        Seed(long block, float radius, float rate) {
            this.block = block;
            this.radius = radius;
            this.rate = rate;
        }

        /** Whether the block at {@code packed} is within the part's radius plus {@code margin}. */
        boolean within(long packed, float margin) {
            double dx = BlockPos.getX(packed) - BlockPos.getX(block), dy = BlockPos.getY(packed) - BlockPos.getY(block),
                    dz = BlockPos.getZ(packed) - BlockPos.getZ(block);
            double r = radius + margin;
            return dx * dx + dy * dy + dz * dz <= r * r;
        }
    }

    /** A ship's fire: catching (ticks 0, contact counted) or burning. */
    static final class Fire {
        /** Remaining fire ticks; 0 while it is only catching. */
        int ticks;
        /** Ticks of unbroken contact with fire or lava before it has caught. */
        int contact;
        long lastContact = Long.MIN_VALUE;
        /** The whole ship burns ({@link #ignite(ServerLevel, long, int)}, a fire saved by 0.1.28). */
        boolean whole;
        /** Its fuel coat burns: every solid surface block, flammable or not. */
        boolean coat;
        /** Growth and spread multiplier (a fuel's coat burns hotter). */
        float boost = 1.0F;
        /** The share of its flammable surface that burns, as of its last look. */
        float share;
        final List<Seed> seeds = new ArrayList<>();

        /** Whether the block at {@code packed} is in a burning part. */
        boolean burns(long packed) {
            if (whole) return true;
            for (Seed seed : seeds) {
                if (seed.within(packed, 0.0F)) return true;
            }
            return false;
        }
    }

    /** Each burning ship's fire, saved with the level. */
    static final class Data extends SavedData {
        final Long2ObjectOpenHashMap<Fire> fires = new Long2ObjectOpenHashMap<>();

        static Data load(CompoundTag tag) {
            Data d = new Data();
            ListTag list = tag.getList("ships", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                int t = e.getInt("ticks");
                if (t <= 0) continue;
                Fire f = new Fire();
                f.ticks = t;
                f.coat = e.getBoolean("coat");
                f.boost = e.contains("boost") ? e.getFloat("boost") : 1.0F;
                ListTag seeds = e.getList("parts", Tag.TAG_COMPOUND);
                for (int k = 0; k < seeds.size(); k++) {
                    CompoundTag part = seeds.getCompound(k);
                    f.seeds.add(new Seed(part.getLong("block"), part.getFloat("radius"), part.getFloat("rate")));
                }
                // 0.1.28 saved the time alone: such a ship burns all over, as it did
                f.whole = e.getBoolean("whole") || f.seeds.isEmpty();
                d.fires.put(e.getLong("id"), f);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Long2ObjectMap.Entry<Fire> e : fires.long2ObjectEntrySet()) {
                Fire f = e.getValue();
                if (f.ticks <= 0) continue;
                CompoundTag t = new CompoundTag();
                t.putLong("id", e.getLongKey());
                t.putInt("ticks", f.ticks);
                t.putBoolean("whole", f.whole);
                t.putBoolean("coat", f.coat);
                t.putFloat("boost", f.boost);
                ListTag seeds = new ListTag();
                for (Seed seed : f.seeds) {
                    CompoundTag part = new CompoundTag();
                    part.putLong("block", seed.block);
                    part.putFloat("radius", seed.radius);
                    part.putFloat("rate", seed.rate);
                    seeds.add(part);
                }
                t.put("parts", seeds);
                list.add(t);
            }
            tag.put("ships", list);
            return tag;
        }
    }
}
