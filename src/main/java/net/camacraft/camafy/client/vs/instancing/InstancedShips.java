package net.camacraft.camafy.client.vs.instancing;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.client.render.FlywheelLightSections;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * EXPERIMENTAL ({@code valkyrienSkies.instancedShips} in {@code camafy-client.toml}): Valkyrien Skies ships made of exactly
 * the same blocks are drawn as instances of one Flywheel model, one instanced draw for the whole family, instead of each
 * ship's own chunk meshes drawn one ship at a time.
 *
 * <p><b>How.</b> Each client tick the loaded ships are looked at (a few per tick): a ship whose shipyard chunks are all here
 * is read into its canonical form ({@link ShipContent}: block states relative to the lowest corner of the box its blocks
 * fill). Ships with equal forms (hash, then compared) make a <i>family</i>. A family of {@code instancedShipsMinFamily}
 * ships or more gets one Flywheel model, baked once from the form through vanilla's block renderers ({@code ShipModels}:
 * faces between the ship's blocks culled, liquids and translucent blocks included, shaded in the ship's own frame), and
 * each of its ships becomes one instance of it whose
 * matrix is the ship's interpolated ship-to-world transform, composed in doubles relative to Flywheel's render origin (the
 * model lives near its own origin: shipyard coordinates never reach a float). While a ship is drawn that way, Valkyrien
 * Skies' own draw of its chunk sections is skipped ({@code SodiumCompatInstancedShipsMixin}); Embeddium still builds those
 * sections, so the ship is back on Valkyrien Skies' path the frame it leaves its family.
 *
 * <p><b>Light.</b> Every fragment of an instance takes its own ship's light: the light of the shipyard cells that
 * ship's blocks stand in, read to the block from the ship's corner in the shipyard that each instance carries
 * ({@code ShipInstance}, {@code camafy:light/shipyard.glsl}; the shipyard sections of the family's ships are handed to
 * Flywheel as shader-light sections). That is the light Valkyrien Skies' own draw of the ship bakes into its chunk
 * meshes, so a ship looks the same in a family and out of it: its own lamps, its own roof's shade, and whatever Lively
 * Lighting puts into its shipyard for the world's lamps and held lights round it. (0.1.31 and 0.1.32 sampled the
 * WORLD's light where the ship is instead: under a held torch an instanced ship stayed near black while the ship next
 * to it that had just left the family, drawn by Valkyrien Skies again, was lit, "full bright" by comparison.) The
 * ship's own light sources are also baked into the model's vertex light, as a floor.
 *
 * <p><b>Biome tints</b> (0.1.36, {@code valkyrienSkies.instancedShipsBiomeTint}). Blocks tinted by the biome's grass,
 * foliage or water colour are baked white into meshes of their own ({@code ShipModels}), and each instance carries its
 * ship's three colours: those of the biome at the ship's place in the world, looked up once a second and eased over
 * about two seconds when they change, so a family's ships each show their own biome and a ship flown into another fades
 * into its colours. Switched off, every ship takes the colours of its place in the shipyard, as Valkyrien Skies' own
 * draw does (a ship out of its family, drawn by Valkyrien Skies, always does).
 *
 * <p><b>Leaving a family.</b> Any change of a visible block in a ship ({@code ClientLevelInstancedShipsMixin}), a chunk
 * of it going, or the ship unloading takes it out at once; it is read again a second after its last change and
 * rejoins, or founds, a family. Block entities are untouched: they draw as before, whatever draws the blocks.
 *
 * <p><b>Standing down.</b> Without Flywheel 1.0, Embeddium and Valkyrien Skies 2.4.11 the mixins don't apply and nothing
 * here runs. With Flywheel's backend off (the {@code flywheel:off} backend, a shader pack) nothing is instanced and
 * Valkyrien Skies draws every ship; the same after any error here (logged once, off for the session), and whenever
 * Flywheel hasn't drawn a frame for a second.
 *
 * <p>Only {@code FlywheelShips} and {@code ShipModels} name Flywheel's classes; they are loaded only with Flywheel present.
 *
 * @since 0.1.31
 */
public final class InstancedShips {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    /** {@code -Dcamafy.debugInstancedShips=true}: every ship joining or leaving a family, and why, in the log. */
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugInstancedShips");
    /** {@code -Dcamafy.instancedShips=false}: off whatever the config says (a test run that must see Valkyrien Skies' own drawing). */
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.instancedShips"));
    /** {@code -Dcamafy.instancedShipsOldCrowding=true}: 0.1.37's crowding (world entities, a gap in Flywheel's set) for an A/B. */
    private static final boolean OLD_CROWDING = Boolean.getBoolean("camafy.instancedShipsOldCrowding");

