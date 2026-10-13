package net.camacraft.camafy.client.vs;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * Ships drawn by Valkyrien Skies take the colours of the biome they are in ({@code valkyrienSkies.shipsTakeWorldBiome} in
 * camafy-client.toml; {@code -Dcamafy.shipBiomes=false} forces it off for a run).
 *
 * <p>The owner (2026-10-12): "I brought a grass block into a swamp biome and it never got the swamp tinting ... I'm
 * wondering if this feature could be implemented for the non-instanced valkyrien skies ships ... with normal ships, they
 * typically have biome tint relative to which biome the shipyard is for the blocks placed." A ship's blocks live in the
 * shipyard, and Valkyrien Skies' draw meshes them as chunk sections there: Embeddium (and vanilla) colour grass, leaves,
 * vines and water by the biomes stored in those chunks, the shipyard's, wherever the ship flies. (Instanced ships took
 * their place's colours since 0.1.36, but a ship is instanced only in a family of eight identical ones: the owner's
 * single grass ship never was.)
 *
 * <p>Here this client's copy of a ship's shipyard chunks is given the biome under the ship in the world: looked up once
 * a second per ship (the biome cell at its centre, unfuzzed, so a ship hovering on a border doesn't flicker), and when
 * it changes the new biome sweeps across the ship's chunks along the shipyard's x axis in four steps a quarter second
 * apart, each step re-meshing the ship's sections (Embeddium blends neighbouring cells, so the edge of the sweep is
 * soft). The chunks are written past the ship's blocks by {@link #MARGIN} so the blending at its edges reads the same
 * biome (a chunk the server never sent stays as it is: Embeddium takes plains there). A chunk the server sends again
 * arrives with the shipyard's biome and is written again within a second. The server's chunks are never touched: this
 * is the client's colouring only (the shipyard's biome is nothing to gameplay on a ship). Switched off, every ship gets
 * back the shipyard biome it had.
 *
 * <p>Cost: a look-up per ship a second, and on a change the ship's sections re-meshed four times (a ship crossing into
 * another biome; nothing while it stays in one). Client thread only (Embeddium copies sections on it too).
 *
 * @since 0.1.38
 */
public final class ShipBiomes {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipBiomes"));
    /** The work runs every this many client ticks. */
    private static final int TICK_STRIDE = 5;
    /** Strides between looks at one ship's biome (a second). */
    private static final int CHECK_STRIDES = 4;
    /** Steps of a sweep, one per stride. */
    private static final int SWEEP_STEPS = 4;
    /**
     * Blocks past the ship's blocks whose biome is written too: biome blending reads up to seven blocks out (Embeddium
     * and vanilla, at the widest setting) and the biome look-up's fuzz a cell further.
     */
    private static final int MARGIN = 12;

    private static final class Tracked {
        /** The shipyard's biome where the ship is, read before the first write (put back when switched off). */
        @Nullable Holder<Biome> original;
        /** What this client's copy of the ship's chunks carries now (all of it), or null before the first write. */
        @Nullable Holder<Biome> applied;
        /** A sweep from {@code from} to {@code to}: steps done (1..SWEEP_STEPS), 0 when none runs. */
        @Nullable Holder<Biome> from, to;
        int step;
        /** The chunks (inclusive) and sections (inclusive) written. */
        int cx0, cz0, cx1, cz1, sy0, sy1;
    }

    private static final Long2ObjectOpenHashMap<Tracked> SHIPS = new Long2ObjectOpenHashMap<>();
    private static ClientLevel level;
    private static int ticks;
    private static boolean wasOn;
    private static boolean broken;
    private static volatile int writes;

    private ShipBiomes() {}

