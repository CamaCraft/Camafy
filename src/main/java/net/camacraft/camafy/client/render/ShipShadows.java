package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractGlassBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.TintedGlassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shadows and Valkyrien Skies ships.
 *
 * <p><b>Ships cast a shadow.</b> Vanilla shades the ground under every entity; a ship, which is
 * not an entity, cast none. After the entities of each frame this lays a shadow under every loaded
 * ship near the camera, in vanilla's style (its texture, render type and ground rules: dark on a
 * lit block top, half strength at most, fading with height and with the camera's distance), but
 * shaped by the ship's own blocks rather than one blob for its box:
 * <ul>
 *   <li>Each ship keeps the blocks of its hull that would cast a shadow (not air, light blocks,
 *       barriers or anything invisible, nor see-through blocks: glass and panes, except tinted
 *       glass, and the block tag {@code #camafy:ship_shadow_see_through}), binned into coarser
 *       cells on a big hull. It is rebuilt only when the ship's blocks change (a block update in
 *       its chunks, a chunk of it arriving, its bounds changing), never per frame.</li>
 *   <li>Every frame those cells are put where the ship is drawn and each shades a soft disc of the
 *       ground under it; the discs are merged into one coverage grid (the darkest wins, so a thick
 *       hull is no darker than a thin one and overlaps never stack) and softened by one step, then
 *       drawn block top by block top with the coverage as each vertex's darkness. Each column finds
 *       its own ground under its own part of the hull, so a hull resting on the ground, or touching
 *       it with one end, still shades everywhere it isn't touching, and a hull that has sunk up to a
 *       block into the ground still shades the surface around it.</li>
 *   <li>The strength fades with each column's height over its ground across a distance that grows
 *       with the ship's size (a raft's is gone a couple of blocks up, a big airship's still faint
 *       twenty up), and with the camera's distance from the ship like an entity's shadow does
 *       (vanilla's 16 blocks, plus 4 per block of the shadow's radius).</li>
 *   <li>A ship casts nothing until every chunk of it has arrived and the client has built its
 *       sections' meshes (vanilla's {@code LevelRenderer.isChunkCompiled}, which Embeddium answers
 *       from its own renderer; three seconds at most if a renderer never says), then half a second
 *       more, then it fades in over another half second: no shadow ahead of a ship still loading in.</li>
 *   <li>Everything moves continuously with the drawn pose (no per-frame sampling choices), so a
 *       single block rolling along the ground keeps one steady disc.</li>
 * </ul>
 * Ground under each column is cached for a second. Ships are drawn nearest first within a budget of
 * {@link #MAX_QUADS_PER_FRAME} quads. Config {@code render.shipShadows} /
 * {@code shipShadowStrength}; vanilla's entity-shadows option turns these off too.
 *
 * <p><b>Entities on ships cast a shadow on the deck.</b> Vanilla samples the world blocks under an
 * entity, and the deck of a ship lives in the shipyard, so a mob standing on a ship cast nothing.
 * {@link #under} answers which ship an entity stands on and how that ship is drawn this frame, and
 * {@link BlobShadow#render(PoseStack, MultiBufferSource, Entity, float, float,
 * net.minecraft.world.level.LevelReader, BlobShadow.Blob, ShipShadowContext)} lays the blob out and
 * samples it in ship space along the ship axis nearest to world down (so on whichever face of a
 * tilted ship the entity stands), drawing the quads where the ship's blocks are drawn. Camafy's own
 * hook on the dispatcher does this for every entity drawn the ordinary way; a mod that draws a
 * shadow of its own through {@code BlobShadow} passes the same context. Config
 * {@code render.entityShadowsOnShips}.
 *
 * @since 0.1.18 (shaped by the hull's blocks since 0.1.19)
 */
public final class ShipShadows {
    /** Cells a ship's shadow is built from at most; a bigger hull is binned into coarser cells. */
    public static final int MAX_CELLS_PER_SHIP = 3000;
    /** Shadow quads all ships together may draw a frame. */
    public static final int MAX_QUADS_PER_FRAME = 40000;
    /** Blocks that never cast a ship shadow, besides glass and panes. */
    public static final TagKey<Block> SEE_THROUGH =
            TagKey.create(Registries.BLOCK, new ResourceLocation("camafy", "ship_shadow_see_through"));

    /** Coverage grid points one ship may use a frame; a bigger footprint gets a coarser grid. */
    private static final int MAX_GRID_POINTS = 48 * 1024;
    /** Ships further than this from the camera cast nothing (and never beyond the render distance). */
    private static final double MAX_RANGE = 160.0;
    /** Ticks since VS last recorded the entity standing on a ship within which it still counts. */
    private static final int COYOTE_TICKS = 3;
    /** A cell shades a disc of this radius, in cell sizes: just over half the diagonal, so a deck shades solid. */
    private static final double DISC = 0.72;
    /** The finest coverage grid step, in blocks (a miniaturised ship's shadow is drawn this finely). */
    private static final double FINEST_STEP = 1.0 / 16.0;
    /** How far a hull may have sunk into the ground (blocks) and still shade the surface around it. */
    private static final double SINK = 1.0;
    /** Ticks every chunk of a ship must have been present and drawn before its shadow shows, then the fade-in. */
    private static final int READY_TICKS = 10;
    /** If the renderer never says the ship's sections are built (a renderer that can't tell), show after this. */
    private static final int COMPILE_FALLBACK_TICKS = 60;
    private static final int FADE_IN_TICKS = 10;
    /** How often a ship's chunks are counted (ticks). */
    private static final int CHUNK_CHECK_TICKS = 10;
    /** How long a column's ground is trusted (ticks). */
    private static final int GROUND_TICKS = 20;
    /** Below this a vertex's darkness is nothing. */
    private static final float MIN_ALPHA = 0.003F;

    /** Per-ship shadow shapes, for the level they were built in. */
    private static final Long2ObjectOpenHashMap<Shape> SHAPES = new Long2ObjectOpenHashMap<>();
    /** Ground found under a column, keyed by (x, the scan's start, z). */
    private static final Long2ObjectOpenHashMap<Ground> GROUND = new Long2ObjectOpenHashMap<>();
    @Nullable
    private static ClientLevel shapesLevel;
    private static long nextHousekeeping;

    // what the last frame drew, for the pack harness and debugging
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap LAST_QUADS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap LAST_COLUMNS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap LAST_PEAK = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();
    /** Entity shadow quads drawn on ships during the current frame (BlobShadow counts them). */
    static int entityQuadsOnShips;
    private static int lastEntityQuadsOnShips;
    private static int columnsDrawn;
    private static float peakDrawn;

    // per-frame scratch, reused
    private static double[] cellX = new double[0], cellY = new double[0], cellZ = new double[0];
    private static float[] coverage = new float[0], scratch = new float[0], underside = new float[0];
    private static float[] column = new float[0];

    private ShipShadows() {}

    /** Registers the ship-shadow pass. Called once from {@code CamafyClient.init}. */
    public static void bootstrap(IEventBus forgeBus) {
        forgeBus.addListener(ShipShadows::onRenderStage);
    }

    /**
     * The ship the entity's shadow should fall on, as it is drawn this frame, or null: no Valkyrien
     * Skies, the option off, a GUI portrait, the entity not on a loaded ship, or one VS draws with
     * the ship's own transform (seated on a helm or seat, or living in the shipyard), whose pose is
     * not the plain one the blob maths expects and which is left to vanilla.
     */
    @Nullable
    public static ShipShadowContext under(Entity entity, float partialTick) {
        if (!CamafyClientConfig.entityShadowsOnShips() || !Ships.available()) return null;
        if (GuiEntityRender.active()) return null;
        if (ShipEntities.drawnWithShipTransform(entity, partialTick)) return null;
        ShipRef ship = ShipEntities.standingOn(entity, COYOTE_TICKS);
        if (ship == null) ship = ShipEntities.shipUnderfoot(entity);
        if (ship == null || !ship.isLoaded()) return null;
        Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
        Matrix4d worldToShip = ship.worldToShip(ShipRef.Pose.RENDER);
        if (shipToWorld == null || worldToShip == null) return null;
        double scale = ship.scale(ShipRef.Pose.RENDER);
        return new ShipShadowContext(ship, shipToWorld, worldToShip, scale > 1.0E-6 ? scale : 1.0);
    }

    /**
     * Debug (the pack harness): how many quads the ship's shadow drew last frame (0 when none),
     * how many block columns they covered, and the darkest vertex alpha among them. And how many
     * entity shadow quads were drawn on ships in the last frame.
     *
     * @since 0.1.19
     */
    public static int lastQuads(long shipId) {
        return LAST_QUADS.get(shipId);
    }

    /** @see #lastQuads */
    public static int lastColumns(long shipId) {
        return LAST_COLUMNS.get(shipId);
    }

    /** @see #lastQuads */
    public static float lastPeak(long shipId) {
        return LAST_PEAK.get(shipId);
    }

    /** @see #lastQuads */
    public static int lastEntityQuadsOnShips() {
        return lastEntityQuadsOnShips;
    }

    /**
     * A block changed in the client level (from {@code ClientLevel.sendBlockUpdated}): the ship it
     * belongs to rebuilds its shadow shape before the next frame it is drawn in.
     *
     * @since 0.1.19
     */
    public static void blockChanged(Level level, BlockPos pos) {
        if (level != shapesLevel || SHAPES.isEmpty() || !Ships.available()) return;
        if (!Ships.chunkInShipyard(level, pos.getX() >> 4, pos.getZ() >> 4)) return;
        ShipRef ship = Ships.managing(level, pos);
        if (ship == null) return;
        Shape shape = SHAPES.get(ship.id());
        if (shape != null) shape.dirty = true;
    }

    /**
     * Whether a block of a ship casts a shadow: anything drawn and solid enough to see, but not
     * air, light blocks, barriers and other invisible blocks, nor see-through ones (glass and glass
     * panes and iron bars, tinted glass excepted, and {@link #SEE_THROUGH}).
     *
     * @since 0.1.19
     */
    public static boolean castsShadow(BlockState state) {
        if (state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE) return false;
        Block block = state.getBlock();
        if (block instanceof TintedGlassBlock) return true;
        if (block instanceof AbstractGlassBlock || block instanceof IronBarsBlock) return false;
        if (state.is(SEE_THROUGH)) return false;
        try {
            return !state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
        } catch (RuntimeException e) {
            return true; // a block whose shape needs a real world: count it
        }
    }

    private static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        lastEntityQuadsOnShips = entityQuadsOnShips;
        entityQuadsOnShips = 0;
        LAST_QUADS.clear();
        LAST_COLUMNS.clear();
        LAST_PEAK.clear();
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != shapesLevel) {
            SHAPES.clear();
            GROUND.clear();
            shapesLevel = level;
        }
        if (level == null || !CamafyClientConfig.shipShadows() || !Ships.available()) return;
        if (!mc.options.entityShadows().get()) return;
        float strength = CamafyClientConfig.shipShadowStrength();
        if (strength <= 0.0F) return;
        // a client-side monotonic clock in ticks: the level's game time follows the server's time packets,
        // and jumps back after a server stall, which would hold shadows back or let them in early
        long millis = net.minecraft.Util.getMillis();
        long now = millis / 50L;
        Vec3 camera = event.getCamera().getPosition();
        double range = Math.min(MAX_RANGE, mc.options.getEffectiveRenderDistance() * 16.0);

        // the ships in range, nearest first, so the budget goes to the ones that matter
        List<ShipRef> ships = new ArrayList<>();
        List<Double> distances = new ArrayList<>();
        Ships.forEachLoaded(level, ship -> {
            AABB box = ship.worldAabb();
            if (box == null) return;
            double dx = Math.max(0.0, Math.max(box.minX - camera.x, camera.x - box.maxX));
            double dy = Math.max(0.0, Math.max(box.minY - camera.y, camera.y - box.maxY));
            double dz = Math.max(0.0, Math.max(box.minZ - camera.z, camera.z - box.maxZ));
            double d = dx * dx + dy * dy + dz * dz;
            if (d > range * range) return;
            ships.add(ship);
            distances.add(d);
        });
        Integer[] order = new Integer[ships.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Double.compare(distances.get(a), distances.get(b)));

        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(BlobShadow.renderType());
        PoseStack.Pose pose = event.getPoseStack().last();
        int budget = MAX_QUADS_PER_FRAME;
        for (Integer index : order) {
            if (budget <= 0) break;
            try {
                ShipRef ship = ships.get(index);
                columnsDrawn = 0;
                peakDrawn = 0.0F;
                int quads = draw(ship, level, pose, consumer, camera, range, strength, now, millis, budget);
                budget -= quads;
                if (quads > 0) {
                    LAST_QUADS.put(ship.id(), quads);
                    LAST_COLUMNS.put(ship.id(), columnsDrawn);
                    LAST_PEAK.put(ship.id(), peakDrawn);
                }
            } catch (RuntimeException ignored) {
                // a ship half unloaded this frame: no shadow for it this frame
            }
        }
        buffers.endBatch(BlobShadow.renderType());

        if (now >= nextHousekeeping) {
            nextHousekeeping = now + 100;
            SHAPES.values().removeIf(shape -> now - shape.lastSeen > 200);
            GROUND.values().removeIf(ground -> now - ground.time > 2L * GROUND_TICKS);
        }
    }

    /** Draws one ship's shadow and returns how many quads it drew. */
    private static int draw(ShipRef ship, ClientLevel level, PoseStack.Pose pose, VertexConsumer consumer,
                            Vec3 camera, double range, float strength, long now, long millis, int budget) {
        if (!ship.isLoaded()) return 0;
        Shape shape = SHAPES.computeIfAbsent(ship.id(), Shape::new);
        shape.lastSeen = now;
        BoundingBox bounds = ship.shipyardBlocks();
        if (bounds == null) return 0;
        if (!bounds.equals(shape.bounds)) {
            shape.bounds = bounds;
            shape.dirty = true;
        }
        if (now >= shape.nextCheck || now < shape.nextCheck - CHUNK_CHECK_TICKS) {
            shape.nextCheck = now + CHUNK_CHECK_TICKS;
            int[] chunks = presentChunks(ship, level, bounds);
            if (chunks[0] != shape.chunks) {
                shape.chunks = chunks[0];
                shape.dirty = true;
            }
            boolean complete = chunks[1] > 0 && chunks[0] == chunks[1];
            if (!complete) {
                shape.chunksSince = Long.MIN_VALUE;
                shape.readySince = Long.MIN_VALUE;
            } else {
                if (shape.chunksSince == Long.MIN_VALUE) shape.chunksSince = now;
                if (shape.readySince == Long.MIN_VALUE) {
                    // drawn, not only arrived: the ship's sections have been meshed (vanilla's view area, or
                    // Embeddium's, which answers the same call); a renderer that never says so gets a timeout
                    if (shape.dirty) build(shape, ship);
                    if (sectionsDrawn(shape) || now - shape.chunksSince >= COMPILE_FALLBACK_TICKS) shape.readySince = now;
                }
            }
        }
        if (shape.readySince == Long.MIN_VALUE || now - shape.readySince < READY_TICKS) return 0;
        if (shape.dirty) build(shape, ship);
        int n = shape.count;
        if (n == 0) return 0;
        float fadeIn = Mth.clamp((millis - (shape.readySince + READY_TICKS) * 50L) / (FADE_IN_TICKS * 50.0F), 0.0F, 1.0F);
        if (fadeIn <= 0.0F) return 0;

        Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
        if (shipToWorld == null) return 0;
        double scale = ship.scale(ShipRef.Pose.RENDER);
        if (!(scale > 1.0E-6)) scale = 1.0;
        double cellWorld = shape.size * scale;
        double radius = DISC * cellWorld;
        // a cell's lowest point under its centre: half its size times the vertical reach of the ship's axes
        Vector3d ax = shipToWorld.transformDirection(new Vector3d(1, 0, 0));
        Vector3d ay = shipToWorld.transformDirection(new Vector3d(0, 1, 0));
        Vector3d az = shipToWorld.transformDirection(new Vector3d(0, 0, 1));
        double drop = 0.5 * shape.size * (Math.abs(ax.y) + Math.abs(ay.y) + Math.abs(az.y));

        // the cells where the ship is drawn this frame
        if (cellX.length < n) {
            cellX = new double[n];
            cellY = new double[n];
            cellZ = new double[n];
        }
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        double lowest = Double.MAX_VALUE;
        Vector3d point = new Vector3d();
        float[] cells = shape.cells;
        for (int i = 0; i < n; i++) {
            point.set(cells[3 * i], cells[3 * i + 1], cells[3 * i + 2]);
            shipToWorld.transformPosition(point);
            cellX[i] = point.x;
            cellY[i] = point.y - drop;
            cellZ[i] = point.z;
            minX = Math.min(minX, point.x);
            maxX = Math.max(maxX, point.x);
            minZ = Math.min(minZ, point.z);
            maxZ = Math.max(maxZ, point.z);
            lowest = Math.min(lowest, cellY[i]);
        }

        // the camera's fade, as vanilla fades an entity's shadow over 16 blocks, longer for a bigger shadow
        double footprint = 0.5 * Math.max(maxX - minX, maxZ - minZ) + radius;
        double fadeRange = Math.min(range, 16.0 + 4.0 * footprint);
        double cx = 0.5 * (minX + maxX), cz = 0.5 * (minZ + maxZ);
        double dx = cx - camera.x, dy = lowest - camera.y, dz = cz - camera.z;
        float cameraFade = (float) (1.0 - (dx * dx + dy * dy + dz * dz) / (fadeRange * fadeRange));
        if (cameraFade <= 0.02F) return 0;
        // the height fade: a raft's shadow is gone a couple of blocks up, a big airship's still faint far up
        double fadeHeight = Mth.clamp(2.0 * footprint, 2.0, 24.0);

        // the coverage grid: world-aligned, at least 2.5 steps per cell, never more than MAX_GRID_POINTS
        double step = 1.0;
        while (step > cellWorld / 2.5 && step > FINEST_STEP) step *= 0.5;
        double margin = radius + 2.0 * step;
        while ((((maxX - minX + 2 * margin) / step) + 2) * (((maxZ - minZ + 2 * margin) / step) + 2) > MAX_GRID_POINTS) step *= 2.0;
        double originX = Math.floor((minX - margin) / step) * step;
        double originZ = Math.floor((minZ - margin) / step) * step;
        int nx = (int) Math.ceil((maxX + margin - originX) / step) + 1;
        int nz = (int) Math.ceil((maxZ + margin - originZ) / step) + 1;
        int points = nx * nz;
        if (coverage.length < points) {
            coverage = new float[points];
            scratch = new float[points];
            underside = new float[points];
        }
        Arrays.fill(coverage, 0, points, 0.0F);
        Arrays.fill(underside, 0, points, Float.POSITIVE_INFINITY);
        for (int i = 0; i < n; i++) {
            int ix0 = Math.max(0, (int) Math.floor((cellX[i] - radius - step - originX) / step));
            int ix1 = Math.min(nx - 1, (int) Math.ceil((cellX[i] + radius + step - originX) / step));
            int iz0 = Math.max(0, (int) Math.floor((cellZ[i] - radius - step - originZ) / step));
            int iz1 = Math.min(nz - 1, (int) Math.ceil((cellZ[i] + radius + step - originZ) / step));
            float bottom = (float) cellY[i];
            for (int iz = iz0; iz <= iz1; iz++) {
                double pz = originZ + iz * step - cellZ[i];
                for (int ix = ix0; ix <= ix1; ix++) {
                    double px = originX + ix * step - cellX[i];
                    double d = Math.sqrt(px * px + pz * pz);
                    int at = iz * nx + ix;
                    // the disc, anti-aliased over one grid step; its height reaches a step further, for the soft rim
                    if (d <= radius + step && bottom < underside[at]) underside[at] = bottom;
                    float a = (float) Mth.clamp((radius - d) / step + 0.5, 0.0, 1.0);
                    if (a > coverage[at]) coverage[at] = a;
                }
            }
        }
        // soften by one step: [1 2 1] / 4 along x, then z
        for (int iz = 0; iz < nz; iz++) {
            int row = iz * nx;
            for (int ix = 0; ix < nx; ix++) {
                float l = coverage[row + Math.max(0, ix - 1)], c = coverage[row + ix], r = coverage[row + Math.min(nx - 1, ix + 1)];
                scratch[row + ix] = 0.25F * l + 0.5F * c + 0.25F * r;
            }
        }
        for (int iz = 0; iz < nz; iz++) {
            int up = Math.max(0, iz - 1) * nx, row = iz * nx, down = Math.min(nz - 1, iz + 1) * nx;
            for (int ix = 0; ix < nx; ix++) {
                coverage[row + ix] = 0.25F * scratch[up + ix] + 0.5F * scratch[row + ix] + 0.25F * scratch[down + ix];
            }
        }

        // draw block top by block top: vertices every grid step inside a block (once per block when the grid is coarser)
        double vertexStep = Math.min(step, 1.0);
        int sub = (int) Math.round(1.0 / vertexStep);
        int side = sub + 1;
        if (column.length < side * side) column = new float[side * side];
        int bx0 = (int) Math.floor(originX), bx1 = (int) Math.floor(originX + (nx - 1) * step);
        int bz0 = (int) Math.floor(originZ), bz1 = (int) Math.floor(originZ + (nz - 1) * step);
        float dimension = 0.5F * strength * cameraFade * fadeIn;
        int quads = 0;
        for (int bz = bz0; bz <= bz1 && quads < budget; bz++) {
            for (int bx = bx0; bx <= bx1 && quads < budget; bx++) {
                float most = 0.0F;
                float hull = Float.POSITIVE_INFINITY;
                for (int j = 0; j <= sub; j++) {
                    for (int i = 0; i <= sub; i++) {
                        double vx = bx + i * vertexStep, vz = bz + j * vertexStep;
                        float c = sample(coverage, vx, vz, originX, originZ, step, nx, nz);
                        column[j * side + i] = c;
                        if (c > most) most = c;
                        float u = lowestNear(vx, vz, originX, originZ, step, nx, nz);
                        if (u < hull) hull = u;
                    }
                }
                if (most < 0.01F || hull == Float.POSITIVE_INFINITY) continue;
                Ground ground = ground(level, bx, bz, hull, fadeHeight, now);
                if (ground == null) continue;
                double height = Math.max(0.0, hull - ground.top);
                float heightFade = (float) (1.0 - height / fadeHeight);
                if (heightFade <= 0.0F) continue;
                float darkness = dimension * heightFade * LightTexture.getBrightness(level.dimensionType(), ground.light);
                if (darkness * most < MIN_ALPHA) continue;
                float y = (float) (ground.top - camera.y);
                int before = quads;
                for (int j = 0; j < sub; j++) {
                    for (int i = 0; i < sub; i++) {
                        float a00 = Math.min(1.0F, darkness * column[j * side + i]);
                        float a01 = Math.min(1.0F, darkness * column[(j + 1) * side + i]);
                        float a11 = Math.min(1.0F, darkness * column[(j + 1) * side + i + 1]);
                        float a10 = Math.min(1.0F, darkness * column[j * side + i + 1]);
                        if (a00 < MIN_ALPHA && a01 < MIN_ALPHA && a11 < MIN_ALPHA && a10 < MIN_ALPHA) continue;
                        float x0 = (float) (bx + i * vertexStep - camera.x), x1 = (float) (bx + (i + 1) * vertexStep - camera.x);
                        float z0 = (float) (bz + j * vertexStep - camera.z), z1 = (float) (bz + (j + 1) * vertexStep - camera.z);
                        BlobShadow.vertex(pose, consumer, a00, x0, y, z0, 0.5F, 0.5F);
                        BlobShadow.vertex(pose, consumer, a01, x0, y, z1, 0.5F, 0.5F);
                        BlobShadow.vertex(pose, consumer, a11, x1, y, z1, 0.5F, 0.5F);
                        BlobShadow.vertex(pose, consumer, a10, x1, y, z0, 0.5F, 0.5F);
                        quads++;
                        peakDrawn = Math.max(peakDrawn, Math.max(Math.max(a00, a01), Math.max(a11, a10)));
                    }
                }
                if (quads > before) columnsDrawn++;
            }
        }
        return quads;
    }

    /** The coverage at a world point, bilinear between grid points (exact on them). */
    private static float sample(float[] grid, double x, double z, double originX, double originZ, double step, int nx, int nz) {
        double fx = (x - originX) / step, fz = (z - originZ) / step;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        if (tx < 1.0E-6) tx = 0.0;
        if (tz < 1.0E-6) tz = 0.0;
        float c00 = at(grid, ix, iz, nx, nz), c10 = at(grid, ix + 1, iz, nx, nz);
        float c01 = at(grid, ix, iz + 1, nx, nz), c11 = at(grid, ix + 1, iz + 1, nx, nz);
        return (float) ((c00 * (1 - tx) + c10 * tx) * (1 - tz) + (c01 * (1 - tx) + c11 * tx) * tz);
    }

    private static float at(float[] grid, int ix, int iz, int nx, int nz) {
        if (ix < 0 || iz < 0 || ix >= nx || iz >= nz) return 0.0F;
        return grid[iz * nx + ix];
    }

    /** The hull's lowest point over the grid points around a world point (infinite where no hull is). */
    private static float lowestNear(double x, double z, double originX, double originZ, double step, int nx, int nz) {
        int ix = (int) Math.floor((x - originX) / step + 1.0E-6), iz = (int) Math.floor((z - originZ) / step + 1.0E-6);
        float low = Float.POSITIVE_INFINITY;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int px = ix + dx, pz = iz + dz;
                if (px < 0 || pz < 0 || px >= nx || pz >= nz) continue;
                float u = underside[pz * nx + px];
                if (u < low) low = u;
            }
        }
        return low;
    }

    /**
     * The ground a column's shadow lies on: the first block top under the hull's lowest point over
     * the column (a hull may have sunk up to {@link #SINK} into the ground), within the fade height,
     * that has a collision shape and is lit above 3 (vanilla shades nothing darker). Null for none.
     * Cached a second per column and scan start.
     */
    @Nullable
    private static Ground ground(ClientLevel level, int x, int z, double hull, double fadeHeight, long now) {
        int startY = Mth.floor(hull + SINK);
        long key = BlockPos.asLong(x, startY, z);
        Ground cached = GROUND.get(key);
        if (cached != null && now - cached.time <= GROUND_TICKS && now >= cached.time) return cached.none ? null : cached;
        int lowestY = startY - Mth.ceil(fadeHeight) - 1;
        BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
        Ground found = new Ground(0.0, 0, now, true);
        for (int y = startY; y >= lowestY; y--) {
            below.set(x, y - 1, z);
            BlockState state = level.getBlockState(below);
            if (state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE) continue;
            VoxelShape shape = state.getCollisionShape(level, below);
            if (shape.isEmpty()) continue;
            double top = (y - 1) + shape.max(Direction.Axis.Y);
            int light = level.getMaxLocalRawBrightness(below.set(x, y, z));
            found = light <= 3 ? found : new Ground(top, light, now, false);
            break;
        }
        GROUND.put(key, found);
        return found.none ? null : found;
    }

    /**
     * The ship's chunks that have arrived, and how many it has ({@code {present, total}}). From the
     * ship's own list of chunks holding blocks; without one, the chunks its bounds cover, and then
     * it counts as complete as soon as one has arrived.
     */
    private static int[] presentChunks(ShipRef ship, ClientLevel level, BoundingBox bounds) {
        long[] chunks = ship.activeChunks();
        int present = 0;
        if (chunks.length > 0) {
            for (long packed : chunks) {
                if (level.getChunkSource().getChunkNow(ChunkPos.getX(packed), ChunkPos.getZ(packed)) != null) present++;
            }
            return new int[]{present, chunks.length};
        }
        for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
            for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) != null) present++;
            }
        }
        return present > 0 ? new int[]{present, present} : new int[]{0, 1};
    }

    /**
     * Whether the client has built the meshes of the sections holding the ship's shadow cells (a few
     * of them sampled: the first, the last and two between), so the ship is on screen.
     */
    private static boolean sectionsDrawn(Shape shape) {
        int n = shape.count;
        if (n == 0) return true;
        net.minecraft.client.renderer.LevelRenderer renderer = Minecraft.getInstance().levelRenderer;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int[] picks = {0, n / 3, (2 * n) / 3, n - 1};
        for (int index : picks) {
            cursor.set(Mth.floor(shape.cells[3 * index]), Mth.floor(shape.cells[3 * index + 1]), Mth.floor(shape.cells[3 * index + 2]));
            try {
                if (!renderer.isChunkCompiled(cursor)) return false;
            } catch (RuntimeException e) {
                return true; // a renderer that can't answer: don't hold the shadow back
            }
        }
        return true;
    }

    /** Rebuilds a ship's shadow cells from its blocks. */
    private static void build(Shape shape, ShipRef ship) {
        LongArrayList blocks = new LongArrayList();
        ship.forEachBlock(ShipShadows::castsShadow, (pos, state) -> blocks.add(pos.asLong()));
        int size = 1;
        LongOpenHashSet cells = null;
        if (blocks.size() > MAX_CELLS_PER_SHIP) {
            for (int shift = 1; shift <= 6; shift++) {
                cells = new LongOpenHashSet();
                for (int i = 0; i < blocks.size(); i++) {
                    long p = blocks.getLong(i);
                    cells.add(BlockPos.asLong(BlockPos.getX(p) >> shift, BlockPos.getY(p) >> shift, BlockPos.getZ(p) >> shift));
                }
                size = 1 << shift;
                if (cells.size() <= MAX_CELLS_PER_SHIP) break;
            }
        }
        if (cells == null) {
            cells = new LongOpenHashSet(blocks.size());
            for (int k = 0; k < blocks.size(); k++) cells.add(blocks.getLong(k));
        }
        // only the hull's surface: a cell with all six neighbours present is inside, and the shadow of
        // a solid is the shadow of its surface, so it would only repeat what its neighbours shade
        LongArrayList surface = new LongArrayList();
        for (long p : cells) {
            int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
            if (!cells.contains(BlockPos.asLong(x + 1, y, z)) || !cells.contains(BlockPos.asLong(x - 1, y, z))
                    || !cells.contains(BlockPos.asLong(x, y + 1, z)) || !cells.contains(BlockPos.asLong(x, y - 1, z))
                    || !cells.contains(BlockPos.asLong(x, y, z + 1)) || !cells.contains(BlockPos.asLong(x, y, z - 1))) {
                surface.add(p);
            }
        }
        int n = surface.size();
        float[] centres = new float[3 * n];
        int i = 0;
        float half = size * 0.5F;
        for (int k = 0; k < n; k++) {
            long p = surface.getLong(k);
            centres[i++] = BlockPos.getX(p) * size + half;
            centres[i++] = BlockPos.getY(p) * size + half;
            centres[i++] = BlockPos.getZ(p) * size + half;
        }
        shape.cells = centres;
        shape.count = n;
        shape.size = size;
        shape.dirty = false;
    }

    /** A ship's shadow shape: its shadow-casting cells in ship space, and when it may be drawn. */
    private static final class Shape {
        @Nullable
        BoundingBox bounds;
        boolean dirty = true;
        int chunks = -1;
        long nextCheck;
        long readySince = Long.MIN_VALUE;
        long chunksSince = Long.MIN_VALUE;
        long lastSeen;
        float[] cells = new float[0];
        int count;
        int size = 1;

        Shape(long ignoredId) {
        }
    }

    /** The ground under a column: its top, the light over it, when it was found, or none. */
    private record Ground(double top, int light, long time, boolean none) {}
}