    /** Ticks a ship is left alone after it appears or changes before it is read (a second). */
    static final int QUIET_TICKS = 20;
    /** Ticks before a ship whose chunks aren't all here yet is tried again. */
    private static final int RETRY_TICKS = 20;
    /** Ticks between a ship joining a family and its instance being shown (its light sections reach Flywheel meanwhile). */
    static final int SHOW_DELAY_TICKS = 4;
    /** The most time a tick spends reading ships, nanoseconds. */
    private static final long READ_BUDGET_NANOS = 2_000_000L;
    /** A member is read again and compared this often, one ship at a time (a missed change is caught here). */
    private static final int VERIFY_EVERY_TICKS = 5;
    /**
     * How far past a ship's box in the shipyard its light sections reach, blocks: a face reads the cell in front of it,
     * and that cell's neighbours from the same section's own border copies.
     */
    private static final int LIGHT_MARGIN = 1;
    /**
     * How far past a ship's box its light shader reads, blocks: the cell a face's fragment floors into (one past an outer
     * face) and that cell's neighbours (smooth light and ambient occlusion read the 3x3x3 round it).
     */
    private static final int READ_MARGIN = 2;
    /**
     * Within this many blocks of a ship's box in the shipyard, an entity (a Create contraption on its deck reads the same
     * light sections, further out) makes Flywheel collect the ship's light sections whole.
     */
    private static final int CROWD_MARGIN = 16;
    /** With no frame from Flywheel for this long, Valkyrien Skies draws every ship (nanoseconds). */
    private static final long STALE_FRAME_NANOS = 1_000_000_000L;
    /** Ticks between looks at the biome under a ship (each ship on its own phase, so the looks spread out). */
    private static final int TINT_EVERY_TICKS = 20;
    /** How much of the way to its biome's colours a ship's tint moves each tick: 1 - e^(-1/30), about two seconds to settle. */
    private static final float TINT_EASE = 0.0328F;

    private enum State {
        /** Waiting to be read (at {@code readAt}). */
        PENDING,
        /** In a family (which may be too small to be instanced). */
        MEMBER,
        /** Can't be instanced as it is; read again only after it changes. */
        UNSUITABLE
    }

    private static final class Tracked {
        final long id;
        State state = State.PENDING;
        long readAt;
        @Nullable Family family;
        int minX, minY, minZ;
        long joinedTick;
        /** The tint drawn now, eased (grass, foliage, water; r g b each, 0..255), or null before the first look. */
        @Nullable float[] tint;
        /** The colours of the biome last looked up (grass, foliage, water as 0xRRGGBB). */
        final int[] tintTarget = new int[3];
        /** Where the ship's tints go in the published view (the renderer reads them from there every frame). */
        @Nullable FamilyView view;
        int viewIndex;
        /** Whether an entity is in or by the ship in the shipyard (looked at once a second): its light is collected whole. */
        boolean crowded;

        Tracked(long id, long readAt) {
            this.id = id;
            this.readAt = readAt;
        }
    }

    static final class Family {
        final int id;
        final ShipContent content;
        final LongArrayList members = new LongArrayList();
        /** The Flywheel models ({@code ShipModels.Baked}: solid, translucent), baked when the family is big enough. */
        @Nullable Object model;
        boolean bakeFailed;

        Family(int id, ShipContent content) {
            this.id = id;
            this.content = content;
        }
    }

    /**
     * One family as the renderer sees it, replaced whole; only {@code tints} (grass, foliage, water as 0xRRGGBB, three per
     * ship) is written in place every tick while a ship's colours ease (a frame may see one ship's three a tick apart).
     */
    public record FamilyView(int id, Object model, long[] ships, int[] mins, long[] joinedTicks, int[] tints, int sizeX, int sizeY, int sizeZ) {
    }

    /** What the renderer draws from: the families big enough to instance, with their models baked. */
    public record View(@Nullable ClientLevel level, FamilyView[] families, long tick) {
        static final View EMPTY = new View(null, new FamilyView[0], 0L);
    }

    /** The renderer side (Flywheel); present only with Flywheel loaded. */
    public interface Renderer {
        /** Keeps the effect that draws the families attached to the level's visualization (or detached, when not wanted). */
        void attach(ClientLevel level, boolean wanted);

        /** Whether Flywheel is visualizing this level right now (its backend is on). */
        boolean live(ClientLevel level);

        /** Bakes a family's model; {@code ref*} is where one of its ships' boxes starts in the shipyard (for biome tints). */
        Object bake(ShipContent content, ClientLevel level, int refX, int refY, int refZ);

