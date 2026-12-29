package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.HashSet;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.regex.Pattern;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Valkyrien Skies world queries. Every method works (and answers as if there were no ships)
 * without VS, so callers never branch on whether it's installed.
 *
 * <p>Scope: loaded ships in the level's own dimension. Methods ending in {@code Any} also
 * include ships that aren't loaded (on a server, their saved data), for the rare caller that
 * must avoid every ship, loaded or not.
 */
public final class Ships {
    /** Receives a position without allocating. */
    @FunctionalInterface
    public interface PointConsumer {
        void accept(double x, double y, double z);
    }

    private Ships() {}

    /** Whether VS is installed and Camafy's ship support is working. */
    public static boolean available() {
        return VsSupport.ready(VsSupport.CORE) != null;
    }

    // ---- names -----------------------------------------------------------------------------

    /** VS's noun list (its {@code nounlist.txt}), read once; empty when it can't be found. */
    @Nullable
    private static volatile Set<String> generatedNouns;
    private static final Pattern HYPHENATED_WORDS = Pattern.compile("^[A-Za-z]+(-[A-Za-z]+){1,3}$");

    /**
     * Whether {@code slug} is a name Valkyrien Skies made up. VS names every new ship with three
     * random nouns from its list joined by hyphens ({@code delivery-doe-leg}); {@code /vs rename}
     * replaces that with whatever the player typed. Two to four hyphenated words all on VS's list
     * count as made up; should the list be unreadable (another VS build), any two to four hyphenated
     * words do. See {@link ShipRef#customName()}.
     */
    public static boolean isGeneratedName(@Nullable String slug) {
        if (slug == null || !HYPHENATED_WORDS.matcher(slug).matches()) return false;
        Set<String> nouns = nouns();
        if (nouns.isEmpty()) return true;
        for (String word : slug.split("-")) {
            if (!nouns.contains(word) && !nouns.contains(word.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    private static Set<String> nouns() {
        Set<String> nouns = generatedNouns;
        if (nouns != null) return nouns;
        nouns = new HashSet<>();
        // VS core's list sits at the root of its jar (its NounListNameGenerator reads it
        // the same way); the mod class loader serves every mod jar's resources
        ClassLoader loader = Ships.class.getClassLoader();
        try (InputStream in = loader != null ? loader.getResourceAsStream("nounlist.txt") : null) {
            if (in != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        line = line.trim();
                        if (!line.isEmpty()) nouns.add(line);
                    }
                }
            }
        } catch (IOException ignored) {
            nouns.clear();
        }
        generatedNouns = nouns;
        return nouns;
    }

    // ---- which ship ------------------------------------------------------------------------

    /**
     * The loaded ship whose shipyard holds this block position, or null for an ordinary world
     * position. Ship blocks, raycast hits on ships and entities mounted on ships (item frames)
     * all have shipyard positions.
     */
    @Nullable
    public static ShipRef managing(Level level, BlockPos pos) {
        return managing(level, pos.getX() >> 4, pos.getZ() >> 4, false);
    }

    /** As {@link #managing(Level, BlockPos)}, for a precise position. */
    @Nullable
    public static ShipRef managing(Level level, double x, double y, double z) {
        return managing(level, floor(x) >> 4, floor(z) >> 4, false);
    }

    /** The loaded ship an entity's own position lies in (entities living in a shipyard). */
    @Nullable
    public static ShipRef managing(Entity entity) {
        return managing(entity.level(), entity.getX(), entity.getY(), entity.getZ());
    }

    /** As {@link #managing(Level, BlockPos)} but also finds unloaded ships. */
    @Nullable
    public static ShipRef managingAny(Level level, BlockPos pos) {
        return managing(level, pos.getX() >> 4, pos.getZ() >> 4, true);
    }

    @Nullable
    public static ShipRef managingAny(Level level, double x, double y, double z) {
        return managing(level, floor(x) >> 4, floor(z) >> 4, true);
    }

    /**
     * Whether the position is in VS's shipyard, i.e. belongs to some ship (loaded or not). Cheap:
     * no ship is looked up.
     */
    public static boolean inShipyard(Level level, BlockPos pos) {
        return chunkInShipyard(level, pos.getX() >> 4, pos.getZ() >> 4);
    }

    public static boolean inShipyard(Level level, double x, double y, double z) {
        return chunkInShipyard(level, floor(x) >> 4, floor(z) >> 4);
    }

    public static boolean chunkInShipyard(Level level, int chunkX, int chunkZ) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return false;
        try {
            return b.chunkInShipyard(level, chunkX, chunkZ);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /** The loaded ship with this id in this level's dimension, or null. */
    @Nullable
    public static ShipRef byId(Level level, long id) {
        return byId(level, id, false);
    }

    /** As {@link #byId} but also finds the ship while it's unloaded. */
    @Nullable
    public static ShipRef byIdAny(Level level, long id) {
        return byId(level, id, true);
    }

    // ---- which ships -----------------------------------------------------------------------

    /** Loaded ships whose world bounds intersect the box. */
    public static List<ShipRef> intersecting(Level level, AABB worldBox) {
        return intersecting(level, worldBox, false);
    }

    /** Every ship (loaded or not) whose world bounds intersect the box. */
    public static List<ShipRef> intersectingAny(Level level, AABB worldBox) {
        return intersecting(level, worldBox, true);
    }

    /** Whether any loaded ship's world bounds intersect the box. Allocation-light. */
    public static boolean anyIntersecting(Level level, AABB worldBox) {
        return anyIntersecting(level, worldBox, false);
    }

    /**
     * Whether any ship at all, loaded or not, has world bounds intersecting the box: for
     * avoiding ships (placing structures, landing meteors) where an unloaded ship counts too.
     */
    public static boolean anyIntersectingAny(Level level, AABB worldBox) {
        return anyIntersecting(level, worldBox, true);
    }

    /** Calls {@code consumer} for every loaded ship in the level's dimension. */
    public static void forEachLoaded(Level level, Consumer<ShipRef> consumer) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(consumer, "consumer");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return;
        List<ShipRef> ships = new ArrayList<>();
        try {
            b.forEachLoaded(level, ships::add);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return;
        }
        // outside VS's iteration: the consumer may do anything, even create or delete ships
        ships.forEach(consumer);
    }

    /**
     * Ids of the loaded ships in the level's dimension (a fresh set). The right set to prune
     * per-ship caches against: it shrinks as ships unload.
     */
    public static LongSet loadedIds(Level level) {
        Objects.requireNonNull(level, "level");
        LongOpenHashSet ids = new LongOpenHashSet();
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return ids;
        try {
            b.forEachLoadedId(level, ids::add);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
        }
        return ids;
    }

    // ---- ships held together ---------------------------------------------------------------

    /**
     * The ships Valkyrien Skies' joints hold to {@code ship}, directly or through other ships: a rotor on a
     * Clockwork phys bearing and the ship it turns in, ships VMod welds or ropes together, Camafy's {@link ShipJoints},
     * and so on down a chain (A-B-C). Without {@code ship} itself and without the ground. Ships held together are
     * one machine: they shouldn't judge each other as crashes, clashes or bounces. Server side (a client has no
     * joints: empty there), cached for the server tick; unmodifiable.
     */
    public static LongSet connected(Level level, long ship) {
        Objects.requireNonNull(level, "level");
        if (ship == ShipRef.NO_ID || !(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET;
        }
        VsBackend b = VsSupport.ready(VsSupport.CONNECTIONS);
        if (b == null) return it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET;
        Connections cache;
        synchronized (CONNECTIONS) {
            cache = CONNECTIONS.computeIfAbsent(level, l -> new Connections());
        }
        long now = level.getGameTime();
        synchronized (cache) {
            if (cache.tick != now) {
                cache.byShip.clear();
                cache.tick = now;
            }
            LongSet known = cache.byShip.get(ship);
            if (known != null) return known;
        }
        long[] ids;
        try {
            ids = b.connectedShips(server, ship);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CONNECTIONS, t);
            return it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET;
        }
        LongSet found = ids == null || ids.length == 0 ? it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET
                : it.unimi.dsi.fastutil.longs.LongSets.unmodifiable(new LongOpenHashSet(ids));
        synchronized (cache) {
            if (cache.tick == now) cache.byShip.put(ship, found);
        }
        return found;
    }

    /** Whether Valkyrien Skies' joints hold ships {@code a} and {@code b} together, directly or through others (see {@link #connected}). */
    public static boolean joined(Level level, long a, long b) {
        if (a == b || a == ShipRef.NO_ID || b == ShipRef.NO_ID) return false;
        return connected(level, a).contains(b);
    }

    /** {@link #joined(Level, long, long)} for two ships of the same level; false if either has no level. */
    public static boolean joined(ShipRef a, ShipRef b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        Level level = a.level();
        return level != null && a.dimension().equals(b.dimension()) && joined(level, a.id(), b.id());
    }

    /** Per level: each ship's connected group, for the tick it was asked in. */
    private static final java.util.Map<Level, Connections> CONNECTIONS = new java.util.WeakHashMap<>();

    private static final class Connections {
        long tick = Long.MIN_VALUE;
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<LongSet> byShip = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    }

    // ---- ship-aware geometry ---------------------------------------------------------------

    /**
     * Calls {@code consumer} with the world box expressed in the ship space of each nearby
     * loaded ship (conservative bounds of the rotated box). Run a vanilla block query on each
     * to ask the same question of the ships as of the world. The world box itself is not
     * passed.
     */
    public static void forEachShipBoxNear(Level level, AABB worldBox, Consumer<AABB> consumer) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(worldBox, "worldBox");
        Objects.requireNonNull(consumer, "consumer");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return;
        List<AABB> boxes = new ArrayList<>(2);
        try {
            b.forEachShipBoxNear(level, worldBox, boxes::add);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return;
        }
        boxes.forEach(consumer);
    }

    /**
     * Calls {@code consumer} with the point expressed in the ship space of each loaded ship
     * whose bounds come within {@code radius} of it. The world point itself is not passed:
     * check ships first and the world after, or a ship flying over solid ground reads as the
     * ground.
     */
    public static void forEachShipPointNear(Level level, double x, double y, double z, double radius,
                                            PointConsumer consumer) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(consumer, "consumer");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return;
        DoubleArrayList points = new DoubleArrayList(6);
        try {
            b.forEachShipPointNear(level, x, y, z, radius, (px, py, pz) -> {
                points.add(px);
                points.add(py);
                points.add(pz);
            });
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return;
        }
        for (int i = 0; i + 2 < points.size(); i += 3) {
            consumer.accept(points.getDouble(i), points.getDouble(i + 1), points.getDouble(i + 2));
        }
    }

