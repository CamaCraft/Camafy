package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.util.math.Units;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * One Valkyrien Skies ship, by id. Safe to keep: it holds only the id and a weak reference to
 * its level, and looks the live ship up again on every call, so it never answers from a ship
 * that has since unloaded or been deleted, and never keeps a world alive.
 *
 * <p>When the ship can't be found (unloaded, deleted, VS absent or switched off) object-valued
 * methods return null, in-place transforms return false and leave the vector alone,
 * {@link #scale()} returns 1, other numbers NaN, counts 0 and lists empty. Use it from the
 * level's own thread; hand {@link #snapshot()}s to other threads.
 *
 * <p>Get one from {@link Ships} (or {@link #of} for an id you saved).
 */
public final class ShipRef {
    /** "No ship", for APIs that deal in raw ids. VS never hands out this id. */
    public static final long NO_ID = Long.MIN_VALUE;

    /** Which of a ship's transforms to use. */
    public enum Pose {
        /** This game tick's pose: what physics, collisions and entity dragging use. */
        TICK,
        /** Last game tick's pose. */
        PREV_TICK,
        /**
         * Client: the pose interpolated for the frame being drawn (use it for rendering, or the
         * drawing lags or leads the ship). Server: the same as {@link #TICK}.
         */
        RENDER
    }

    /** Receives a chunk position without boxing. */
    @FunctionalInterface
    public interface ChunkConsumer {
        void accept(int chunkX, int chunkZ);
    }

    /**
     * Receives one block of a ship. {@code pos} is a reused cursor in ship space: call
     * {@link BlockPos#immutable()} to keep it.
     */
    @FunctionalInterface
    public interface BlockVisitor {
        void visit(BlockPos pos, BlockState state);
    }

    /** More cells than this in a contact probe means a nonsensical box; it is not scanned. */
    private static final int MAX_CONTACT_CELLS = 65_536;
    /** Depths below the feet {@link #isUnderfoot} probes (steps, slabs, a gap). */
    private static final double[] UNDERFOOT_DEPTHS = {0.1, 0.65, 1.2};
    /** Cells under the middle of a body {@link #isInside} looks for the ship's blocks in (a jump, a step down into a hold). */
    private static final int INSIDE_DEPTH = 4;

    private final long id;
    private final WeakReference<Level> level;
    private final ResourceKey<Level> dimension;
    private final boolean clientSide;
    private final boolean includeUnloaded;

    private ShipRef(Level level, long id, boolean includeUnloaded) {
        this.id = id;
        this.level = new WeakReference<>(level);
        this.dimension = level.dimension();
        this.clientSide = level.isClientSide();
        this.includeUnloaded = includeUnloaded;
    }

    /**
     * Ship {@code id} in {@code level}, looked up among its loaded ships on each call. Nothing is
     * checked here: use it to rebuild a ref from an id you stored, then {@link #exists()}.
     */
    public static ShipRef of(Level level, long id) {
        return new ShipRef(Objects.requireNonNull(level, "level"), id, false);
    }

    /**
     * As {@link #of}, but the ship may also resolve while unloaded (on a server that is its saved
     * data: transform, bounds, mass). Only for callers that really mean every ship.
     */
    public static ShipRef ofAny(Level level, long id) {
        return new ShipRef(Objects.requireNonNull(level, "level"), id, true);
    }

    public long id() {
        return id;
    }

    /** The level, or null once it has been unloaded. */
    @Nullable
    public Level level() {
        return level.get();
    }

    public ResourceKey<Level> dimension() {
        return dimension;
    }

    /** Whether this ref also resolves unloaded ships (see {@link #ofAny}). */
    public boolean includesUnloaded() {
        return includeUnloaded;
    }

    /**
     * The ships Valkyrien Skies' joints hold to this one, directly or through others (a phys-bearing rotor and the
     * ship it turns in, welded or roped ships, Camafy's joints): see {@link Ships#connected}. Empty on a client.
     */
    public it.unimi.dsi.fastutil.longs.LongSet connectedShips() {
        Level l = level.get();
        return l == null ? it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET : Ships.connected(l, id);
    }

    /** Whether Valkyrien Skies' joints hold this ship and {@code other} together (see {@link Ships#joined(ShipRef, ShipRef)}). */
    public boolean joinedTo(ShipRef other) {
        return Ships.joined(this, other);
    }

    // ---- existence ---------------------------------------------------------------------------

    /** Whether the ship can be found right now (in this ref's scope). */
    public boolean exists() {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.exists(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /** Whether the ship is loaded (always true for an existing ship on the client). */
    public boolean isLoaded() {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.isLoaded(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /** Whether this is a client-side ship (the only kind with a {@link Pose#RENDER} pose). */
    public boolean isClientShip() {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.isClientShip(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    // ---- points and directions ---------------------------------------------------------------

    /** A ship-space position in world space (this tick's pose). */
    @Nullable
    public Vec3 toWorld(Vec3 shipPos) {
        return apply(shipPos, Pose.TICK, VsBackend.POS_TO_WORLD);
    }

    @Nullable
    public Vec3 toWorld(Vec3 shipPos, Pose pose) {
        return apply(shipPos, pose, VsBackend.POS_TO_WORLD);
    }

    /** A world position in ship space (this tick's pose). */
    @Nullable
    public Vec3 toShip(Vec3 worldPos) {
        return apply(worldPos, Pose.TICK, VsBackend.POS_TO_SHIP);
    }

    @Nullable
    public Vec3 toShip(Vec3 worldPos, Pose pose) {
        return apply(worldPos, pose, VsBackend.POS_TO_SHIP);
    }

    /** In place, allocation-free: ship space to world. False (untouched) if unresolved. */
    public boolean toWorld(Vector3d inOut) {
        return applyInPlace(inOut, Pose.TICK, VsBackend.POS_TO_WORLD);
    }

    public boolean toWorld(Vector3d inOut, Pose pose) {
        return applyInPlace(inOut, pose, VsBackend.POS_TO_WORLD);
    }

    /** In place, allocation-free: world to ship space. False (untouched) if unresolved. */
    public boolean toShip(Vector3d inOut) {
        return applyInPlace(inOut, Pose.TICK, VsBackend.POS_TO_SHIP);
    }

    public boolean toShip(Vector3d inOut, Pose pose) {
        return applyInPlace(inOut, pose, VsBackend.POS_TO_SHIP);
    }

    /**
     * A ship-space direction in world space, rotation only (no scaling), so unit vectors stay
     * unit. Use it for hit faces, normals and headings; ship raycast hits report their face in
     * ship space.
     */
    @Nullable
    public Vec3 dirToWorld(Vec3 shipDir) {
        return apply(shipDir, Pose.TICK, VsBackend.DIR_TO_WORLD);
    }

    /** A world direction in ship space, rotation only. */
    @Nullable
    public Vec3 dirToShip(Vec3 worldDir) {
        return apply(worldDir, Pose.TICK, VsBackend.DIR_TO_SHIP);
    }

    public boolean dirToWorld(Vector3d inOut) {
        return applyInPlace(inOut, Pose.TICK, VsBackend.DIR_TO_WORLD);
    }

    public boolean dirToShip(Vector3d inOut) {
        return applyInPlace(inOut, Pose.TICK, VsBackend.DIR_TO_SHIP);
    }

    /**
     * A ship-space offset in world space: rotated <em>and scaled</em>, for lengths and
     * displacements on a scaled ship (a one-block step on a 1/16 ship is 1/16 of a block).
     */
    @Nullable
    public Vec3 vectorToWorld(Vec3 shipVector) {
        return apply(shipVector, Pose.TICK, VsBackend.VEC_TO_WORLD);
    }

    /** A world offset in ship space, rotated and scaled. */
    @Nullable
    public Vec3 vectorToShip(Vec3 worldVector) {
        return apply(worldVector, Pose.TICK, VsBackend.VEC_TO_SHIP);
    }

    /** The world-space outward normal (unit) of a ship-space block face. */
    @Nullable
    public Vec3 faceNormal(Direction shipFace) {
        Objects.requireNonNull(shipFace, "shipFace");
        Vec3 n = apply(new Vec3(shipFace.getStepX(), shipFace.getStepY(), shipFace.getStepZ()), Pose.TICK,
                VsBackend.DIR_TO_WORLD);
        return n == null ? null : n.normalize();
    }

    /**
     * The ship's six axes in world space, in the order -X, +X, -Y, +Y, -Z, +Z. Every flat face on
     * a ship points along one of them, so surface searches must pick from these rather than the
     * world's axes. Empty when unresolved.
     */
    public List<Vec3> worldAxes() {
        Quaterniond rotation = rotation(Pose.TICK);
        if (rotation == null) return List.of();
        List<Vec3> axes = new ArrayList<>(6);
        Vector3d v = new Vector3d();
        for (int i = 0; i < 6; i++) {
            int axis = i / 2;
            double sign = (i % 2 == 0) ? -1.0 : 1.0;
            v.set(axis == 0 ? sign : 0.0, axis == 1 ? sign : 0.0, axis == 2 ? sign : 0.0);
            rotation.transform(v).normalize();
            axes.add(new Vec3(v.x, v.y, v.z));
        }
        return axes;
    }

    /** Heading of the ship's +Z axis in world yaw degrees (Minecraft's convention). NaN if unresolved. */
    public double headingDegrees() {
        Vector3d forward = new Vector3d(0.0, 0.0, 1.0);
        if (!dirToWorld(forward)) return Double.NaN;
        return Math.toDegrees(Math.atan2(-forward.x, forward.z));
    }

    /**
     * VS's conversion of a yaw measured in the ship's axes (radians, as VS stores it in an
     * entity's lerp state) to a world yaw in degrees. NaN if unresolved.
     */
    public double yawToWorld(double shipYawRadians) {
        VsBackend b = backend();
        if (b == null) return Double.NaN;
        try {
            return b.yawToWorld(this, shipYawRadians);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return Double.NaN;
        }
    }

    /**
     * Where a world point from last tick is now, had it been glued to the ship. Mapping last
     * tick's geometry through this puts it in the ship's current frame, so relative motion
     * between the two shows up.
     */
    @Nullable
    public Vec3 prevTickToCurrent(Vec3 prevWorldPos) {
        Vec3 local = toShip(prevWorldPos, Pose.PREV_TICK);
        return local == null ? null : toWorld(local, Pose.TICK);
    }

    /** Where a world point glued to the ship was last tick. */
    @Nullable
    public Vec3 currentToPrevTick(Vec3 worldPos) {
        Vec3 local = toShip(worldPos, Pose.TICK);
        return local == null ? null : toWorld(local, Pose.PREV_TICK);
    }

    // ---- transforms --------------------------------------------------------------------------

    /** Ship-to-world rotation (a copy). */
    @Nullable
    public Quaterniond rotation() {
        return rotation(Pose.TICK);
    }

    @Nullable
    public Quaterniond rotation(Pose pose) {
        Objects.requireNonNull(pose, "pose");
        VsBackend b = backend();
        if (b == null) return null;
        Quaterniond out = new Quaterniond();
        try {
            return b.rotation(this, pose, out) ? out : null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    /**
     * The full ship-to-world matrix (a copy). For rendering, compose it in doubles with the
     * camera translation before converting to floats: shipyard coordinates are far too large
     * for a float.
     */
    @Nullable
    public Matrix4d shipToWorld(Pose pose) {
        return matrix(pose, true);
    }

    /** The full world-to-ship matrix (a copy). */
    @Nullable
    public Matrix4d worldToShip(Pose pose) {
        return matrix(pose, false);
    }

    /** Uniform ship-to-world scale: 1 for ordinary ships, e.g. 1/16 for a miniaturised one. */
    public double scale() {
        return scale(Pose.TICK);
    }

    public double scale(Pose pose) {
        Objects.requireNonNull(pose, "pose");
        VsBackend b = backend();
        if (b == null) return 1.0;
        try {
            double s = b.scale(this, pose);
            return Double.isFinite(s) ? s : 1.0;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return 1.0;
        }
    }

    /** Centre of mass in world space. */
    @Nullable
    public Vec3 position() {
        VsBackend b = backend();
        if (b == null) return null;
        Vector3d out = new Vector3d();
        try {
            return b.position(this, Pose.TICK, out) ? new Vec3(out.x, out.y, out.z) : null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    // ---- boxes -------------------------------------------------------------------------------

    /** The ship's bounds in world space. */
    @Nullable
    public AABB worldAabb() {
        VsBackend b = backend();
        if (b == null) return null;
        try {
            return b.worldBounds(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    /**
     * The ship's blocks in ship space, <em>inclusive</em> on both ends (VS's own box has an
     * exclusive maximum; this is already corrected). Null when the ship has no blocks.
     */
    @Nullable
    public BoundingBox shipyardBlocks() {
        VsBackend b = backend();
        if (b == null) return null;
        try {
            return b.shipyardBlocks(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    /**
     * A world box in ship space: the axis-aligned bounds of its eight transformed corners, so
     * exact for an unrotated ship and conservative for a rotated one. Test ship blocks against
     * this, never against the world box.
     */
    @Nullable
    public AABB worldBoxToShip(AABB worldBox) {
        Matrix4d m = matrix(Pose.TICK, false);
        return m == null ? null : transformBox(m, worldBox);
    }

    /** A ship-space box in world space (conservative bounds, like {@link #worldBoxToShip}). */
    @Nullable
    public AABB shipBoxToWorld(AABB shipBox) {
        Matrix4d m = matrix(Pose.TICK, true);
        return m == null ? null : transformBox(m, shipBox);
    }

    /**
     * Every ship block whose collision shape overlaps a world box, with the face the box meets
     * it through. Exact: the box becomes an oriented box in ship space and is tested with the
     * separating-axis theorem, so a rotated ship neither misses touching blocks nor reports
     * phantom ones. The face is the axis the box penetrates least, i.e. the one it came in
     * through; mere surface contact doesn't count.
     */
    public List<ShipContact> contacts(AABB worldBox) {
        List<ShipContact> out = new ArrayList<>();
        scanContacts(worldBox, out, false, null);
        return out;
    }

    /** Whether any ship block's collision shape overlaps the world box (see {@link #contacts}). */
    public boolean touchesBlock(AABB worldBox) {
        return scanContacts(worldBox, null, true, null);
    }

    /**
     * {@link #contacts(AABB)} with the ship posed by {@code worldToShip} (a world-to-ship transform: one of
     * {@link #worldToShip}'s, or one in between two of its poses) instead of this tick's pose. Just as exact: the
     * world box goes into ship space as an oriented box. The normals are in the world as that pose has them.
     *
     * @since 0.1.13
     */
    public List<ShipContact> contacts(AABB worldBox, org.joml.Matrix4dc worldToShip) {
        Objects.requireNonNull(worldToShip, "worldToShip");
        List<ShipContact> out = new ArrayList<>();
        scanContacts(worldBox, out, false, worldToShip);
        return out;
    }

    /**
     * {@link #touchesBlock(AABB)} with the ship posed by {@code worldToShip} (see {@link #contacts(AABB, org.joml.Matrix4dc)}):
     * whether a box meets the hull where the ship was at some moment between two ticks, without widening the box to
     * axis-aligned bounds of it turned (which on a fast rotor made a near miss by a fifth of a block a hit).
     *
     * @since 0.1.13
     */
    public boolean touchesBlock(AABB worldBox, org.joml.Matrix4dc worldToShip) {
        Objects.requireNonNull(worldToShip, "worldToShip");
        return scanContacts(worldBox, null, true, worldToShip);
    }

    /**
     * Whether this ship has a block right under the entity's feet: the centre and four inset
     * corners of its box are probed a little, half a block and a block and a bit below the feet
     * (steps and slabs), each in ship space.
     */
    public boolean isUnderfoot(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        Level lvl = level();
        if (lvl == null) return false;
        BoundingBox blocks = shipyardBlocks();
        Matrix4d worldToShip = blocks == null ? null : matrix(Pose.TICK, false);
        if (worldToShip == null) return false;
        AABB bb = entity.getBoundingBox();
        double inset = 0.05;
        double[] xs = {(bb.minX + bb.maxX) * 0.5, bb.minX + inset, bb.minX + inset, bb.maxX - inset, bb.maxX - inset};
        double[] zs = {(bb.minZ + bb.maxZ) * 0.5, bb.minZ + inset, bb.maxZ - inset, bb.minZ + inset, bb.maxZ - inset};
        Vector3d probe = new Vector3d();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        LoadedBlocks reader = new LoadedBlocks(lvl);
        for (int c = 0; c < xs.length; c++) {
            for (double depth : UNDERFOOT_DEPTHS) {
                probe.set(xs[c], bb.minY - depth, zs[c]);
                worldToShip.transformPosition(probe);
                if (!probe.isFinite()) return false;
                cursor.set(floor(probe.x), floor(probe.y), floor(probe.z));
                // outside the ship's own blocks there is nothing of this ship to find
                if (!blocks.isInside(cursor)) continue;
                if (!reader.get(cursor).isAir()) return true;
            }
        }
        return false;
    }

    /**
     * Whether the entity is within this ship or right over it: the middle of its box (or of the vehicle it rides), taken
     * into ship space, lies over the ship's blocks' footprint, no lower than its lowest blocks and at most
     * {@value #INSIDE_DEPTH} cells above its highest, with a block of the ship in its own cell or in the
     * {@value #INSIDE_DEPTH} cells under it (ship space). That is someone in a cabin or a hold, on a ladder or a mast, or
     * at the top of a jump on the deck; it is never someone beside the hull, under an overhang or in the gap of an
     * L-shaped hull, where the ship's blocks are not under them. Loaded chunks only. Since 0.1.158.
     */
    public boolean isInside(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        Level lvl = level();
        if (lvl == null) return false;
        BoundingBox blocks = shipyardBlocks();
        Matrix4d worldToShip = blocks == null ? null : matrix(Pose.TICK, false);
        if (worldToShip == null) return false;
        Entity body = entity.getRootVehicle();
        AABB bb = (body == null ? entity : body).getBoundingBox();
        Vector3d centre = worldToShip.transformPosition(new Vector3d((bb.minX + bb.maxX) * 0.5,
                (bb.minY + bb.maxY) * 0.5, (bb.minZ + bb.maxZ) * 0.5));
        if (!centre.isFinite()) return false;
        int x = floor(centre.x), y = floor(centre.y), z = floor(centre.z);
        if (x < blocks.minX() || x > blocks.maxX() || z < blocks.minZ() || z > blocks.maxZ()
                || y < blocks.minY() || y > blocks.maxY() + INSIDE_DEPTH) {
            return false;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        LoadedBlocks reader = new LoadedBlocks(lvl);
        for (int down = 0; down <= INSIDE_DEPTH && y - down >= blocks.minY(); down++) {
            if (y - down > blocks.maxY()) continue;
            if (!reader.get(cursor.set(x, y - down, z)).isAir()) return true;
        }
        return false;
    }

    // ---- chunks and blocks -------------------------------------------------------------------

    /** How many chunks hold this ship's blocks (0 when unresolved or empty). */
    public int activeChunkCount() {
        VsBackend b = backend();
        if (b == null) return 0;
        try {
            return Math.max(0, b.forEachActiveChunk(this, null));
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return 0;
        }
    }

    /** Calls {@code consumer} with every chunk (ship space) that holds this ship's blocks. */
    public void forEachActiveChunk(ChunkConsumer consumer) {
        Objects.requireNonNull(consumer, "consumer");
        // collected first: the consumer never runs inside VS's own iteration
        for (long packed : activeChunks()) {
            consumer.accept(ChunkPos.getX(packed), ChunkPos.getZ(packed));
        }
    }

    /** The active chunks as {@link ChunkPos#asLong} values (empty when unresolved). */
    public long[] activeChunks() {
        VsBackend b = backend();
        if (b == null) return new long[0];
        try {
            int count = b.forEachActiveChunk(this, null);
            if (count <= 0) return new long[0];
            long[][] holder = {new long[count]};
            int[] n = {0};
            b.forEachActiveChunk(this, (x, z) -> {
                if (n[0] == holder[0].length) holder[0] = java.util.Arrays.copyOf(holder[0], n[0] * 2 + 1);
                holder[0][n[0]++] = ChunkPos.asLong(x, z);
            });
            return n[0] == holder[0].length ? holder[0] : java.util.Arrays.copyOf(holder[0], n[0]);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return new long[0];
        }
    }

    /**
     * Visits every block of the ship that {@code filter} accepts, in ship space. Walks the
     * ship's bounds section by section and skips sections that are all air or whose palette has
     * nothing the filter accepts, so it stays cheap on large, mostly empty hulls. Only chunks
     * that are fully loaded right now are read: one still loading is skipped, not waited for.
     */
    public void forEachBlock(Predicate<BlockState> filter, BlockVisitor visitor) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(visitor, "visitor");
        Level lvl = level();
        BoundingBox bounds = shipyardBlocks();
        if (lvl == null || bounds == null) return;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int chunkX = bounds.minX() >> 4; chunkX <= bounds.maxX() >> 4; chunkX++) {
            for (int chunkZ = bounds.minZ() >> 4; chunkZ <= bounds.maxZ() >> 4; chunkZ++) {
                LevelChunk chunk = lvl.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                int baseX = SectionPos.sectionToBlockCoord(chunkX);
                int baseZ = SectionPos.sectionToBlockCoord(chunkZ);
                int x0 = Math.max(bounds.minX(), baseX) - baseX, x1 = Math.min(bounds.maxX(), baseX + 15) - baseX;
                int z0 = Math.max(bounds.minZ(), baseZ) - baseZ, z1 = Math.min(bounds.maxZ(), baseZ + 15) - baseZ;
                LevelChunkSection[] sections = chunk.getSections();
                for (int index = 0; index < sections.length; index++) {
                    LevelChunkSection section = sections[index];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(filter)) continue;
                    int baseY = SectionPos.sectionToBlockCoord(lvl.getSectionYFromSectionIndex(index));
                    if (baseY + 15 < bounds.minY() || baseY > bounds.maxY()) continue;
                    int y0 = Math.max(bounds.minY(), baseY) - baseY, y1 = Math.min(bounds.maxY(), baseY + 15) - baseY;
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int x = x0; x <= x1; x++) {
                                BlockState state = section.getBlockState(x, y, z);
                                if (!filter.test(state)) continue;
                                cursor.set(baseX + x, baseY + y, baseZ + z);
                                visitor.visit(cursor, state);
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- motion ------------------------------------------------------------------------------

    /** Linear velocity of the centre of mass, m/s, world axes. */
    @Nullable
    public Vec3 velocity() {
        Vector3d v = new Vector3d(), w = new Vector3d();
        return motion(v, w) ? new Vec3(v.x, v.y, v.z) : null;
    }

    /** Angular velocity, rad/s, world axes. */
    @Nullable
    public Vec3 angularVelocity() {
        Vector3d v = new Vector3d(), w = new Vector3d();
        return motion(v, w) ? new Vec3(w.x, w.y, w.z) : null;
    }

    /**
     * Velocity of the ship's material at a world point, m/s: linear velocity plus the spin's
     * contribution (v + ω × r). On a turning ship the hull far from the centre moves much
     * faster than the centre does; this is what an entity touching the hull there should get.
     * Divide by 20 for blocks per tick.
     */
    @Nullable
    public Vec3 velocityAt(Vec3 worldPos) {
        Objects.requireNonNull(worldPos, "worldPos");
        VsBackend b = backend();
        if (b == null) return null;
        Vector3d v = new Vector3d(), w = new Vector3d(), c = new Vector3d();
        try {
            if (!b.motion(this, v, w) || !b.position(this, Pose.TICK, c)) return null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
        double rx = worldPos.x - c.x, ry = worldPos.y - c.y, rz = worldPos.z - c.z;
        return new Vec3(v.x + (w.y * rz - w.z * ry), v.y + (w.z * rx - w.x * rz), v.z + (w.x * ry - w.y * rx));
    }

    /**
     * How far the ship's material at a world point goes in a tick (blocks): by its velocity, or by what its pose did in
     * the last tick where that is more. The physics runs beside the server, and a tick in which it had nothing new leaves
     * the pose of a ship in full flight where it was: the pose alone doesn't tell whether a ship rests. 0 without VS.
     *
     * @since 0.1.170
     */
    public double travelPerTick(Vec3 worldPos) {
        Vec3 v = velocityAt(worldPos), before = currentToPrevTick(worldPos);
        double by = v == null ? 0.0 : v.length() / Units.TICKS_PER_SECOND, moved = before == null ? 0.0 : before.distanceTo(worldPos);
        return Math.max(Double.isFinite(by) ? by : 0.0, Double.isFinite(moved) ? moved : 0.0);
    }

    /** Total mass in kg. Server only: NaN on the client (VS doesn't sync it) or when unresolved. */
    public double mass() {
        VsBackend b = backend();
        if (b == null) return Double.NaN;
        try {
            return b.mass(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return Double.NaN;
        }
    }

    /**
     * The mass (kg) Valkyrien Skies' physics actually moves: {@link #mass()} times the cube of the ship's
     * {@link #scale()}. VS keeps a ship's mass (and its inertia tensor) as its blocks' at full size, in shipyard
     * units, also after {@code /vs scale}, but its physics body is the scaled one: a ship at 0.25 answers to a
     * push as a body of 1/64 the mass. Measured on a one-block oak ship at 0.25 (VS 2.4.11, PhysX): an impulse
     * sized for {@code mass()} (500 kg) to change its speed by 2.57 m/s changed it by 166 m/s. Size impulses and
     * two-body exchanges by this; {@link #mass()} stays the blocks' own mass. Same as {@code mass()} at scale 1.
     * Server only: NaN where {@code mass()} is.
     */
    public double physicalMass() {
        double mass = mass();
        double s = scale();
        if (!(s > 0.0) || !Double.isFinite(s)) return mass;
        return mass * s * s * s;
    }

    /**
     * The ship's name as Valkyrien Skies keeps it (its slug, what {@code /vs} commands take): the
     * random nouns VS gives a new ship ({@code delivery-doe-leg}) or whatever it was renamed to.
     * Null when unresolved or the ship has none.
     */
    @Nullable
    public String slug() {
        VsBackend b = backend();
        if (b == null) return null;
        try {
            return b.slug(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    /**
     * Renames the ship as {@code /vs rename} does (its slug: what VS's commands, {@link #customName()} and the death
     * messages of Camafy's mods show). Server ships only; false on the client or when unresolved.
     * @since 0.1.44
     */
    public boolean setSlug(String slug) {
        Objects.requireNonNull(slug, "slug");
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.setSlug(this, slug);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /**
     * The name someone gave the ship ({@code /vs rename}), or null while it still has the name VS
     * made up for it ({@link Ships#isGeneratedName}) or has none. For messages that name a ship:
     * "hit by Large Wooden Door", never "hit by delivery-doe-leg".
     */
    @Nullable
    public String customName() {
        String slug = slug();
        if (slug == null || slug.isBlank() || Ships.isGeneratedName(slug)) return null;
        return slug;
    }

    /**
     * Whether VS holds the ship static: pinned where it is, so gravity and forces don't move it,
     * though other things still collide with it. Server only: false on the client (client ships
     * don't carry the flag) or when unresolved.
     */
    public boolean isStatic() {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.isStatic(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /**
     * Scales the ship in place, keeping its position, orientation and motion (VS's own scaling, as {@code /vs scale}).
     * Server only; false when unresolved or the scale isn't positive.
     *
     * @since 0.1.83
     */
    public boolean setScale(double scale) {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.setScale(this, scale);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /**
     * Moves the ship to a pose with a velocity, a spin (radians a second, world axes) and a scale in one step, as VS's
     * {@code /vs teleport} does; riders go with it. Server only; false when unresolved or the scale isn't positive.
     *
     * @since 0.1.83
     */
    public boolean teleport(Vec3 pos, Quaterniondc rot, Vec3 vel, Vec3 omega, double scale) {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.teleport(this, new Vector3d(pos.x, pos.y, pos.z), rot, new Vector3d(vel.x, vel.y, vel.z), new Vector3d(omega.x, omega.y, omega.z), scale);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /**
     * Pins the ship where it is, or frees it (VS's static flag). Server only; false when unresolved.
     *
     * @since 0.1.82
     */
    public boolean setStatic(boolean value) {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.setStatic(this, value);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /**
     * The gravity acting on this ship, m/s² along world axes: VMod's own vector for the ship
     * when a player set one, else {@link Ships#shipGravity} for its dimension (VS's parameters,
     * zero in VS Genesis's space, VLib's correction). Mass times this is the ship's weight;
     * {@code (0, -10, 0)} with VS's defaults. Null when unresolved. VMod's per-ship vector is
     * only known on the server.
     *
     * @since 0.1.7
     */
    @Nullable
    public Vec3 gravity() {
        VsBackend b = backend();
        if (b == null) return null;
        try {
            return b.gravity(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    // ---- snapshot ----------------------------------------------------------------------------

    /**
     * An immutable copy of this tick's pose, bounds and motion, safe to read from any thread
     * (light engines, chunk builders). Null when unresolved.
     */
    @Nullable
    public ShipSnapshot snapshot() {
        VsBackend b = backend();
        if (b == null) return null;
        Matrix4d toWorld = new Matrix4d(), toShip = new Matrix4d();
        Vector3d position = new Vector3d(), velocity = new Vector3d(), omega = new Vector3d();
        AABB worldBounds;
        BoundingBox blocks;
        double scale;
        boolean client;
        try {
            if (!b.matrix(this, Pose.TICK, true, toWorld) || !b.matrix(this, Pose.TICK, false, toShip)
                    || !b.position(this, Pose.TICK, position) || !b.motion(this, velocity, omega)) {
                return null;
            }
            worldBounds = b.worldBounds(this);
            blocks = b.shipyardBlocks(this);
            scale = b.scale(this, Pose.TICK);
            client = b.isClientShip(this);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
        if (worldBounds == null) {
            worldBounds = new AABB(position.x, position.y, position.z, position.x, position.y, position.z);
        }
        AABB shipyardBounds = blocks == null ? null : new AABB(blocks.minX(), blocks.minY(), blocks.minZ(),
                blocks.maxX() + 1, blocks.maxY() + 1, blocks.maxZ() + 1);
        return new ShipSnapshot(id, client, ShipSnapshot.rows(toWorld), ShipSnapshot.rows(toShip),
                worldBounds, shipyardBounds, new Vec3(position.x, position.y, position.z),
                new Vec3(velocity.x, velocity.y, velocity.z), new Vec3(omega.x, omega.y, omega.z),
                Double.isFinite(scale) ? scale : 1.0);
    }

    // ---- object --------------------------------------------------------------------------------

    /** Same ship id, same dimension, same side. */
    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ShipRef other && other.id == id && other.clientSide == clientSide
                && other.dimension.equals(dimension));
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id) * 31 + dimension.hashCode() + (clientSide ? 1 : 0);
    }

    @Override
    public String toString() {
        return "ShipRef[" + id + " in " + dimension.location() + (clientSide ? ", client" : ", server") + "]";
    }

    // ---- internals -----------------------------------------------------------------------------

    @Nullable
    private static VsBackend backend() {
        return VsSupport.ready(VsSupport.CORE);
    }

    @Nullable
    private Vec3 apply(Vec3 v, Pose pose, int op) {
        // arguments are checked before the guarded call: a caller's null must not switch off VS support
        Objects.requireNonNull(v, "vector");
        Objects.requireNonNull(pose, "pose");
        VsBackend b = backend();
        if (b == null) return null;
        Vector3d out = new Vector3d(v.x, v.y, v.z);
        try {
            return b.transform(this, pose, op, out) ? new Vec3(out.x, out.y, out.z) : null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    private boolean applyInPlace(Vector3d v, Pose pose, int op) {
        Objects.requireNonNull(v, "vector");
        Objects.requireNonNull(pose, "pose");
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.transform(this, pose, op, v);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    @Nullable
    private Matrix4d matrix(Pose pose, boolean shipToWorld) {
        Objects.requireNonNull(pose, "pose");
        VsBackend b = backend();
        if (b == null) return null;
        Matrix4d out = new Matrix4d();
        try {
            return b.matrix(this, pose, shipToWorld, out) ? out : null;
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return null;
        }
    }

    private boolean motion(Vector3d velocity, Vector3d omega) {
        VsBackend b = backend();
        if (b == null) return false;
        try {
            return b.motion(this, velocity, omega);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.CORE, t);
            return false;
        }
    }

    /** Axis-aligned bounds of a box's eight corners through {@code m}. */
    static AABB transformBox(Matrix4d m, AABB box) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        Vector3d corner = new Vector3d();
        for (int i = 0; i < 8; i++) {
            corner.set((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY,
                    (i & 4) == 0 ? box.minZ : box.maxZ);
            m.transformPosition(corner);
            minX = Math.min(minX, corner.x);
            minY = Math.min(minY, corner.y);
            minZ = Math.min(minZ, corner.z);
            maxX = Math.max(maxX, corner.x);
            maxY = Math.max(maxY, corner.y);
            maxZ = Math.max(maxZ, corner.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * The contact scan behind {@link #contacts} and {@link #touchesBlock}. Collects into
     * {@code out} (may be null) and, when {@code firstOnly}, stops at the first contact. The ship
     * is posed by {@code pose} (world to ship), or this tick's pose when null.
     */
    private boolean scanContacts(AABB worldBox, @Nullable List<ShipContact> out, boolean firstOnly,
                                 @Nullable org.joml.Matrix4dc pose) {
        Objects.requireNonNull(worldBox, "worldBox");
        Level lvl = level();
        if (lvl == null) return false;
        BoundingBox blocks = shipyardBlocks();
        if (blocks == null) return false;
        Matrix4d worldToShip = pose != null ? new Matrix4d(pose) : matrix(Pose.TICK, false);
        Matrix4d shipToWorld = worldToShip == null ? null
                : pose != null ? new Matrix4d(pose).invert() : matrix(Pose.TICK, true);
        if (shipToWorld == null || !Double.isFinite(shipToWorld.determinant())) return false;

        Vector3d center = worldToShip.transformPosition(new Vector3d(
                (worldBox.minX + worldBox.maxX) * 0.5, (worldBox.minY + worldBox.maxY) * 0.5,
                (worldBox.minZ + worldBox.maxZ) * 0.5));
        Vector3d[] half = {
                worldToShip.transformDirection(new Vector3d((worldBox.maxX - worldBox.minX) * 0.5, 0.0, 0.0)),
                worldToShip.transformDirection(new Vector3d(0.0, (worldBox.maxY - worldBox.minY) * 0.5, 0.0)),
                worldToShip.transformDirection(new Vector3d(0.0, 0.0, (worldBox.maxZ - worldBox.minZ) * 0.5))};
        double extX = Math.abs(half[0].x) + Math.abs(half[1].x) + Math.abs(half[2].x);
        double extY = Math.abs(half[0].y) + Math.abs(half[1].y) + Math.abs(half[2].y);
        double extZ = Math.abs(half[0].z) + Math.abs(half[1].z) + Math.abs(half[2].z);
        if (!Double.isFinite(extX + extY + extZ + center.x + center.y + center.z)) return false;

        // Candidate cells: the probe's bounds, one cell lower for blocks whose collision rises
        // above their cell (fences, walls), clamped to the ship's own blocks, so nothing that
        // isn't this ship (and no unloaded chunk) is ever read. In longs: huge boxes can't wrap.
        long x0 = Math.max((long) Math.floor(center.x - extX), blocks.minX());
        long y0 = Math.max((long) Math.floor(center.y - extY) - 1L, blocks.minY());
        long z0 = Math.max((long) Math.floor(center.z - extZ), blocks.minZ());
        long x1 = Math.min((long) Math.floor(center.x + extX), blocks.maxX());
        long y1 = Math.min((long) Math.floor(center.y + extY), blocks.maxY());
        long z1 = Math.min((long) Math.floor(center.z + extZ), blocks.maxZ());
        if (x0 > x1 || y0 > y1 || z0 > z1) return false;
        if ((x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > MAX_CONTACT_CELLS) return false;

        Vector3d[] axes = satAxes(half);
        Vector3d offset = new Vector3d();
        Vector3d normal = new Vector3d();
        boolean found = false;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        LoadedBlocks reader = new LoadedBlocks(lvl);
        for (int x = (int) x0; x <= x1; x++) {
            for (int y = (int) y0; y <= y1; y++) {
                for (int z = (int) z0; z <= z1; z++) {
                    cursor.set(x, y, z);
                    BlockState state = reader.get(cursor);
                    if (state.isAir()) continue;
                    for (AABB shape : state.getCollisionShape(lvl, cursor).toAabbs()) {
                        double[] hit = obbContact(center, half, axes, shape.move(cursor), offset);
                        if (hit == null) continue;
                        found = true;
                        if (out != null) {
                            int axis = (int) hit[0];
                            double sign = hit[1];
                            normal.set(axis == 0 ? sign : 0.0, axis == 1 ? sign : 0.0, axis == 2 ? sign : 0.0);
                            shipToWorld.transformDirection(normal).normalize();
                            Direction face = Direction.fromAxisAndDirection(Direction.Axis.values()[axis],
                                    sign > 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
                            out.add(new ShipContact(this, cursor.immutable(), face,
                                    new Vec3(normal.x, normal.y, normal.z), hit[2]));
                        }
                        if (firstOnly) return true;
                        break;
                    }
                }
            }
        }
        return found;
    }

    /**
     * The 15 separating-axis candidates, as <em>unit</em> vectors: the block's 3 axes, the
     * box's 3 edges and their 9 cross products. Unit length keeps the overlap threshold in
     * blocks on every axis; an unnormalised cross of two nearly parallel edges would otherwise
     * shrink the overlap with it and turn a shallow contact on a barely rotated ship into a
     * miss. Degenerate candidates (a flat box's zero edge, parallel edges) are left null.
     */
    private static Vector3d[] satAxes(Vector3d[] half) {
        Vector3d[] axes = new Vector3d[15];
        axes[0] = new Vector3d(1.0, 0.0, 0.0);
        axes[1] = new Vector3d(0.0, 1.0, 0.0);
        axes[2] = new Vector3d(0.0, 0.0, 1.0);
        for (int j = 0; j < 3; j++) {
            double lengthSq = half[j].lengthSquared();
            axes[3 + j] = lengthSq > 1.0e-24 ? new Vector3d(half[j]).div(Math.sqrt(lengthSq)) : null;
        }
        int n = 6;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                Vector3d edge = axes[3 + j];
                Vector3d cross = edge == null ? null : axes[i].cross(edge, new Vector3d());
                // |cross| = sin(angle between them); below ~1e-6 they are parallel
                axes[n++] = cross != null && cross.lengthSquared() > 1.0e-12 ? cross.normalize() : null;
            }
        }
        return axes;
    }

    /**
     * Separating-axis test between the probe's oriented box and an axis-aligned block box (both
     * in ship space). Null when they don't overlap (touching doesn't count); otherwise
     * {axis, sign, depth} of the block face the probe penetrates least.
     */
    @Nullable
    private static double[] obbContact(Vector3d center, Vector3d[] half, Vector3d[] axes, AABB box, Vector3d t) {
        t.set(center).sub((box.minX + box.maxX) * 0.5, (box.minY + box.maxY) * 0.5, (box.minZ + box.maxZ) * 0.5);
        double ax = (box.maxX - box.minX) * 0.5, ay = (box.maxY - box.minY) * 0.5, az = (box.maxZ - box.minZ) * 0.5;
        int faceAxis = 0;
        double faceSign = 1.0;
        double faceDepth = Double.MAX_VALUE;
        for (int i = 0; i < axes.length; i++) {
            Vector3d axis = axes[i];
            if (axis == null) continue;
            double ra = ax * Math.abs(axis.x) + ay * Math.abs(axis.y) + az * Math.abs(axis.z);
            double rb = Math.abs(half[0].dot(axis)) + Math.abs(half[1].dot(axis)) + Math.abs(half[2].dot(axis));
            double along = t.dot(axis);
            double overlap = ra + rb - Math.abs(along);
            if (overlap <= 1.0e-7) return null;
            if (i < 3 && overlap < faceDepth) {
                faceAxis = i;
                faceDepth = overlap;
                faceSign = along < 0.0 ? -1.0 : 1.0;
            }
        }
        return new double[]{faceAxis, faceSign, faceDepth};
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