        /** The light sections the instances read: the shipyard sections of the ships drawn. */
        void lightSections(LongSet sections);

        /** A family's models, mesh by mesh in draw order (for debugging and tests). */
        String describe(Object model);
    }

    private static final Long2ObjectOpenHashMap<Tracked> SHIPS = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<List<Family>> FAMILIES = new Long2ObjectOpenHashMap<>();
    /** Ships whose instance is being drawn: Valkyrien Skies' own draw of them is skipped. */
    private static final LongSet HIDDEN = LongSets.synchronize(new LongOpenHashSet());

    private static volatile View view = View.EMPTY;
    private static volatile long lastFrameNanos;
    private static @Nullable Renderer renderer;
    private static boolean rendererLooked;
    private static boolean failed;
    private static @Nullable ClientLevel level;
    private static long ticks;
    private static int nextFamilyId = 1;
    private static boolean viewDirty;
    private static LongSet lastSections = new LongOpenHashSet();
    private static Long2LongMap lastPartial = new Long2LongOpenHashMap();
    private static int verifyCursor;

    // debug counters (render thread writes, anyone reads)
    private static volatile long vsDraws;
    private static volatile long vsDrawsSkipped;
    private static volatile long lastTickNanos;
    private static volatile long lastBakeNanos;
    private static volatile int bakes;
    private static volatile long noPoses;

    private InstancedShips() {
    }