    /**
     * A position in world space: shipyard positions go through their (loaded) ship's transform,
     * anything else comes back unchanged.
     */
    public static Vec3 toWorld(Level level, Vec3 pos) {
        if (!inShipyard(level, pos.x, pos.y, pos.z)) return pos;
        ShipRef ship = managing(level, pos.x, pos.y, pos.z);
        Vec3 world = ship == null ? null : ship.toWorld(pos);
        return world == null ? pos : world;
    }

    /** A box in world space (conservative bounds if it lies in a shipyard), else unchanged. */
    public static AABB toWorld(Level level, AABB box) {
        Vec3 c = box.getCenter();
        if (!inShipyard(level, c.x, c.y, c.z)) return box;
        ShipRef ship = managing(level, c.x, c.y, c.z);
        AABB world = ship == null ? null : ship.shipBoxToWorld(box);
        return world == null ? box : world;
    }

    /**
     * Squared distance between two positions after taking any shipyard position to world space
     * (see {@link #toWorld(Level, Vec3)}), so a player next to a ship block measures as next to
     * it. For reach and range checks that may involve ship blocks.
     */
    public static double distanceSqr(Level level, Vec3 a, Vec3 b) {
        return toWorld(level, a).distanceToSqr(toWorld(level, b));
    }

    /**
     * A world box in the ship space of the ship managing {@code shipPos} (a ship block, e.g. a
     * raycast hit), or null when no loaded ship manages it. Conservative on rotated ships.
     */
    @Nullable
    public static AABB worldBoxToShip(Level level, BlockPos shipPos, AABB worldBox) {
        ShipRef ship = managing(level, shipPos);
        return ship == null ? null : ship.worldBoxToShip(worldBox);
    }