    /** Called once from Camafy's client setup. */
    public static void bootstrap(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("valkyrienskies")) return;
        forgeBus.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) tick();
        });
    }

    /** Sections written so far (for the harness). */
    public static int writes() {
        return writes;
    }

    private static void tick() {
        ClientLevel in = Minecraft.getInstance().level;
        if (in != level) {
            SHIPS.clear();
            level = in;
        }
        if (in == null || broken || ++ticks % TICK_STRIDE != 0) return;
        try {
            boolean on = !FORCED_OFF && CamafyClientConfig.shipsTakeWorldBiome();
            if (!on) {
                if (wasOn) putBack(in);
                wasOn = false;
                return;
            }
            wasOn = true;
            LongSet seen = new LongOpenHashSet();
            int stride = ticks / TICK_STRIDE;
            Ships.forEachLoaded(in, ship -> {
                seen.add(ship.id());
                look(in, ship, stride);
            });
            SHIPS.long2ObjectEntrySet().removeIf(e -> !seen.contains(e.getLongKey()));
        } catch (Throwable t) {
            broken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:ship-biomes",
                    "Camafy stops giving ships their world biome's colours (valkyrienSkies.shipsTakeWorldBiome) after an error: {}", t.toString());
        }
    }

    private static void look(ClientLevel in, ShipRef ship, int stride) {
        long id = ship.id();
        Tracked t = SHIPS.get(id);
        if (t != null && t.step > 0) {
            step(in, t);
            return;
        }
        if (t != null && t.applied != null && (stride + id) % CHECK_STRIDES != 0) return;
        BoundingBox box = ship.shipyardBlocks();
        Vec3 at = ship.position();
        if (box == null || at == null) return;
        int wx = Mth.floor(at.x), wz = Mth.floor(at.z);
        if (!in.hasChunk(SectionPos.blockToSectionCoord(wx), SectionPos.blockToSectionCoord(wz))) return;
        int wy = Mth.clamp(Mth.floor(at.y), in.getMinBuildHeight(), in.getMaxBuildHeight() - 1);
        Holder<Biome> here = in.getNoiseBiome(QuartPos.fromBlock(wx), QuartPos.fromBlock(wy), QuartPos.fromBlock(wz));
        if (t == null) {
            t = new Tracked();
            SHIPS.put(id, t);
        }
        range(in, t, box);
        if (t.original == null) t.original = carried(in, t);
        if (t.original == null) return; // its chunks aren't here yet
        if (t.applied == null) {
            // first sight (joining, coming into view): at once, no sweep
            write(in, t, here, here, 1);
            t.applied = here;
        } else if (!here.equals(t.applied)) {
            t.from = t.applied;
            t.to = here;
            t.step = 0;
            step(in, t);
        } else if (!carriedEverywhere(in, t, here)) {
            // a chunk sent again by the server carries the shipyard's biome
            write(in, t, here, here, 1);
        }
    }

    /** The next step of a sweep. */
    private static void step(ClientLevel in, Tracked t) {
        t.step++;
        write(in, t, t.from, t.to, t.step);
        if (t.step >= SWEEP_STEPS) {
            t.applied = t.to;
            t.step = 0;
            t.from = t.to = null;
        }
    }

    /** The chunks and sections a ship's blocks are in, {@link #MARGIN} blocks out. */
    private static void range(ClientLevel in, Tracked t, BoundingBox box) {
        t.cx0 = SectionPos.blockToSectionCoord(box.minX() - MARGIN);
        t.cz0 = SectionPos.blockToSectionCoord(box.minZ() - MARGIN);
        t.cx1 = SectionPos.blockToSectionCoord(box.maxX() + MARGIN);
        t.cz1 = SectionPos.blockToSectionCoord(box.maxZ() + MARGIN);
        t.sy0 = Math.max(in.getMinSection(), SectionPos.blockToSectionCoord(box.minY()) - 1);
        t.sy1 = Math.min(in.getMaxSection() - 1, SectionPos.blockToSectionCoord(box.maxY()) + 1);
    }

    /** The biome this client's copy carries at the ship (the first of its chunks here, lowest section), or null if none is. */
    private static @Nullable Holder<Biome> carried(ClientLevel in, Tracked t) {
        int qy = QuartPos.fromSection(Math.min(t.sy1, t.sy0 + 1));
        for (int cx = t.cx0; cx <= t.cx1; cx++) {
            for (int cz = t.cz0; cz <= t.cz1; cz++) {
                LevelChunk chunk = in.getChunkSource().getChunk(cx, cz, false);
                if (chunk == null || chunk.isEmpty()) continue;
                return chunk.getNoiseBiome(QuartPos.fromSection(cx) + 2, qy, QuartPos.fromSection(cz) + 2);
            }
        }
        return null;
    }

    /** Whether every chunk of the ship here carries {@code biome} (a chunk the server sent again doesn't). */
    private static boolean carriedEverywhere(ClientLevel in, Tracked t, Holder<Biome> biome) {
        int qy = QuartPos.fromSection(Math.min(t.sy1, t.sy0 + 1));
        for (int cx = t.cx0; cx <= t.cx1; cx++) {
            for (int cz = t.cz0; cz <= t.cz1; cz++) {
                LevelChunk chunk = in.getChunkSource().getChunk(cx, cz, false);
                if (chunk == null || chunk.isEmpty()) continue;
                if (!biome.equals(chunk.getNoiseBiome(QuartPos.fromSection(cx) + 2, qy, QuartPos.fromSection(cz) + 2))) return false;
            }
        }
        return true;
    }

    /**
     * Writes {@code to} into the ship's sections where the sweep has reached ({@code step} of {@link #SWEEP_STEPS} of the
     * way along x), {@code from} elsewhere, then has those sections meshed again.
     */
    private static void write(ClientLevel in, Tracked t, Holder<Biome> from, Holder<Biome> to, int step) {
        int qx0 = QuartPos.fromSection(t.cx0), span = (t.cx1 - t.cx0 + 1) * 4;
        int reach = step >= SWEEP_STEPS ? Integer.MAX_VALUE : qx0 + span * step / SWEEP_STEPS;
        var renderer = Minecraft.getInstance().levelRenderer;
        boolean any = false;
        for (int cx = t.cx0; cx <= t.cx1; cx++) {
            for (int cz = t.cz0; cz <= t.cz1; cz++) {
                LevelChunk chunk = in.getChunkSource().getChunk(cx, cz, false);
                if (chunk == null || chunk.isEmpty()) continue;
                for (int sy = t.sy0; sy <= t.sy1; sy++) {
                    int index = in.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= chunk.getSections().length) continue;
                    LevelChunkSection section = chunk.getSection(index);
                    section.fillBiomesFromNoise((qx, qy, qz, sampler) -> qx < reach ? to : from, null,
                            QuartPos.fromSection(cx), QuartPos.fromSection(sy), QuartPos.fromSection(cz));
                    renderer.setSectionDirty(cx, sy, cz);
                    writes++;
                    any = true;
                }
            }
        }
        // vanilla's per-chunk colour caches (its own renderer, particles) read the biomes again
        if (any) in.clearTintCaches();
    }

    /** Switched off: every ship gets back the shipyard's biome. */
    private static void putBack(ClientLevel in) {
        for (Tracked t : SHIPS.values()) {
            if (t.original != null && t.applied != null) write(in, t, t.original, t.original, SWEEP_STEPS);
        }
        SHIPS.clear();
    }
}