    public static void bootstrap(IEventBus forgeBus) {
        forgeBus.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) clientTick();
        });
    }

    // ---- what the mixins ask ------------------------------------------------------------------------------------

    /**
     * Whether Valkyrien Skies should skip drawing this ship's chunk sections this frame: its instance is being drawn.
     * Called for every ship and render pass ({@code SodiumCompatInstancedShipsMixin}).
     */
    public static boolean skipVsDraw(long shipId) {
        vsDraws++;
        if (HIDDEN.isEmpty() || !HIDDEN.contains(shipId)) return false;
        if (System.nanoTime() - lastFrameNanos > STALE_FRAME_NANOS) return false; // Flywheel stopped drawing
        vsDrawsSkipped++;
        return true;
    }

    /**
     * A block changed on the client ({@code ClientLevelInstancedShipsMixin}): its ship leaves its family at once. A
     * change between blocks nothing is drawn for (air, light blocks: Lively Lighting moves those about inside ships all
     * the time) is none.
     */
    public static void blockChanged(ClientLevel in, BlockPos pos, BlockState oldState, BlockState newState) {
        if (SHIPS.isEmpty() || in != level) return;
        if ((oldState.isAir() || ShipContent.invisible(oldState)) && (newState.isAir() || ShipContent.invisible(newState))) return;
        try {
            if (!Ships.inShipyard(in, pos)) return;
            ShipRef ship = Ships.managing(in, pos);
            if (ship == null) return;
            Tracked t = SHIPS.get(ship.id());
            if (t != null) changed(t, "a block changed at " + pos.toShortString());
        } catch (Throwable e) {
            fail(e);
        }
    }

    // ---- the renderer's side ------------------------------------------------------------------------------------

    /** What to draw now. */
    public static View view() {
        return view;
    }

    /** The renderer drew (or planned) a frame: Valkyrien Skies' draws of hidden ships stay skipped. */
    public static void frame() {
        lastFrameNanos = System.nanoTime();
    }

    /** The renderer now draws this ship's instance (or no longer does). */
    public static void hidden(long shipId, boolean hidden) {
        if (hidden) HIDDEN.add(shipId);
        else HIDDEN.remove(shipId);
    }

    /** The renderer found no pose for a ship of a family this frame (debug: counted, logged now and then). */
    public static void noPose(long shipId) {
        long n = ++noPoses;
        if (DEBUG && (n & (n - 1)) == 0) LOGGER.info("[Camafy] instanced ships: no render pose for ship {} ({} times so far)", shipId, n);
    }

    public static long noPoses() {
        return noPoses;
    }

    /** The renderer draws nothing any more (its visual was deleted): Valkyrien Skies draws every ship. */
    public static void nothingDrawn() {
        HIDDEN.clear();
    }

    /** The module can't work with what is installed (the renderer says why): logged once, off until the game restarts. */
    public static void standDown(String why) {
        if (!failed) {
            failed = true;
            LOGGER.warn("Camafy: instanced ships are off for this session; Valkyrien Skies draws every ship ({})", why);
        }
        HIDDEN.clear();
        view = View.EMPTY;
    }

    /** Something went wrong in here: logged once, and the module is off until the game restarts. */
    public static void fail(Throwable t) {
        if (!failed) {
            failed = true;
            LOGGER.error("Camafy: instanced ships failed and are off for this session; Valkyrien Skies draws every ship", t);
        }
        HIDDEN.clear();
        view = View.EMPTY;
    }

    // ---- debug ----------------------------------------------------------------------------------------------------

    /** Families that are being instanced right now (big enough, model baked). */
    public static int instancedFamilies() {
        return view.families.length;
    }

    /** All families, instanced or not (a family is one or more ships with the same blocks). */
    public static int families() {
        int n = 0;
        for (List<Family> list : FAMILIES.values()) n += list.size();
        return n;
    }

    /** Ships whose instance is drawn in place of Valkyrien Skies' own draw. */
    public static int hiddenShips() {
        return HIDDEN.size();
    }

    /** Whether this ship's instance is drawn in place of Valkyrien Skies' own draw. */
    public static boolean isHidden(long shipId) {
        return HIDDEN.contains(shipId);
    }

    public static int trackedShips() {
        return SHIPS.size();
    }

    /** Per instanced family: its ship count and its models' meshes in draw order (for debugging and tests). */
    public static List<String> debugFamilyModels() {
        List<String> out = new ArrayList<>();
        Renderer r = renderer;
        for (FamilyView f : view.families) out.add(f.ships.length + " ships: " + (r == null ? "?" : r.describe(f.model)));
        return out;
    }

    /** Ship draws Valkyrien Skies' path was asked for since start (one per ship per render pass per frame). */
    public static long vsDraws() {
        return vsDraws;
    }

    /** How many of those were skipped. */
    public static long vsDrawsSkipped() {
        return vsDrawsSkipped;
    }

    public static long lastTickNanos() {
        return lastTickNanos;
    }

    public static long lastBakeNanos() {
        return lastBakeNanos;
    }

    public static int bakes() {
        return bakes;
    }

    public static boolean failed() {
        return failed;
    }

    /** Whether the module is doing anything right now (switch on, Flywheel live, no failure). */
    public static boolean active() {
        Renderer r = renderer;
        ClientLevel l = level;
        return !failed && !FORCED_OFF && r != null && l != null && CamafyClientConfig.instancedShips() && r.live(l);
    }

    // ---- the tick -------------------------------------------------------------------------------------------------

    private static void clientTick() {
        if (failed) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel now = mc.level;
        try {
            Renderer r = renderer();
            if (r == null) return;
            if (now != level) {
                reset();
                level = now;
            }
            if (now == null) return;
            boolean wanted = !FORCED_OFF && CamafyClientConfig.instancedShips() && Ships.available();
            r.attach(now, wanted);
            if (!wanted || !r.live(now)) {
                if (!SHIPS.isEmpty() || view.families.length != 0) {
                    ClientLevel keep = level;
                    reset();
                    level = keep;
                }
                return;
            }
            long start = System.nanoTime();
            ticks++;
            track(now);
            read(now, start);
            verify(now);
            bake(now, r);
            if (viewDirty) publish();
            tints(now);
            if ((ticks & 1) == 0) lightSections(now, r);
            lastTickNanos = System.nanoTime() - start;
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static @Nullable Renderer renderer() {
        if (!rendererLooked) {
            rendererLooked = true;
            if (ModList.get().isLoaded("flywheel") && ModList.get().isLoaded("valkyrienskies") && ModList.get().isLoaded("embeddium")) {
                try {
                    renderer = (Renderer) Class.forName("net.camacraft.camafy.client.vs.instancing.FlywheelShips")
                            .getDeclaredConstructor().newInstance();
                } catch (Throwable t) {
                    LOGGER.warn("Camafy: instanced ships are off: Flywheel's API isn't the one they were written for ({})", t.toString());
                }
            }
        }
        return renderer;
    }

    private static void reset() {
        SHIPS.clear();
        FAMILIES.clear();
        HIDDEN.clear();
        view = View.EMPTY;
        viewDirty = false;
        lastSections = new LongOpenHashSet();
        lastPartial = new Long2LongOpenHashMap();
        FlywheelLightSections.partialBoxes(new Long2LongOpenHashMap());
        level = null;
        Renderer r = renderer;
        if (r != null) r.lightSections(new LongOpenHashSet());
    }

    /** New ships are tracked, unloaded ones forgotten. */
    private static void track(ClientLevel in) {
        if ((ticks % 5) != 0 && !SHIPS.isEmpty()) return;
        LongSet loaded = Ships.loadedIds(in);
        for (long id : loaded) {
            if (!SHIPS.containsKey(id)) SHIPS.put(id, new Tracked(id, ticks + QUIET_TICKS));
        }
        if (SHIPS.size() != loaded.size()) {
            var it = SHIPS.long2ObjectEntrySet().fastIterator();
            while (it.hasNext()) {
                Long2ObjectMap.Entry<Tracked> e = it.next();
                if (loaded.contains(e.getLongKey())) continue;
                if (DEBUG) LOGGER.info("[Camafy] instanced ships: ship {} unloaded", e.getLongKey());
                leave(e.getValue());
                it.remove();
            }
        }
    }

    /** Reads the ships that are due, within the tick's budget, and puts each into its family. */
    private static void read(ClientLevel in, long start) {
        for (Tracked t : SHIPS.values()) {
            if (t.state != State.PENDING || t.readAt > ticks) continue;
            if (System.nanoTime() - start > READ_BUDGET_NANOS) break;
            ShipRef ship = ShipRef.of(in, t.id);
            BoundingBox box = ship.shipyardBlocks();
            if (box == null) {
                t.readAt = ticks + RETRY_TICKS;
                if (DEBUG) LOGGER.info("[Camafy] instanced ships: ship {} has no box yet, again in a second", t.id);
                continue;
            }
            ShipContent.Read read = ShipContent.read(in, box);
            if (read.content() == null) {
                if (read.failure() == ShipContent.Failure.RETRY) t.readAt = ticks + RETRY_TICKS;
                else t.state = State.UNSUITABLE;
                if (DEBUG) LOGGER.info("[Camafy] instanced ships: ship {} not read ({}), box {}", t.id, read.failure(), box);
                continue;
            }
            join(t, read.content(), box);
        }
    }

    private static void join(Tracked t, ShipContent content, BoundingBox box) {
        List<Family> sameHash = FAMILIES.computeIfAbsent(content.hash, h -> new ArrayList<>(1));
        Family family = null;
        for (Family f : sameHash) {
            if (f.content.sameAs(content)) {
                family = f;
                break;
            }
        }
        if (family == null) {
            family = new Family(nextFamilyId++, content);
            sameHash.add(family);
        }
        family.members.add(t.id);
        t.family = family;
        t.state = State.MEMBER;
        t.minX = content.minX;
        t.minY = content.minY;
        t.minZ = content.minZ;
        t.joinedTick = ticks;
        t.tint = null;
        ClientLevel in = level;
        if (in != null) {
            sampleTint(t, ShipRef.of(in, t.id), in);
            t.crowded = crowded(in, t);
        }
        viewDirty = true;
        if (DEBUG) {
            LOGGER.info("[Camafy] instanced ships: ship {} joins family {} ({} ships, {}x{}x{}, {} blocks, hash {})", t.id, family.id,
                    family.members.size(), content.sizeX, content.sizeY, content.sizeZ, content.blocks, Long.toHexString(content.hash));
        }
    }

    /** Takes a ship out of its family (the family goes when it was the last). */
    private static void leave(Tracked t) {
        Family family = t.family;
        if (family == null) return;
        t.family = null;
        t.view = null;
        family.members.rem(t.id);
        HIDDEN.remove(t.id);
        if (family.members.isEmpty()) {
            List<Family> sameHash = FAMILIES.get(family.content.hash);
            if (sameHash != null) {
                sameHash.remove(family);
                if (sameHash.isEmpty()) FAMILIES.remove(family.content.hash);
            }
            family.model = null;
        }
        viewDirty = true;
    }

    /** A ship's blocks changed: out of its family now, read again after the quiet time. */
    private static void changed(Tracked t, String why) {
        boolean wasMember = t.state == State.MEMBER;
        if (DEBUG && wasMember) LOGGER.info("[Camafy] instanced ships: ship {} leaves family {}: {}", t.id, t.family == null ? -1 : t.family.id, why);
        leave(t);
        t.state = State.PENDING;
        t.readAt = ticks + QUIET_TICKS;
        // the renderer may plan a frame before the next tick: it must not see the ship in its family
        if (wasMember) publish();
    }

    /** One member a few ticks: its box, then its blocks, against what it joined with (a change the hook missed). */
    private static void verify(ClientLevel in) {
        if ((ticks % VERIFY_EVERY_TICKS) != 0 || SHIPS.isEmpty()) return;
        // the n-th member in iteration order, moving on by one each time
        int index = 0;
        int target = verifyCursor++;
        Tracked pick = null;
        int members = 0;
        for (Tracked t : SHIPS.values()) {
            if (t.state != State.MEMBER) continue;
            members++;
        }
        if (members == 0) return;
        target %= members;
        for (Tracked t : SHIPS.values()) {
            if (t.state != State.MEMBER) continue;
            if (index++ == target) {
                pick = t;
                break;
            }
        }
        if (pick == null || pick.family == null) return;
        BoundingBox box = ShipRef.of(in, pick.id).shipyardBlocks();
        if (box == null) {
            changed(pick, "it has no blocks any more");
            return;
        }
        ShipContent.Read read = ShipContent.read(in, box);
        ShipContent now = read.content();
        if (now == null) changed(pick, "it can't be read any more (" + read.failure() + ")");
        else if (!now.sameAs(pick.family.content)) changed(pick, "its blocks differ from what it joined with");
        else if (now.minX != pick.minX || now.minY != pick.minY || now.minZ != pick.minZ) changed(pick, "its blocks moved in the shipyard");
    }

    /** Bakes the model of one family that has grown big enough (one a tick: a bake takes a while). */
    private static void bake(ClientLevel in, Renderer r) {
        int min = CamafyClientConfig.instancedShipsMinFamily();
        for (List<Family> list : FAMILIES.values()) {
            for (Family f : list) {
                if (f.model != null || f.bakeFailed || f.members.size() < min) continue;
                Tracked ref = SHIPS.get(f.members.getLong(0));
                if (ref == null) continue;
                long start = System.nanoTime();
                try {
                    f.model = r.bake(f.content, in, ref.minX, ref.minY, ref.minZ);
                } catch (Throwable t) {
                    f.bakeFailed = true;
                    LOGGER.warn("Camafy: couldn't bake the model of {} identical ships ({} blocks); Valkyrien Skies draws them: {}",
                            f.members.size(), f.content.blocks, t.toString());
                }
                lastBakeNanos = System.nanoTime() - start;
                bakes++;
                if (DEBUG) LOGGER.info("[Camafy] instanced ships: family {} baked in {} ms ({} ships)", f.id, lastBakeNanos / 1_000_000.0, f.members.size());
                viewDirty = true;
                return;
            }
        }
    }

    private static void publish() {
        viewDirty = false;
        ClientLevel in = level;
        if (in == null) {
            view = View.EMPTY;
            return;
        }
        int min = CamafyClientConfig.instancedShipsMinFamily();
        List<FamilyView> out = new ArrayList<>();
        for (List<Family> list : FAMILIES.values()) {
            for (Family f : list) {
                if (f.model == null || f.members.size() < min) continue;
                int n = f.members.size();
                long[] ids = new long[n];
                int[] mins = new int[n * 3];
                long[] joined = new long[n];
                int[] tints = new int[n * 3];
                Tracked[] tracked = new Tracked[n];
                int k = 0;
                for (int i = 0; i < n; i++) {
                    Tracked t = SHIPS.get(f.members.getLong(i));
                    if (t == null) continue;
                    ids[k] = t.id;
                    mins[k * 3] = t.minX;
                    mins[k * 3 + 1] = t.minY;
                    mins[k * 3 + 2] = t.minZ;
                    joined[k] = t.joinedTick;
                    packTint(t, tints, k);
                    tracked[k] = t;
                    k++;
                }
                if (k != n) {
                    ids = java.util.Arrays.copyOf(ids, k);
                    mins = java.util.Arrays.copyOf(mins, k * 3);
                    joined = java.util.Arrays.copyOf(joined, k);
                    tints = java.util.Arrays.copyOf(tints, k * 3);
                }
                FamilyView fv = new FamilyView(f.id, f.model, ids, mins, joined, tints, f.content.sizeX, f.content.sizeY, f.content.sizeZ);
                for (int i = 0; i < k; i++) {
                    tracked[i].view = fv;
                    tracked[i].viewIndex = i;
                }
                out.add(fv);
            }
        }
        view = new View(in, out.toArray(new FamilyView[0]), ticks);
        // a ship that is no longer in an instanced family is Valkyrien Skies' again
        if (!HIDDEN.isEmpty()) {
            LongOpenHashSet drawn = new LongOpenHashSet();
            for (FamilyView f : out) for (long id : f.ships) drawn.add(id);
            synchronized (HIDDEN) {
                HIDDEN.removeIf((java.util.function.LongPredicate) id -> !drawn.contains(id));
            }
        }
    }

    /** The ticks counted here (the renderer shows an instance {@link #SHOW_DELAY_TICKS} after its ship joined). */
    public static long ticks() {
        return ticks;
    }

    public static int showDelayTicks() {
        return SHOW_DELAY_TICKS;
    }

    // ---- biome tints ---------------------------------------------------------------------------------------------

    /** Every family member's tint: its biome looked up now and then, the colours drawn eased towards it. */
    private static void tints(ClientLevel in) {
        for (Tracked t : SHIPS.values()) {
            if (t.state != State.MEMBER) continue;
            if ((ticks + t.id) % TINT_EVERY_TICKS == 0) {
                sampleTint(t, ShipRef.of(in, t.id), in);
                t.crowded = crowded(in, t);
            }
            float[] c = t.tint;
            if (c == null) continue;
            boolean moved = false;
            for (int i = 0; i < 9; i++) {
                float target = t.tintTarget[i / 3] >> (16 - 8 * (i % 3)) & 255;
                float d = target - c[i];
                if (Math.abs(d) < 0.25F) {
                    if (c[i] != target) {
                        c[i] = target;
                        moved = true;
                    }
                    continue;
                }
                c[i] += d * TINT_EASE;
                moved = true;
            }
            if (moved && t.view != null) packTint(t, t.view.tints(), t.viewIndex);
        }
    }

    /**
     * Looks up the colours a ship's tinted blocks take: the biome at the ship's place in the world, or (switch off, or
     * no place known) at its place in the shipyard, as Valkyrien Skies' draw tints it. The first look sets the tint
     * outright; later ones are eased towards.
     */
    private static void sampleTint(Tracked t, ShipRef ship, ClientLevel in) {
        BlockPos at = null;
        if (CamafyClientConfig.instancedShipsBiomeTint()) {
            Vec3 world = ship.position();
            if (world != null) at = BlockPos.containing(world);
        }
        if (at == null) at = new BlockPos(t.minX, t.minY, t.minZ);
        t.tintTarget[0] = in.getBlockTint(at, BiomeColors.GRASS_COLOR_RESOLVER) & 0xFFFFFF;
        t.tintTarget[1] = in.getBlockTint(at, BiomeColors.FOLIAGE_COLOR_RESOLVER) & 0xFFFFFF;
        t.tintTarget[2] = in.getBlockTint(at, BiomeColors.WATER_COLOR_RESOLVER) & 0xFFFFFF;
        if (t.tint == null) {
            float[] c = new float[9];
            for (int i = 0; i < 9; i++) c[i] = t.tintTarget[i / 3] >> (16 - 8 * (i % 3)) & 255;
            t.tint = c;
            if (t.view != null) packTint(t, t.view.tints(), t.viewIndex);
        }
    }

    /** Writes a ship's three tints (0xRRGGBB) at its place in a view's array. */
    private static void packTint(Tracked t, int[] into, int index) {
        float[] c = t.tint;
        for (int k = 0; k < 3; k++) {
            into[index * 3 + k] = c == null ? 0xFFFFFF
                    : Math.round(c[k * 3]) << 16 | Math.round(c[k * 3 + 1]) << 8 | Math.round(c[k * 3 + 2]);
        }
    }

    /** A ship's tints as drawn now (grass, foliage, water as 0xRRGGBB), or null when it isn't in a family (for tests). */
    public static @Nullable int[] debugTint(long shipId) {
        Tracked t = SHIPS.get(shipId);
        if (t == null || t.tint == null) return null;
        int[] out = new int[3];
        for (int k = 0; k < 3; k++) out[k] = Math.round(t.tint[k * 3]) << 16 | Math.round(t.tint[k * 3 + 1]) << 8 | Math.round(t.tint[k * 3 + 2]);
        return out;
    }

    /**
     * Hands Flywheel the light sections the instances read, when they change: the shipyard sections each instanced
     * ship's box is in, a block past it on every side. (Flywheel keeps 6.4 KB of light per section, Colorful Lighting
     * 23 KB more, and Valkyrien Skies centres a ship on a chunk corner: even a 5x5 ship is in eight.)
     *
     * <p>0.1.37 ({@code valkyrienSkies.instancedShipsOwnLightOnly}): and, per section, the cells of it the ships' light
     * shader reads ({@link #READ_MARGIN} round each box), which is all Flywheel collects there
     * ({@code FlywheelLightSections.collectShipCells}); a crowded ship's sections are collected whole. A section that
     * goes from collected in part to whole is left out of the set once, so Flywheel collects it afresh.
     */
    private static void lightSections(ClientLevel in, Renderer r) {
        LongOpenHashSet sections = new LongOpenHashSet();
        Long2LongOpenHashMap partial = new Long2LongOpenHashMap();
        LongOpenHashSet whole = new LongOpenHashSet();
        boolean ownLightOnly = CamafyClientConfig.instancedShipsOwnLightOnly();
        for (FamilyView f : view.families) {
            int[] mins = f.mins;
            for (int i = 0; i < f.ships.length; i++) {
                int bx = mins[i * 3], by = mins[i * 3 + 1], bz = mins[i * 3 + 2];
                int x0 = SectionPos.blockToSectionCoord(bx - LIGHT_MARGIN), x1 = SectionPos.blockToSectionCoord(bx + f.sizeX - 1 + LIGHT_MARGIN);
                int y0 = SectionPos.blockToSectionCoord(by - LIGHT_MARGIN), y1 = SectionPos.blockToSectionCoord(by + f.sizeY - 1 + LIGHT_MARGIN);
                int z0 = SectionPos.blockToSectionCoord(bz - LIGHT_MARGIN), z1 = SectionPos.blockToSectionCoord(bz + f.sizeZ - 1 + LIGHT_MARGIN);
                Tracked t = SHIPS.get(f.ships[i]);
                boolean collectWhole = !ownLightOnly || t == null || t.crowded;
                for (int x = x0; x <= x1; x++) {
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            long key = SectionPos.asLong(x, y, z);
                            sections.add(key);
                            if (collectWhole) {
                                whole.add(key);
                                continue;
                            }
                            // the cells read, in the section's 18x18x18 box (-1 to 16)
                            int sx = x << 4, sy = y << 4, sz = z << 4;
                            long box = FlywheelLightSections.packBox(
                                    Math.max(-1, bx - READ_MARGIN - sx), Math.max(-1, by - READ_MARGIN - sy), Math.max(-1, bz - READ_MARGIN - sz),
                                    Math.min(16, bx + f.sizeX - 1 + READ_MARGIN - sx), Math.min(16, by + f.sizeY - 1 + READ_MARGIN - sy),
                                    Math.min(16, bz + f.sizeZ - 1 + READ_MARGIN - sz));
                            long had = partial.getOrDefault(key, -1L);
                            partial.put(key, had == -1L ? box : FlywheelLightSections.unionBox(had, box));
                        }
                    }
                }
            }
        }
        LongArrayList nowWhole = null;
        for (long key : whole) {
            partial.remove(key);
            if (lastPartial.containsKey(key) && OLD_CROWDING) {
                sections.remove(key);
            } else if (lastPartial.containsKey(key)) {
                if (nowWhole == null) nowWhole = new LongArrayList();
                nowWhole.add(key);
            }
        }
        if (!partial.equals(lastPartial)) {
            lastPartial = partial;
            FlywheelLightSections.partialBoxes(partial);
        }
        // collected in part until now: collected again, whole. 0.1.37 took such a section out of Flywheel's set for a
        // moment instead, and every instance reading it drew black meanwhile (0.1.38). A light update for the section
        // is what makes Flywheel collect it afresh (its ClientChunkCache hook), with the boxes above already in place.
        if (nowWhole != null) {
            for (int i = 0; i < nowWhole.size(); i++) in.getChunkSource().onLightUpdate(LightLayer.BLOCK, SectionPos.of(nowWhole.getLong(i)));
        }
        if (!sections.equals(lastSections)) {
            lastSections = sections;
            r.lightSections(sections);
        }
    }

    /**
     * Whether any entity but a player is in or within {@link #CROWD_MARGIN} of a family member's box in the shipyard.
     *
     * <p>The entities are looked at one by one: Valkyrien Skies 2.4.11 turns a shipyard box asked of
     * {@code Level.getEntities} into the ship's place in the world, so 0.1.37 counted every mob, item or cart that came
     * within 16 blocks of a ship in the world (a ship moving past them, or they past it) and switched its light sections
     * between part and whole each time; with the switch's gap in Flywheel's set that drew the ship black for a moment
     * (0.1.38). Only entities really in the shipyard (a contraption on the deck) read these sections.
     */
    private static boolean crowded(ClientLevel in, Tracked t) {
        Family f = t.family;
        if (f == null) return false;
        AABB box = new AABB(t.minX, t.minY, t.minZ, t.minX + f.content.sizeX, t.minY + f.content.sizeY, t.minZ + f.content.sizeZ)
                .inflate(CROWD_MARGIN);
        if (OLD_CROWDING) return !in.getEntities((Entity) null, box, e -> !(e instanceof Player)).isEmpty();
        for (Entity e : in.entitiesForRendering()) {
            if (!(e instanceof Player) && box.contains(e.getX(), e.getY(), e.getZ())) return true;
        }
        return false;
    }
}