    /**
     * Every ship block (of every loaded ship near the box) whose collision shape overlaps the
     * world box, exactly; see {@link ShipRef#contacts}. Empty without VS.
     */
    public static List<ShipContact> contacts(Level level, AABB worldBox) {
        List<ShipRef> ships = intersecting(level, worldBox);
        if (ships.isEmpty()) return List.of();
        List<ShipContact> out = new ArrayList<>();
        for (ShipRef ship : ships) {
            out.addAll(ship.contacts(worldBox));
        }
        return out;
    }

    /** Whether any ship block's collision shape overlaps the world box (exact). */
    public static boolean touchesShipBlock(Level level, AABB worldBox) {
        if (!anyIntersecting(level, worldBox)) return false;
        for (ShipRef ship : intersecting(level, worldBox)) {
            if (ship.touchesBlock(worldBox)) return true;
        }
        return false;
    }

    // ---- raycasts ----------------------------------------------------------------------------

    /**
     * A block raycast that also hits ships. On a ship hit, {@code getLocation()} is in world
     * space while {@code getBlockPos()} and {@code getDirection()} stay in ship space (what block
     * lookups need); use {@link #hitNormal} for the face in world space. Plain
     * {@link Level#clip} without VS.
     */
    public static BlockHitResult clip(Level level, ClipContext context) {
        return clip(level, context, ShipRef.NO_ID);
    }

