package net.camacraft.camafy.client.vs;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.Locale;

/**
 * Patch {@code ship_sky_light} (0.1.134; Valkyrien Skies 2.4.11): a ship is lit by the sky only as much as the world round
 * it is. A ship's blocks live in the shipyard, far out in the world under an open sky, so the sky light baked into its
 * meshes is the shipyard's: 15 on every outer face wherever the ship is. A ship taken deep underground at noon was drawn
 * as bright as in the open.
 *
 * <p><b>How much sky reaches a ship.</b> Once every four client ticks (each ship on its own tick of the four) the world's
 * sky light is read at up to 5 by 5 by 5 points through the ship's box in the world (the cells the world has there: the
 * ship's own blocks are in the shipyard, so the world at its place is mostly air); points in a full block of the world are
 * left out (a ship sunk into the ground keeps the light of the air it is in), and so are points in water while any point is
 * in air (a ship afloat keeps the open sky; a sunk one takes the water's light); a box that is all solid takes 0. The mean
 * is the ship's sky now; the cap the ship is drawn with moves toward it by at most one level a tick (a ship flown into a
 * cave darkens over about a second; a new ship takes it at once). A ship in the open reads 15 and is drawn as before; a
 * ship half out of a cave mouth reads between; a world without sky light (the Nether) is left alone.
 *
 * <p><b>The draw.</b> The sky part of every light value of the ship's meshes is capped there without building them again:
 * while Valkyrien Skies draws one ship's chunk sections (its {@code renderShipSodium} / {@code renderShip} events, around
 * Embeddium's or the game's own draw of that ship), the lightmap the draw samples is a copy of the game's in which every
 * sky row above the cap holds the row at the cap. So block light (a ship's torches, Colorful Lighting's colours) is the
 * same, light below the cap (a cabin's shade) is the same, and the night still darkens it: the copies are made again from
 * the game's lightmap each time it is updated (once a tick), after every mod's change to it. The copies are 16 by 16
 * textures, one per quarter level in use (at most 60), freed when unused for 20 s. Colorful Lighting's terrain shaders take
 * the sky from the same lightmap and are capped the same. Block entities on a ship (chests, signs, Create's machines drawn
 * by the game) and entities living in the shipyard get the cap on the light value handed to their renderer.
 *
 * <p><b>Not covered.</b> Under a shader pack that works its own lighting out from the light values instead of the
 * lightmap (most do; not tested under one) the copy is bound but not read, so ships look as before there. What Flywheel draws
 * instanced on a ship (Create's kinetic parts, Vanillin's chests) takes its light from Flywheel's own light storage and
 * keeps the shipyard's. Camafy's experimental instanced ships ({@code valkyrienSkies.instancedShips}) are drawn by
 * Flywheel too. Distant Horizons draws no ships.
 *
 * <p>Off ({@code -Dcamafy.shipSkyLight=false}, or {@code disabledPatches = ["ship_sky_light"]}): nothing of this runs and
 * the mixins are left out. {@link #snapshot()} is for the harness ({@code ship_sky}).
 */
public final class ShipSkyLight {
    public static final String PATCH = "ship_sky_light";
    /** A cap at or above this is the open sky: the ship is drawn with the game's own lightmap. */
    private static final float FULL = 14.95f;
    /** The most the cap moves in one tick. */
    private static final float STEP = 1.0f;
    private static final int SAMPLE_EVERY = 4;
    private static final int MAX_STEPS = 5;
    private static final int KEEP_TICKS = 400;

    private static final class ShipLight {
        float cap = 15f;
        float target = 15f;
        boolean sampled;
        int air, wet, solid, unloaded;
    }

    private static final class Variant {
        final DynamicTexture texture = new DynamicTexture(16, 16, false);
        long usedTick;
        boolean built;
    }

    private static final Long2ObjectOpenHashMap<ShipLight> SHIPS = new Long2ObjectOpenHashMap<>();
    private static final Int2ObjectOpenHashMap<Variant> VARIANTS = new Int2ObjectOpenHashMap<>();
    private static final int[] BASE = new int[256];
    private static boolean installed;
    private static boolean baseReady;
    private static volatile boolean anyCapped;
    private static volatile boolean testOff;
    private static WeakReference<ClientLevel> lastLevel = new WeakReference<>(null);
    private static long tick;

