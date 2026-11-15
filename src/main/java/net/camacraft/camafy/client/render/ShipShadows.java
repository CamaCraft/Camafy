package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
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
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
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
 * <p><b>Ships cast a shadow, the way an entity does.</b> Vanilla shades the ground under every
 * entity with one soft round blob ({@code textures/misc/shadow.png}); a ship, which is not an
 * entity, cast none. After the entities of each frame this draws the same blob under every loaded
 * ship near the camera, drawn exactly as vanilla draws an entity's ({@code renderShadow} /
 * {@code renderBlockShadow}: one textured quad on the top of each full, lit ground block the blob
 * covers, half strength at most, fading with the height over the ground and with the camera's
 * distance), stretched into an ellipse that covers the ship:
 * <ul>
 *   <li><b>One shadow per group of touching blocks.</b> The ship's shadow-casting blocks are seen
 *       from above: each is a column along the ship axis nearest world vertical, and columns that
 *       touch (side by side or corner to corner) are one group. A column with no shadow-casting block
 *       (air, glass, light blocks) separates groups, so solid blocks on either side of a glass strip
 *       cast two shadows, scattered blocks on a glass sheet one each, and blocks right next to each
 *       other (or stacked, or above one another with glass between) one together. Each group's ellipse
 *       is its footprint's: its centre is the centroid of the group's blocks where the ship is drawn
 *       this frame, and its axes and radii are the footprint's principal axes and half-extents (the
 *       second moments of those blocks projected straight down, each block counted as the solid cube it
 *       is), so it lies directly under them however the ship is turned. At most
 *       {@link #MAX_PARTS_PER_SHIP} groups, the largest; a ship that turns onto another face is
 *       regrouped along its new vertical axis.</li>
 *   <li><b>Blocks, not the box.</b> Only blocks that would cast a shadow count: not air, light
 *       blocks, barriers or anything invisible, nor see-through blocks (glass and panes, except
 *       tinted glass, iron bars, and {@code #camafy:ship_shadow_see_through}), nor blocks drawn
 *       see-through (cut-out or translucent, with no solid layer: rails, torches, ladders, flowers, chains,
 *       lanterns, doors, ice, slime; leaves still cast), nor those whose outline covers less than
 *       {@link #MIN_FOOTPRINT} of the cell seen along the grouping axis (buttons, levers, a fence line;
 *       since 0.1.28). So a ship wrapped in light blocks shades only its blocks' footprint, a button beside a
 *       group doesn't widen it, and a glass ship shades nothing. The block list is kept per ship and
 *       rebuilt only when its blocks change (at most every few ticks).</li>
 *   <li><b>Resting on the ground.</b> The ground under each column is searched from a block above
 *       the hull's lowest point, so a hull resting on the ground, touching it with one end, or sunk
 *       a little into it is shaded at full strength like an entity standing on the ground.</li>
 *   <li><b>Fades.</b> With the ship's height over the ground across a distance that grows with its
 *       size (a raft's is gone a couple of blocks up, a big airship's still faint twenty up), and with
 *       the camera's distance like an entity's (vanilla's 16 blocks, plus 4 per block of radius). A
 *       very large ellipse is drawn a little lighter, so a huge hull doesn't sit on a black lake.</li>
 *   <li><b>Loading.</b> Nothing until every chunk of the ship has arrived and the client has built its
 *       sections' meshes (vanilla's {@code LevelRenderer.isChunkCompiled}, which Embeddium answers
 *       too; three seconds at most if a renderer never says), then it fades in over half a second.</li>
 *   <li><b>Steady.</b> Everything follows the drawn pose continuously: the second moments of a
 *       single cube are the same whichever way it is turned, so a rolling block keeps one steady
 *       round shadow, and the ellipse's axes only swap where it is round.</li>
 * </ul>
 * Ground under a column is cached for a second; a huge blob is sampled in coarser squares so no
 * shadow costs more than {@link #MAX_COLUMNS_PER_BLOB} quads. Config {@code render.shipShadows} /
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
 * @since 0.1.18 (one blob shaped by the hull's blocks since 0.1.20, one per group of touching blocks
 *        since 0.1.27)
 */
public final class ShipShadows {
    /** Cells a ship's shadow is computed from at most; a bigger hull is binned into coarser cells. */
    public static final int MAX_CELLS_PER_SHIP = 3000;
    /** Shadow quads all ships together may draw a frame. */
    public static final int MAX_QUADS_PER_FRAME = 20000;
    /** Quads one blob may draw; a bigger blob is drawn in coarser squares. */
    public static final int MAX_COLUMNS_PER_BLOB = 2048;
    /** Blocks that never cast a ship shadow, besides glass and panes. */
    public static final TagKey<Block> SEE_THROUGH =
            TagKey.create(Registries.BLOCK, new ResourceLocation("camafy", "ship_shadow_see_through"));

    /** Ships further than this from the camera cast nothing (and never beyond the render distance). */
    private static final double MAX_RANGE = 160.0;
    /** Ticks since VS last recorded the entity standing on a ship within which it still counts. */
    private static final int COYOTE_TICKS = 3;
    /** Separate shadows one ship may draw at most (its largest groups of touching blocks). */
    public static final int MAX_PARTS_PER_SHIP = 256;
    /**
     * How much more vertical (the sine of its tilt) another ship axis must be than the one the blocks
     * are grouped along before they are grouped along it instead, so a ship rolling past 45 degrees
     * doesn't regroup back and forth.
     */
    private static final double AXIS_HYSTERESIS = 0.1;
    /** The blob's radii over the footprint's half-extents (1: through the middle of each side of a box). */
    private static final double COVER = 1.0;
    /** How far a hull may have sunk into the ground (blocks) and still shade it. */
    private static final double SINK = 1.0;
    /** Above this radius (blocks) the shadow is drawn lighter, down to half at four times it. */
    private static final double SUBTLE_RADIUS = 16.0;
    /** Ticks every chunk of a ship must have been present and drawn before its shadow shows, then the fade-in. */
    private static final int READY_TICKS = 10;
    /** If the renderer never says the ship's sections are built (a renderer that can't tell), show after this. */
    private static final int COMPILE_FALLBACK_TICKS = 60;
    private static final int FADE_IN_TICKS = 10;
    /** How often a ship's chunks are counted (ticks). */
    private static final int CHUNK_CHECK_TICKS = 10;
    /** A ship whose blocks changed is reshaped at most this often (ticks). */
    private static final int REBUILD_TICKS = 5;
    /** How long a column's ground is trusted (ticks). */
    private static final int GROUND_TICKS = 20;

    /** Per-ship shadow shapes, for the level they were built in. */
    private static final Long2ObjectOpenHashMap<Shape> SHAPES = new Long2ObjectOpenHashMap<>();
    /** Ground found under a column, keyed by (x, the scan's start, z). */
    private static final Long2ObjectOpenHashMap<Ground> GROUND = new Long2ObjectOpenHashMap<>();
    @Nullable
    private static ClientLevel shapesLevel;
    private static long nextHousekeeping;

    // what the last frame drew, for the pack harness and debugging
    private static final Long2IntOpenHashMap LAST_QUADS = new Long2IntOpenHashMap();
    private static final Long2IntOpenHashMap LAST_COLUMNS = new Long2IntOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap LAST_PEAK = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();
    private static final Long2ObjectOpenHashMap<double[]> LAST_BLOBS = new Long2ObjectOpenHashMap<>();
    /** Entity shadow quads drawn on ships during the current frame (BlobShadow counts them). */
    static int entityQuadsOnShips;
    /** The ships entity shadows were drawn on this frame and last frame (the pack harness). */
    static final LongOpenHashSet ENTITY_SHADOW_SHIPS = new LongOpenHashSet();
    private static long[] lastEntityShadowShips = new long[0];
    private static int lastEntityQuadsOnShips;
    private static long lastPassNanos;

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
        if (ship == null || !ship.isLoaded()) {
            // a body a gravity mod holds to a wall or a ceiling stands on the ship along its own down, not the world's
            // (the plated deck face of a ship upside down, 2026-10-27): the ship whose blocks lie just past its feet that way
            net.minecraft.world.phys.Vec3 pull = net.camacraft.camafy.compat.gravity.Gravity.pullDirection(entity);
            if (pull != null && pull.y > -0.999) {
                double x = net.minecraft.util.Mth.lerp(partialTick, entity.xOld, entity.getX());
                double y = net.minecraft.util.Mth.lerp(partialTick, entity.yOld, entity.getY());
                double z = net.minecraft.util.Mth.lerp(partialTick, entity.zOld, entity.getZ());
                double reach = Math.max(0.5, entity.getBbWidth() * 0.5);
                net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(x - reach, y - reach, z - reach, x + reach, y + reach, z + reach)
                        .expandTowards(pull.x, pull.y, pull.z);
                for (ShipRef near : Ships.intersecting(entity.level(), box)) {
                    if (near.isLoaded()) {
                        ship = near;
                        break;
                    }
                }
            }
        }
        if ((ship == null || !ship.isLoaded()) && CamafyClientConfig.entityShadowsAcrossShips()) {
            // not on one, but a ship under the shadow all the same (beside one-block ships, over a ship's edge): the
            // blob then falls on the ground and on every ship there (BlobShadow.renderAcross)
            ship = nearUnder(entity, partialTick);
        }
        if (ship == null || !ship.isLoaded()) return null;
        return context(ship);
    }

    /**
     * A loaded ship whose bounds meet the space a shadow of this entity can fall in (its box widened to a shadow's
     * reach, down a block under its feet), or null.
     */
    @Nullable
    private static ShipRef nearUnder(Entity entity, float partialTick) {
        double x = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double y = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double z = Mth.lerp(partialTick, entity.zOld, entity.getZ());
        double reach = Math.max(1.0, entity.getBbWidth());
        AABB box = new AABB(x - reach, y - 1.0, z - reach, x + reach, y + 0.5, z + reach);
        if (!Ships.anyIntersecting(entity.level(), box)) return null;
        for (ShipRef ship : Ships.intersecting(entity.level(), box)) {
            if (ship.isLoaded()) return ship;
        }
        return null;
    }

    /**
     * Every loaded ship whose bounds meet {@code worldBox}, as each is drawn this frame: the ships a blob shadow in
     * that box falls on ({@link BlobShadow#renderAcross}).
     *
     * @since 0.1.36
     */
    public static java.util.List<ShipShadowContext> shipsIn(Level level, AABB worldBox) {
        if (!Ships.available() || !Ships.anyIntersecting(level, worldBox)) return java.util.List.of();
        java.util.List<ShipShadowContext> out = new java.util.ArrayList<>(2);
        for (ShipRef ship : Ships.intersecting(level, worldBox)) {
            if (!ship.isLoaded()) continue;
            ShipShadowContext context = context(ship);
            if (context != null) out.add(context);
        }
        return out;
    }

    /**
     * A ship as it is drawn this frame (its render transforms and scale), or null when it has none.
     *
     * @since 0.1.36
     */
    @Nullable
    public static ShipShadowContext context(ShipRef ship) {
        Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
        Matrix4d worldToShip = ship.worldToShip(ShipRef.Pose.RENDER);
        if (shipToWorld == null || worldToShip == null) return null;
        double scale = ship.scale(ShipRef.Pose.RENDER);
        return new ShipShadowContext(ship, shipToWorld, worldToShip, scale > 1.0E-6 ? scale : 1.0);
    }

    /**
     * Debug (the pack harness): how many quads the ship's shadow drew last frame (0 when none),
     * how many ground columns they covered, and the darkest vertex alpha among them. And how many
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
    public static long[] lastEntityShadowShips() {
        return lastEntityShadowShips.clone();
    }

    /** @see #lastQuads */
    public static int lastEntityQuadsOnShips() {
        return lastEntityQuadsOnShips;
    }

    /**
     * Debug (the pack harness): how long the last frame's ship-shadow pass took on the render thread
     * (every ship's regrouping, if any, and its blobs), in nanoseconds.
     *
     * @since 0.1.27
     */
    public static long lastPassNanos() {
        return lastPassNanos;
    }

    /**
     * Debug (the pack harness): the blobs the ship's shadow was drawn as last frame, five numbers
     * each: the centre's world X and Z, the long radius, the short radius and the long axis' angle
     * from world X (radians). Empty when none was drawn.
     *
     * @since 0.1.20
     */
    public static double[] lastBlobs(long shipId) {
        double[] blobs = LAST_BLOBS.get(shipId);
        return blobs == null ? new double[0] : blobs.clone();
    }

    /**
     * A block changed in the client level (from {@code ClientLevel.sendBlockUpdated}): the ship it
     * belongs to rebuilds its shadow shape before a frame it is drawn in.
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
     * Whether a block of a ship casts a shadow while the ship stands upright (seen along its Y axis):
     * {@link #castsShadow(BlockState, int) castsShadow(state, 1)}.
     *
     * @since 0.1.19
     */
    public static boolean castsShadow(BlockState state) {
        return (castMask(state) & 2) != 0;
    }

    /**
     * Whether a block of a ship casts a shadow seen along ship axis {@code axis} (0 X, 1 Y, 2 Z: the one
     * nearest world vertical). Not air, light blocks, barriers or other invisible blocks; not see-through
     * ones (glass, panes and iron bars, tinted glass excepted, and {@link #SEE_THROUGH}); not blocks drawn
     * see-through (no solid layer: only cut-out pixels, as rails, torches, ladders, flowers, chains, lanterns,
     * doors and cobwebs are drawn, leaves excepted; or translucent, as ice, slime and honey); and only when
     * the block's outline covers at least {@link #MIN_FOOTPRINT} of the cell seen along that axis (buttons,
     * levers, a straight fence and a post don't; slabs, stairs, carpets, plates, chests, beds and walls do).
     * Worked out once per block state.
     *
     * @since 0.1.28
     */
    public static boolean castsShadow(BlockState state, int axis) {
        return (castMask(state) & (1 << axis)) != 0;
    }

    /** Share of a cell a block's outline must cover, seen along the shadow's axis, for the block to cast. */
    public static final double MIN_FOOTPRINT = 0.3;
    /** Per block state: bit {@code a} set when it casts seen along ship axis {@code a}. */
    private static final java.util.Map<BlockState, Byte> CAST_MASKS = new java.util.concurrent.ConcurrentHashMap<>();

    private static int castMask(BlockState state) {
        Byte cached = CAST_MASKS.get(state);
        if (cached != null) return cached;
        int mask = computeCastMask(state);
        CAST_MASKS.put(state, (byte) mask);
        return mask;
    }

    private static int computeCastMask(BlockState state) {
        if (state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE) return 0;
        Block block = state.getBlock();
        if (!(block instanceof TintedGlassBlock)) {
            if (block instanceof AbstractGlassBlock || block instanceof IronBarsBlock) return 0;
            if (state.is(SEE_THROUGH)) return 0;
            if (drawnSeeThrough(state)) return 0;
        }
        VoxelShape shape;
        try {
            shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException e) {
            return 7; // a block whose shape needs a real world: count it
        }
        if (shape.isEmpty()) return 0;
        // the outline seen along each axis, in sixteenths: which of the 16x16 squares any of its boxes covers
        boolean[] seenX = new boolean[256], seenY = new boolean[256], seenZ = new boolean[256];
        for (AABB box : shape.toAabbs()) {
            int x0 = sixteenthFrom(box.minX), x1 = sixteenthTo(box.maxX);
            int y0 = sixteenthFrom(box.minY), y1 = sixteenthTo(box.maxY);
            int z0 = sixteenthFrom(box.minZ), z1 = sixteenthTo(box.maxZ);
            for (int a = y0; a < y1; a++) for (int b = z0; b < z1; b++) seenX[a * 16 + b] = true;
            for (int a = x0; a < x1; a++) for (int b = z0; b < z1; b++) seenY[a * 16 + b] = true;
            for (int a = x0; a < x1; a++) for (int b = y0; b < y1; b++) seenZ[a * 16 + b] = true;
        }
        int mask = 0;
        if (covered(seenX) >= MIN_FOOTPRINT) mask |= 1;
        if (covered(seenY) >= MIN_FOOTPRINT) mask |= 2;
        if (covered(seenZ) >= MIN_FOOTPRINT) mask |= 4;
        return mask;
    }

    /**
     * Whether the block is drawn see-through: with no solid layer, only cut-out pixels (rails, torches,
     * ladders, flowers, chains, lanterns, doors, cobwebs; leaves excepted, which shade like a solid) or
     * translucent ones (ice, slime, honey). Its model's render types, as the chunk renderer draws it.
     */
    private static boolean drawnSeeThrough(BlockState state) {
        try {
            net.minecraftforge.client.ChunkRenderTypeSet types = Minecraft.getInstance().getBlockRenderer().getBlockModel(state)
                    .getRenderTypes(state, net.minecraft.util.RandomSource.create(42L), net.minecraftforge.client.model.data.ModelData.EMPTY);
            if (types.contains(net.minecraft.client.renderer.RenderType.solid())) return false;
            if (types.contains(net.minecraft.client.renderer.RenderType.translucent())) return true;
            boolean cutout = types.contains(net.minecraft.client.renderer.RenderType.cutout())
                    || types.contains(net.minecraft.client.renderer.RenderType.cutoutMipped());
            return cutout && !state.is(BlockTags.LEAVES);
        } catch (RuntimeException e) {
            return false; // no model to ask (models not loaded yet): count the block
        }
    }

    /** Forgets every block's casting (the level changed: a resource reload may have changed how blocks are drawn). */
    private static void forgetCastMasks() {
        CAST_MASKS.clear();
    }

    private static int sixteenthFrom(double v) {
        return Mth.clamp(Mth.floor(v * 16.0 + 1.0E-6), 0, 16);
    }

    private static int sixteenthTo(double v) {
        return Mth.clamp(Mth.ceil(v * 16.0 - 1.0E-6), 0, 16);
    }

    private static double covered(boolean[] squares) {
        int n = 0;
        for (boolean s : squares) if (s) n++;
        return n / 256.0;
    }

    private static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        lastEntityQuadsOnShips = entityQuadsOnShips;
        entityQuadsOnShips = 0;
        lastEntityShadowShips = ENTITY_SHADOW_SHIPS.toLongArray();
        ENTITY_SHADOW_SHIPS.clear();
        LAST_QUADS.clear();
        LAST_COLUMNS.clear();
        LAST_PEAK.clear();
        LAST_BLOBS.clear();
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != shapesLevel) {
            SHAPES.clear();
            GROUND.clear();
            forgetCastMasks();
            shapesLevel = level;
        }
        if (level == null || !CamafyClientConfig.shipShadows() || !Ships.available()) return;
        if (!mc.options.entityShadows().get()) return;
        // a shader pack with a shadow pass draws the ship's real shadow (the ship is in that pass as terrain is), and
        // Iris leaves vanilla's blobs under entities out then: the blob under a ship goes the same way
        if (!CamafyClientConfig.shipShadowsUnderShaderPacks() && net.camacraft.camafy.client.weather.ShaderPacks.drawsShadows()) return;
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

        long started = System.nanoTime();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(BlobShadow.renderType());
        PoseStack.Pose pose = event.getPoseStack().last();
        int[] budget = {MAX_QUADS_PER_FRAME};
        for (Integer index : order) {
            if (budget[0] <= 0) break;
            ShipRef ship = ships.get(index);
            try {
                draw(ship, level, pose, consumer, camera, range, strength, now, millis, budget);
            } catch (RuntimeException ignored) {
                // a ship half unloaded this frame: no shadow for it this frame
            }
        }
        buffers.endBatch(BlobShadow.renderType());
        lastPassNanos = System.nanoTime() - started;

        if (now >= nextHousekeeping) {
            nextHousekeeping = now + 100;
            SHAPES.values().removeIf(shape -> now - shape.lastSeen > 200);
            GROUND.values().removeIf(ground -> now - ground.time > 2L * GROUND_TICKS);
        }
    }

    /** Draws one ship's shadow (a blob per part), taking its quads from {@code budget}. */
    private static void draw(ShipRef ship, ClientLevel level, PoseStack.Pose pose, VertexConsumer consumer,
                             Vec3 camera, double range, float strength, long now, long millis, int[] budget) {
        if (!ship.isLoaded()) return;
        Shape shape = SHAPES.computeIfAbsent(ship.id(), Shape::new);
        shape.lastSeen = now;
        BoundingBox bounds = ship.shipyardBlocks();
        if (bounds == null) return;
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
                    if (shape.dirty) build(shape, ship, now);
                    if (sectionsDrawn(shape) || now - shape.chunksSince >= COMPILE_FALLBACK_TICKS) shape.readySince = now;
                }
            }
        }
        if (shape.readySince == Long.MIN_VALUE || now - shape.readySince < READY_TICKS) return;
        if (shape.dirty && (now - shape.builtAt >= REBUILD_TICKS || now < shape.builtAt || shape.count == 0)) build(shape, ship, now);
        if (shape.count == 0) return;
        float fadeIn = Mth.clamp((millis - (shape.readySince + READY_TICKS) * 50L) / (FADE_IN_TICKS * 50.0F), 0.0F, 1.0F);
        if (fadeIn <= 0.0F) return;

        Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
        if (shipToWorld == null) return;
        double scale = ship.scale(ShipRef.Pose.RENDER);
        if (!(scale > 1.0E-6)) scale = 1.0;
        double cellWorld = shape.size * scale;
        // a cell's lowest point under its centre: half its size along each of the ship's (scaled) axes, vertically
        Vector3d ax = shipToWorld.transformDirection(new Vector3d(1, 0, 0));
        Vector3d ay = shipToWorld.transformDirection(new Vector3d(0, 1, 0));
        Vector3d az = shipToWorld.transformDirection(new Vector3d(0, 0, 1));
        // the blocks are grouped by their columns along the ship axis nearest world vertical
        int vertical = verticalAxis(ax, ay, az, shape.axis);
        if (vertical != shape.axis) {
            shape.axis = vertical;
            group(shape);
            if (shape.count == 0) return;
        }
        double drop = 0.5 * shape.size * (Math.abs(ax.y) + Math.abs(ay.y) + Math.abs(az.y));
        // a solid cube's second moments are the same whichever way it is turned: (size^2 / 12) on every axis
        double cubeVariance = cellWorld * cellWorld / 12.0;

        int quads = 0, columns = 0;
        float peak = 0.0F;
        double[] blobs = new double[5 * shape.parts];
        int drawn = 0;
        Vector3d point = new Vector3d();
        double[] cells = shape.cells;
        for (int part = 0; part < shape.parts && budget[0] > 0; part++) {
            int from = shape.partStart[part], to = shape.partStart[part + 1];
            int n = to - from;
            if (n <= 0) continue;
            // the part's footprint where the ship is drawn this frame: centroid, second moments, lowest point
            double sx = 0.0, sz = 0.0, sxx = 0.0, sxz = 0.0, szz = 0.0, lowest = Double.MAX_VALUE;
            for (int i = from; i < to; i++) {
                point.set(cells[3 * i], cells[3 * i + 1], cells[3 * i + 2]);
                shipToWorld.transformPosition(point);
                sx += point.x;
                sz += point.z;
                sxx += point.x * point.x;
                sxz += point.x * point.z;
                szz += point.z * point.z;
                if (point.y < lowest) lowest = point.y;
            }
            double cx = sx / n, cz = sz / n;
            double vxx = Math.max(0.0, sxx / n - cx * cx) + cubeVariance;
            double vzz = Math.max(0.0, szz / n - cz * cz) + cubeVariance;
            double vxz = sxz / n - cx * cz;
            lowest -= drop;
            // principal axes of the footprint (a 2x2 symmetric eigenproblem)
            double half = 0.5 * (vxx + vzz);
            double spread = Math.sqrt(0.25 * (vxx - vzz) * (vxx - vzz) + vxz * vxz);
            double big = half + spread, small = Math.max(cubeVariance, half - spread);
            double longX, longZ;
            if (Math.abs(vxz) > 1.0E-9) {
                longX = big - vzz;
                longZ = vxz;
                double len = Math.sqrt(longX * longX + longZ * longZ);
                longX /= len;
                longZ /= len;
            } else if (vxx >= vzz) {
                longX = 1.0;
                longZ = 0.0;
            } else {
                longX = 0.0;
                longZ = 1.0;
            }
            // a uniform box 2a long has a variance of a^2 / 3 along it: sqrt(3 variance) is its half-length
            float longRadius = (float) (COVER * Math.sqrt(3.0 * big));
            float shortRadius = (float) (COVER * Math.sqrt(3.0 * small));
            if (longRadius < 0.05F || shortRadius < 0.05F) continue;

            // the camera's fade, as vanilla fades an entity's shadow over 16 blocks, longer for a bigger shadow
            double fadeRange = Math.min(range, 16.0 + 4.0 * longRadius);
            double dx = cx - camera.x, dy = lowest - camera.y, dz = cz - camera.z;
            float cameraFade = (float) (1.0 - (dx * dx + dy * dy + dz * dz) / (fadeRange * fadeRange));
            if (cameraFade <= 0.02F) continue;
            // the height fade: a raft's shadow is gone a couple of blocks up, a big airship's still faint far up
            double fadeHeight = Mth.clamp(2.0 * longRadius, 2.0, 24.0);
            // a very large blob drawn lighter, so a huge hull doesn't sit on a black lake
            float subtle = longRadius > SUBTLE_RADIUS ? (float) Math.max(0.5, Math.sqrt(SUBTLE_RADIUS / longRadius)) : 1.0F;
            float weight = strength * cameraFade * fadeIn * subtle;

            int[] drew = blob(level, pose, consumer, camera, cx, cz, lowest, longX, longZ, longRadius, shortRadius,
                    fadeHeight, weight, now, Math.min(MAX_COLUMNS_PER_BLOB, budget[0]));
            if (drew[0] > 0) {
                quads += drew[0];
                columns += drew[1];
                peak = Math.max(peak, Float.intBitsToFloat(drew[2]));
                budget[0] -= drew[0];
                blobs[5 * drawn] = cx;
                blobs[5 * drawn + 1] = cz;
                blobs[5 * drawn + 2] = longRadius;
                blobs[5 * drawn + 3] = shortRadius;
                blobs[5 * drawn + 4] = Math.atan2(longZ, longX);
                drawn++;
            }
        }
        if (quads > 0) {
            LAST_QUADS.put(ship.id(), quads);
            LAST_COLUMNS.put(ship.id(), columns);
            LAST_PEAK.put(ship.id(), peak);
            LAST_BLOBS.put(ship.id(), Arrays.copyOf(blobs, 5 * drawn));
        }
    }

    /**
     * Draws one blob the way vanilla draws an entity's shadow: a quad on the top of each full, lit
     * ground block it covers, the round shadow texture laid along the ellipse, alpha by the height of
     * the hull's lowest point over that ground. Returns {quads, columns, the darkest alpha's bits}.
     */
    private static int[] blob(ClientLevel level, PoseStack.Pose pose, VertexConsumer consumer, Vec3 camera,
                              double cx, double cz, double lowest, double longX, double longZ,
                              float longRadius, float shortRadius, double fadeHeight, float weight, long now, int maxQuads) {
        double perpX = -longZ, perpZ = longX;
        // the blob's bounding box in the ground plane
        double extentX = Math.sqrt(longRadius * longRadius * longX * longX + shortRadius * shortRadius * perpX * perpX);
        double extentZ = Math.sqrt(longRadius * longRadius * longZ * longZ + shortRadius * shortRadius * perpZ * perpZ);
        int minX = Mth.floor(cx - extentX), maxX = Mth.floor(cx + extentX);
        int minZ = Mth.floor(cz - extentZ), maxZ = Mth.floor(cz + extentZ);
        // a huge blob in coarser squares, on a grid fixed in the world so it doesn't crawl as the ship moves
        long cells = (long) (maxX - minX + 1) * (maxZ - minZ + 1);
        int stride = 1;
        while (cells / ((long) stride * stride) > maxQuads && stride < 16) stride *= 2;
        minX = Math.floorDiv(minX, stride) * stride;
        minZ = Math.floorDiv(minZ, stride) * stride;
        double reachSq = (1.0 + 1.5 * stride / Math.max(0.5, shortRadius));
        reachSq *= reachSq;
        int quads = 0, columns = 0;
        float peak = 0.0F;
        for (int z = minZ; z <= maxZ && quads < maxQuads; z += stride) {
            for (int x = minX; x <= maxX && quads < maxQuads; x += stride) {
                // the square's middle against the ellipse: squares wholly outside it would only draw transparent texels
                double mx = x + 0.5 * stride - cx, mz = z + 0.5 * stride - cz;
                double u = (mx * longX + mz * longZ) / longRadius, v = (mx * perpX + mz * perpZ) / shortRadius;
                if (u * u + v * v > reachSq) continue;
                Ground ground = ground(level, x, z, lowest, fadeHeight, now);
                if (ground == null) continue;
                double height = Math.max(0.0, lowest - ground.top);
                float heightFade = (float) (1.0 - height / fadeHeight);
                if (heightFade <= 0.0F) continue;
                float alpha = weight * heightFade * 0.5F * LightTexture.getBrightness(level.dimensionType(), ground.light);
                if (alpha <= 0.003F) continue;
                if (alpha > 1.0F) alpha = 1.0F;
                double x0 = x, x1 = x + stride, z0 = z, z1 = z + stride;
                float fy = (float) (ground.top - camera.y);
                float fx0 = (float) (x0 - camera.x), fx1 = (float) (x1 - camera.x);
                float fz0 = (float) (z0 - camera.z), fz1 = (float) (z1 - camera.z);
                BlobShadow.vertex(pose, consumer, alpha, fx0, fy, fz0,
                        BlobShadow.along(x0, z0, cx, cz, longX, longZ, longRadius), BlobShadow.along(x0, z0, cx, cz, perpX, perpZ, shortRadius));
                BlobShadow.vertex(pose, consumer, alpha, fx0, fy, fz1,
                        BlobShadow.along(x0, z1, cx, cz, longX, longZ, longRadius), BlobShadow.along(x0, z1, cx, cz, perpX, perpZ, shortRadius));
                BlobShadow.vertex(pose, consumer, alpha, fx1, fy, fz1,
                        BlobShadow.along(x1, z1, cx, cz, longX, longZ, longRadius), BlobShadow.along(x1, z1, cx, cz, perpX, perpZ, shortRadius));
                BlobShadow.vertex(pose, consumer, alpha, fx1, fy, fz0,
                        BlobShadow.along(x1, z0, cx, cz, longX, longZ, longRadius), BlobShadow.along(x1, z0, cx, cz, perpX, perpZ, shortRadius));
                quads++;
                columns++;
                if (alpha > peak) peak = alpha;
            }
        }
        return new int[]{quads, columns, Float.floatToIntBits(peak)};
    }

    /**
     * The ground a column's shadow lies on, by vanilla's rules: the first block under the hull's lowest
     * point (a hull may have sunk up to {@link #SINK} into the ground) with a collision shape, within the
     * fade height; shaded only if it is a full block lit above 3 over its top. Null for none. Cached a
     * second per column and scan start.
     */
    @Nullable
    private static Ground ground(ClientLevel level, int x, int z, double lowest, double fadeHeight, long now) {
        int startY = Mth.floor(lowest + SINK);
        long key = BlockPos.asLong(x, startY, z);
        Ground cached = GROUND.get(key);
        if (cached != null && now - cached.time <= GROUND_TICKS && now >= cached.time) return cached.none ? null : cached;
        int lowestY = startY - Mth.ceil(fadeHeight) - 1;
        BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
        Ground found = new Ground(0.0, 0, now, true);
        for (int y = startY; y >= lowestY; y--) {
            below.set(x, y - 1, z);
            BlockState state = level.getBlockState(below);
            if (state.isAir()) continue;
            if (state.getCollisionShape(level, below).isEmpty()) continue;
            // vanilla shades only the top of a full block that something lit stands over
            if (state.getRenderShape() != RenderShape.INVISIBLE && state.isCollisionShapeFullBlock(level, below)) {
                int light = level.getMaxLocalRawBrightness(above.set(x, y, z));
                if (light > 3) found = new Ground(y, light, now, false);
            }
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

    /**
     * Rebuilds a ship's shadow cells from its blocks: every block that casts a shadow (binned into
     * coarser cells on a big hull), then {@link #group}s them.
     */
    private static void build(Shape shape, ShipRef ship, long now) {
        LongArrayList blocks = new LongArrayList();
        it.unimi.dsi.fastutil.bytes.ByteArrayList masks = new it.unimi.dsi.fastutil.bytes.ByteArrayList();
        ship.forEachBlock(state -> castMask(state) != 0, (pos, state) -> {
            blocks.add(pos.asLong());
            masks.add((byte) castMask(state));
        });
        int size = 1;
        int shift = 0;
        // each cell keeps the axes it casts along (a binned cell: any of its blocks')
        it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap cells = null;
        if (blocks.size() > MAX_CELLS_PER_SHIP) {
            for (shift = 1; shift <= 6; shift++) {
                cells = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
                for (int i = 0; i < blocks.size(); i++) {
                    long p = blocks.getLong(i);
                    long key = BlockPos.asLong(BlockPos.getX(p) >> shift, BlockPos.getY(p) >> shift, BlockPos.getZ(p) >> shift);
                    cells.put(key, (byte) (cells.get(key) | masks.getByte(i)));
                }
                size = 1 << shift;
                if (cells.size() <= MAX_CELLS_PER_SHIP) break;
            }
        }
        if (cells == null) {
            cells = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap(blocks.size());
            for (int k = 0; k < blocks.size(); k++) cells.put(blocks.getLong(k), (byte) (cells.get(blocks.getLong(k)) | masks.getByte(k)));
        }
        shape.raw = cells.keySet().toLongArray();
        shape.rawMask = new byte[shape.raw.length];
        for (int k = 0; k < shape.raw.length; k++) shape.rawMask[k] = cells.get(shape.raw[k]);
        shape.size = size;
        group(shape);
        shape.dirty = false;
        shape.builtAt = now;
    }

    /**
     * Groups a ship's shadow cells into the parts that cast a shadow each: the cells seen along the
     * ship axis nearest world vertical ({@code shape.axis}) as columns; columns that touch (side by side
     * or corner to corner) are one part, and a column without a cell (air, glass, light blocks) separates
     * them. The parts are stored largest first, at most {@link #MAX_PARTS_PER_SHIP}, each part's cells
     * together. Cheap enough to redo when the ship turns onto another face (a few thousand cells at most).
     */
    private static void group(Shape shape) {
        int axis = shape.axis;
        // only the cells that cast seen along this axis (a slab on its side still does, a fence line doesn't)
        int bit = 1 << axis;
        long[] all = shape.raw;
        byte[] allMask = shape.rawMask;
        int n = 0;
        for (int i = 0; i < all.length; i++) if (allMask.length <= i || (allMask[i] & bit) != 0) n++;
        long[] list = n == all.length ? all : new long[n];
        if (list != all) {
            int k = 0;
            for (int i = 0; i < all.length; i++) if ((allMask[i] & bit) != 0) list[k++] = all[i];
        }
        Long2IntOpenHashMap columnIndex = new Long2IntOpenHashMap();
        columnIndex.defaultReturnValue(-1);
        int[] cellColumn = new int[n];
        int[] columnU = new int[n];
        int[] columnV = new int[n];
        int columns = 0;
        for (int i = 0; i < n; i++) {
            long p = list[i];
            int u = axis == 0 ? BlockPos.getY(p) : BlockPos.getX(p);
            int v = axis == 2 ? BlockPos.getY(p) : BlockPos.getZ(p);
            long key = columnKey(u, v);
            int c = columnIndex.get(key);
            if (c < 0) {
                c = columns++;
                columnIndex.put(key, c);
                columnU[c] = u;
                columnV[c] = v;
            }
            cellColumn[i] = c;
        }
        int[] parent = new int[columns];
        for (int c = 0; c < columns; c++) parent[c] = c;
        for (int c = 0; c < columns; c++) {
            for (int du = -1; du <= 1; du++) {
                for (int dv = -1; dv <= 1; dv++) {
                    if (du == 0 && dv == 0) continue;
                    int other = columnIndex.get(columnKey(columnU[c] + du, columnV[c] + dv));
                    if (other >= 0) union(parent, c, other);
                }
            }
        }
        // number the parts, order them largest first and keep the cap's worth
        int[] partOf = new int[columns];
        Arrays.fill(partOf, -1);
        int parts = 0;
        int[] counts = new int[Math.max(1, columns)];
        int[] cellPart = new int[n];
        for (int i = 0; i < n; i++) {
            int root = find(parent, cellColumn[i]);
            if (partOf[root] < 0) partOf[root] = parts++;
            cellPart[i] = partOf[root];
            counts[cellPart[i]]++;
        }
        Integer[] bySize = new Integer[parts];
        for (int p = 0; p < parts; p++) bySize[p] = p;
        Arrays.sort(bySize, (a, b) -> Integer.compare(counts[b], counts[a]));
        int kept = Math.min(parts, MAX_PARTS_PER_SHIP);
        int[] rank = new int[parts];
        Arrays.fill(rank, -1);
        for (int r = 0; r < kept; r++) rank[bySize[r]] = r;
        int[] start = new int[kept + 1];
        for (int r = 0; r < kept; r++) start[r + 1] = start[r] + counts[bySize[r]];
        int total = start[kept];
        int[] fill = Arrays.copyOf(start, kept);
        // doubles: shipyard coordinates are around 28 million, where a float can't hold a half block
        // (it rounds them to multiples of 2), which put the shadow up to a block off the ship
        double[] centres = new double[3 * total];
        int size = shape.size;
        double half = size * 0.5;
        for (int i = 0; i < n; i++) {
            int r = rank[cellPart[i]];
            if (r < 0) continue;
            long p = list[i];
            int at = fill[r]++;
            centres[3 * at] = BlockPos.getX(p) * (double) size + half;
            centres[3 * at + 1] = BlockPos.getY(p) * (double) size + half;
            centres[3 * at + 2] = BlockPos.getZ(p) * (double) size + half;
        }
        shape.cells = centres;
        shape.count = total;
        shape.parts = kept;
        shape.partStart = start;
    }

    /** A column's key: its two coordinates across the grouping axis. */
    private static long columnKey(int u, int v) {
        return ((long) u << 32) | (v & 0xFFFFFFFFL);
    }

    /**
     * The ship axis (0 X, 1 Y, 2 Z) nearest world vertical, given each axis' world direction; {@code
     * current} unless another is clearly nearer ({@link #AXIS_HYSTERESIS}).
     */
    private static int verticalAxis(Vector3d ax, Vector3d ay, Vector3d az, int current) {
        double[] up = {
                Math.abs(ax.y) / Math.max(1.0E-12, ax.length()),
                Math.abs(ay.y) / Math.max(1.0E-12, ay.length()),
                Math.abs(az.y) / Math.max(1.0E-12, az.length())};
        int best = up[1] >= up[0] && up[1] >= up[2] ? 1 : (up[0] >= up[2] ? 0 : 2);
        return best != current && up[best] > up[current] + AXIS_HYSTERESIS ? best : current;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra != rb) parent[Math.max(ra, rb)] = Math.min(ra, rb);
    }

    /** A ship's shadow shape: its shadow-casting cells in ship space, grouped by part, and when it may be drawn. */
    private static final class Shape {
        @Nullable
        BoundingBox bounds;
        boolean dirty = true;
        int chunks = -1;
        long nextCheck;
        long readySince = Long.MIN_VALUE;
        long chunksSince = Long.MIN_VALUE;
        long lastSeen;
        long builtAt;
        /** Its shadow-casting cells as packed block positions (in cells of {@link #size} blocks). */
        long[] raw = new long[0];
        /** For each of {@link #raw}: the ship axes it casts along (bit 0 X, 1 Y, 2 Z). */
        byte[] rawMask = new byte[0];
        /** The ship axis its cells are grouped along: 0 X, 1 Y, 2 Z. */
        int axis = 1;
        /** The grouped cells' centres in ship space, part by part. */
        double[] cells = new double[0];
        int count;
        int size = 1;
        int parts;
        int[] partStart = new int[1];

        Shape(long ignoredId) {
        }
    }

    /** The ground under a column: its top, the light over it, when it was found, or none. */
    private record Ground(double top, int light, long time, boolean none) {}
}