    /** As {@link #clip(Level, ClipContext)}, ignoring one ship (e.g. the one the ray starts on). */
    public static BlockHitResult clip(Level level, ClipContext context, long skipShipId) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(context, "context");
        VsBackend b = VsSupport.ready(VsSupport.EXTRAS);
        if (b != null) {
            try {
                return b.clip(level, context, skipShipId);
            } catch (Throwable t) {
                VsSupport.fail(VsSupport.EXTRAS, t);
            }
        }
        return level.clip(context);
    }

    /**
     * The world-space outward normal of a hit block face: rotated by the ship when the block
     * belongs to one, the plain face normal otherwise.
     */
    public static Vec3 hitNormal(Level level, BlockHitResult hit) {
        Vec3 onShip = shipHitNormal(level, hit);
        if (onShip != null) return onShip;
        Direction d = hit.getDirection();
        return new Vec3(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    /** As {@link #hitNormal}, but null when the hit block isn't on a (loaded) ship. */
    @Nullable
    public static Vec3 shipHitNormal(Level level, BlockHitResult hit) {
        if (hit.getType() != HitResult.Type.BLOCK || !inShipyard(level, hit.getBlockPos())) return null;
        ShipRef ship = managing(level, hit.getBlockPos());
        return ship == null ? null : ship.faceNormal(hit.getDirection());
    }

    /**
     * Runs {@code what} while the player stands and looks as seen from the ship that has the block at {@code pos}, as VS does
     * for a block item: code that turns a block by its player's look then has it the right way round on a turned ship. For a
     * block of the world it just runs.
     *
     * @since 0.1.170
     */
    public static <T> T inShipFrame(Player player, BlockPos pos, Supplier<T> what) {
        VsBackend b = inShipyard(player.level(), pos) ? VsSupport.ready(VsSupport.EXTRAS) : null;
        return b == null ? what.get() : b.inShipFrame(player, pos, what);
    }

    // ---- physics data ------------------------------------------------------------------------

    /**
     * The mass VS gives a block state, in kg (what the block adds to a ship). Empty without VS
     * or before VS has built its block table. The weight system plugs into this.
     */
    public static OptionalDouble blockMassKg(BlockState state) {
        Objects.requireNonNull(state, "state");
        VsBackend b = VsSupport.ready(VsSupport.EXTRAS);
        if (b == null) return OptionalDouble.empty();
        try {
            return b.blockMassKg(state);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.EXTRAS, t);
            return OptionalDouble.empty();
        }
    }

    /**
     * The gravity VS's physics world applies to ships in this level's dimension, m/s² along
     * world axes: VS's per-dimension parameters (or its default of (0, -10, 0)), and zero in VS
     * Genesis's space dimensions, which Genesis zeroes on the physics world directly (since
     * 0.1.7; before, this read VS's table, which still says -10 there). Since 0.1.8 VS's table
     * holds Ad Astra's gravity for its orbits (0) and planets (the Moon (0, -1.654, 0)), which
     * Camafy gives VS when the server starts (see {@code ShipGravitySync}). Null without VS. Other
     * mods may still change it per dimension (VLib) or per ship (VMod): {@link #shipGravity}
     * and {@link ShipRef#gravity} include those.
     */
    @Nullable
    public static Vec3 dimensionGravity(Level level) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.EXTRAS);
        if (b == null) return null;
        try {
            return b.dimensionGravity(level);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.EXTRAS, t);
            return null;
        }
    }

    /**
     * The gravity a ship without gravity of its own feels in this dimension, m/s² along world
     * axes: {@link #dimensionGravity} plus VLib's per-dimension correction. Zero in VS Genesis's
     * space. Null without VS. For one ship (VMod gives ships their own), use
     * {@link ShipRef#gravity}.
     *
     * @since 0.1.7
     */
    @Nullable
    public static Vec3 shipGravity(Level level) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.EXTRAS);
        if (b == null) return null;
        try {
            return b.shipGravity(level);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.EXTRAS, t);
            return null;
        }
    }

    // ---- internals -----------------------------------------------------------------------------

    @Nullable
    private static ShipRef managing(Level level, int chunkX, int chunkZ, boolean includeUnloaded) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return null;
        try {
            return b.managing(level, chunkX, chunkZ, includeUnloaded);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    @Nullable
    private static ShipRef byId(Level level, long id, boolean includeUnloaded) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return null;
        try {
            return b.byId(level, id, includeUnloaded);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    private static List<ShipRef> intersecting(Level level, AABB worldBox, boolean includeUnloaded) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(worldBox, "worldBox");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return List.of();
        List<ShipRef> out = new ArrayList<>(2);
        try {
            b.intersecting(level, worldBox, includeUnloaded, out::add);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return List.of();
        }
        return out;
    }

    private static boolean anyIntersecting(Level level, AABB worldBox, boolean includeUnloaded) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(worldBox, "worldBox");
        VsBackend b = VsSupport.ready(VsSupport.CORE);
        if (b == null) return false;
        try {
            return b.anyIntersecting(level, worldBox, includeUnloaded);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