    // the ship being drawn
    private static int savedTexture = -1;
    private static int drawingTexture = -1;

    // for the harness
    private static long drawsCapped, drawsPlain, entityCaps, blockEntityCaps, variantsMade;

    private ShipSkyLight() {}

    /** From Camafy's client setup: nothing without Valkyrien Skies or with the patch off. */
    public static void bootstrap(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("valkyrienskies") || !Patches.isOn(PATCH)) return;
        try {
            net.camacraft.camafy.compat.vs.impl.ShipRenderEvents.install();
        } catch (Throwable t) {
            net.camacraft.camafy.Camafy.LOGGER.warn("[Camafy] ship_sky_light: Valkyrien Skies' ship render events can't be heard ({}); ships keep the shipyard's sky light", t.toString());
            return;
        }
        installed = true;
        forgeBus.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) tick();
        });
        forgeBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> forget());
        // a ship's draw that never heard its end (a renderer that threw) leaves no copy bound into the next frame
        forgeBus.addListener((TickEvent.RenderTickEvent event) -> {
            if (event.phase == TickEvent.Phase.START) endShip();
        });
    }

    private static boolean active() {
        return installed && !testOff;
    }

    // ------------------------------------------------------------------ how much sky reaches each ship

    private static void tick() {
        tick++;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !active()) {
            if (!SHIPS.isEmpty()) forget();
            return;
        }
        if (lastLevel.get() != level) {
            SHIPS.clear();
            lastLevel = new WeakReference<>(level);
        }
        boolean sky = level.dimensionType().hasSkyLight();
        LongSet seen = new LongOpenHashSet();
        boolean capped = false;
        java.util.List<ShipRef> ships = new java.util.ArrayList<>();
        Ships.forEachLoaded(level, ships::add);
        for (ShipRef ref : ships) {
            long id = ref.id();
            seen.add(id);
            ShipLight s = SHIPS.get(id);
            if (s == null) SHIPS.put(id, s = new ShipLight());
            if (!sky) {
                s.cap = s.target = 15f;
                continue;
            }
            if (!s.sampled || Math.floorMod(tick + id, SAMPLE_EVERY) == 0) {
                AABB box = ref.worldAabb();
                if (box != null) sample(level, box, s);
            }
            if (!s.sampled) continue;
            float d = s.target - s.cap;
            s.cap = Math.abs(d) <= STEP ? s.target : s.cap + Math.copySign(STEP, d);
            if (s.cap < FULL) {
                capped = true;
                ensureVariant(key(s.cap));
            }
        }
        for (Iterator<Long2ObjectOpenHashMap.Entry<ShipLight>> it = SHIPS.long2ObjectEntrySet().iterator(); it.hasNext(); ) {
            if (!seen.contains(it.next().getLongKey())) it.remove();
        }
        anyCapped = capped;
    }

    private static void sample(ClientLevel level, AABB box, ShipLight s) {
        int nx = steps(box.getXsize()), ny = steps(box.getYsize()), nz = steps(box.getZsize());
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int air = 0, wet = 0, solid = 0, unloaded = 0;
        double sum = 0, wetSum = 0;
        int minY = level.getMinBuildHeight(), maxY = level.getMaxBuildHeight();
        for (int i = 0; i < nx; i++) {
            double x = at(box.minX, box.maxX, i, nx);
            for (int k = 0; k < nz; k++) {
                double z = at(box.minZ, box.maxZ, k, nz);
                int bx = Mth.floor(x), bz = Mth.floor(z);
                LevelChunk chunk = level.getChunkSource().getChunk(bx >> 4, bz >> 4, false);
                for (int j = 0; j < ny; j++) {
                    int by = Mth.floor(at(box.minY, box.maxY, j, ny));
                    if (by >= maxY) {
                        sum += 15;
                        air++;
                        continue;
                    }
                    if (by < minY) {
                        solid++;
                        continue;
                    }
                    if (chunk == null) {
                        unloaded++;
                        continue;
                    }
                    p.set(bx, by, bz);
                    BlockState state = chunk.getBlockState(p);
                    if (state.isSolidRender(level, p)) {
                        solid++;
                        continue;
                    }
                    if (!state.getFluidState().isEmpty()) {
                        // water the hull stands in (a ship afloat): counted only where there is no air at all (a sunk ship)
                        wetSum += level.getBrightness(LightLayer.SKY, p);
                        wet++;
                        continue;
                    }
                    sum += level.getBrightness(LightLayer.SKY, p);
                    air++;
                }
            }
        }
        s.air = air;
        s.wet = wet;
        s.solid = solid;
        s.unloaded = unloaded;
        float target;
        if (air > 0) target = (float) (sum / air);
        else if (wet > 0) target = (float) (wetSum / wet);
        else if (solid > 0) target = 0f;
        else return; // nothing of the world here is loaded yet: as it was
        s.target = Mth.clamp(target, 0f, 15f);
        if (!s.sampled) s.cap = s.target;
        s.sampled = true;
    }

    private static int steps(double size) {
        return Mth.clamp((int) Math.ceil(size / 4.0) + 1, 2, MAX_STEPS);
    }

    /** The {@code i}-th of {@code n} points through [min, max], half a block in from either end where there is room. */
    private static double at(double min, double max, int i, int n) {
        double lo = min + 0.5, hi = max - 0.5;
        if (hi < lo) return (min + max) * 0.5;
        return n <= 1 ? (lo + hi) * 0.5 : lo + (hi - lo) * i / (n - 1);
    }

    private static int key(float cap) {
        return Mth.clamp(Math.round(cap * 4f), 0, 59);
    }

    // ------------------------------------------------------------------ the lightmap copies

    /** The game's lightmap was made again and uploaded (once a tick): the copies in use follow it. Render thread. */
    public static void lightmapUpdated(NativeImage pixels, DynamicTexture gameTexture) {
        if (!active() || pixels == null) return;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) BASE[y * 16 + x] = pixels.getPixelRGBA(x, y);
        baseReady = true;
        if (VARIANTS.isEmpty()) return;
        boolean bound = false;
        for (var it = VARIANTS.int2ObjectEntrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Variant v = e.getValue();
            if (tick - v.usedTick > KEEP_TICKS) {
                v.texture.close();
                it.remove();
                continue;
            }
            build(v, e.getIntKey());
            bound = true;
        }
        // the game's lightmap is the texture bound when it was uploaded: it stays so
        if (bound && gameTexture != null) gameTexture.bind();
    }

    private static void ensureVariant(int key) {
        Variant v = VARIANTS.get(key);
        if (v == null) {
            v = new Variant();
            VARIANTS.put(key, v);
            variantsMade++;
        }
        v.usedTick = tick;
        if (!v.built && baseReady) build(v, key);
    }

    /** Fills a copy: every sky row above the cap holds the game's row at the cap (between two rows where it lies between). */
    private static void build(Variant v, int key) {
        float cap = key / 4f;
        int lo = (int) cap;
        int hi = Math.min(15, lo + 1);
        float f = cap - lo;
        NativeImage img = v.texture.getPixels();
        if (img == null) return;
        for (int sky = 0; sky < 16; sky++) {
            for (int block = 0; block < 16; block++) {
                int c = sky <= cap ? BASE[sky * 16 + block] : mix(BASE[lo * 16 + block], BASE[hi * 16 + block], f);
                img.setPixelRGBA(block, sky, c);
            }
        }
        v.texture.bind();
        // linear and clamped, as the game's lightmap is drawn
        img.upload(0, 0, 0, 0, 0, 16, 16, true, true, false, false);
        v.built = true;
    }

    private static int mix(int a, int b, float f) {
        if (f <= 0f) return a;
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= (Math.round(ca + (cb - ca) * f) & 0xFF) << shift;
        }
        return out;
    }

    // ------------------------------------------------------------------ the draw of one ship (Valkyrien Skies' events)

    /** Valkyrien Skies is about to draw this ship's chunk sections of one layer. Render thread. */
    public static void beginShip(long shipId) {
        if (!active() || drawingTexture >= 0) return;
        ShipLight s = SHIPS.get(shipId);
        if (s == null || s.cap >= FULL) {
            drawsPlain++;
            return;
        }
        Variant v = VARIANTS.get(key(s.cap));
        if (v == null || !v.built) return;
        v.usedTick = tick;
        savedTexture = RenderSystem.getShaderTexture(2);
        drawingTexture = v.texture.getId();
        RenderSystem.setShaderTexture(2, drawingTexture);
        drawsCapped++;
    }

    /** The ship's draw is over: the game's lightmap is back where it was. */
    public static void endShip() {
        if (drawingTexture < 0) return;
        if (RenderSystem.getShaderTexture(2) == drawingTexture) RenderSystem.setShaderTexture(2, savedTexture);
        drawingTexture = -1;
        savedTexture = -1;
    }

    /** The game just turned its lightmap on (a layer's render state): during a ship's draw it is the ship's copy. */
    public static void lightLayerOn() {
        if (drawingTexture >= 0) RenderSystem.setShaderTexture(2, drawingTexture);
    }

    // ------------------------------------------------------------------ block entities and entities in the shipyard

    /** The light a block entity is drawn with, its sky part capped when it stands on a ship that is capped. */
    public static int blockEntityLight(BlockEntity blockEntity, int packed) {
        if (!anyCapped || blockEntity == null || !RenderSystem.isOnRenderThread()) return packed;
        Level level = blockEntity.getLevel();
        if (level == null || !level.isClientSide) return packed;
        BlockPos pos = blockEntity.getBlockPos();
        if (!Ships.inShipyard(level, pos)) return packed;
        int out = capFor(Ships.managing(level, pos), packed);
        if (out != packed) blockEntityCaps++;
        return out;
    }

    /** The light an entity is drawn with, its sky part capped when it lives in a capped ship's shipyard. */
    public static int entityLight(Entity entity, int packed) {
        if (!anyCapped || entity == null || !RenderSystem.isOnRenderThread()) return packed;
        Level level = entity.level();
        if (!level.isClientSide || !Ships.inShipyard(level, entity.getX(), entity.getY(), entity.getZ())) return packed;
        int out = capFor(Ships.managing(entity), packed);
        if (out != packed) entityCaps++;
        return out;
    }

    private static int capFor(ShipRef ref, int packed) {
        if (ref == null) return packed;
        ShipLight s = SHIPS.get(ref.id());
        return s == null || s.cap >= FULL ? packed : capSky(packed, s.cap);
    }

    /**
     * A packed light value with its sky part held at {@code cap}: the game's ({@code block << 4 | sky << 20}, the sky's
     * coordinate 0 to 240) or Colorful Lighting's (its top four bits 8 or more, the sky level in bits 16 to 19).
     */
    public static int capSky(int packed, float cap) {
        if ((packed >>> 28) >= 8) {
            int sky = (packed >>> 16) & 0xF;
            int c = Mth.clamp(Math.round(cap), 0, 15);
            return sky > c ? (packed & ~(0xF << 16)) | (c << 16) : packed;
        }
        int coord = (packed >>> 16) & 0xFFFF;
        int c = Mth.clamp(Math.round(cap * 16f), 0, 240);
        return coord > c ? (packed & 0xFFFF) | (c << 16) : packed;
    }

    // ------------------------------------------------------------------ state

    private static void forget() {
        SHIPS.clear();
        anyCapped = false;
    }

    /** The harness's switch: true draws every ship as before (the caps are still worked out). */
    public static void setTestOff(boolean off) {
        testOff = off;
        if (off) anyCapped = false;
    }

    /** One line of state for the harness: each ship's cap and target, the draws, the copies. */
    public static String snapshot() {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "installed=%s testOff=%s anyCapped=%s baseReady=%s variants=%d made=%d drawsCapped=%d drawsPlain=%d blockEntityCaps=%d entityCaps=%d",
                installed, testOff, anyCapped, baseReady, VARIANTS.size(), variantsMade, drawsCapped, drawsPlain, blockEntityCaps, entityCaps));
        for (var e : SHIPS.long2ObjectEntrySet()) {
            ShipLight s = e.getValue();
            out.append(String.format(Locale.ROOT, "; ship %d cap=%.2f target=%.2f air=%d wet=%d solid=%d unloaded=%d", e.getLongKey(), s.cap, s.target, s.air, s.wet, s.solid, s.unloaded));
        }
        return out.toString();
    }

    /** The cap a ship is drawn with now (15: the open sky, or not known). */
    public static float capOf(long shipId) {
        ShipLight s = SHIPS.get(shipId);
        return s == null ? 15f : s.cap;
    }

    /** Draws made with a copy, and with the game's own lightmap (since the start). */
    public static long drawsCapped() {
        return drawsCapped;
    }

    public static long drawsPlain() {
        return drawsPlain;
    }
}
