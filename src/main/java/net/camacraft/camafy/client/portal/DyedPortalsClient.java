package net.camacraft.camafy.client.portal;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.portal.DyedPortals;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The client half of dyed nether portals ({@link DyedPortals}, patch {@code dyed_portals}): the dyes of the portal
 * blocks of the client's dimension, as the server sends them over {@code camafy:portals}, kept until the server sends
 * the whole set again, the client changes world or logs out. A change redraws the chunk sections it touches; the
 * portal's model ({@link DyedPortalModel}), particles ({@code mixin.client.PortalParticleDyeMixin}), the swirl over the
 * screen while the player stands in it ({@code mixin.client.PortalOverlayDyeMixin}, 0.1.133) and, with Colorful
 * Lighting, light ({@link DyedPortalLight}, 0.1.131: a change also has the light spread again) read the dyes here.
 *
 * <p>The map is replaced, never changed in place, so the chunk meshing threads read it without a lock. Costs nothing
 * until a server sends a dyed portal (an empty map's lookup per portal block meshed and per portal particle).
 *
 * @since 0.1.128
 */
public final class DyedPortalsClient {
    private record State(String dimension, Long2ByteOpenHashMap dyes) {
        static final State NONE = new State("", empty());
    }

    private static volatile State state = State.NONE;
    private static int received;
    private static boolean registered;
    /**
     * The dye of the portal the player stands in, kept while the swirl over the screen fades after they step out
     * (0.1.133); -1 for the game's purple. Set by the client tick, read on the render thread (the same thread).
     */
    private static int overlayDye = -1;
    /** How often the swirl was drawn in a dye's colours, for tests. */
    private static long overlayDyed;

    private DyedPortalsClient() {}

    /** Called once from {@code CamafyClient.init}; nothing while the patch is off. */
    public static synchronized void init(IEventBus forge, IEventBus mod) {
        if (registered || !DyedPortals.enabled()) return;
        registered = true;
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> state = State.NONE);
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            state = State.NONE;
            overlayDye = -1;
        });
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tickOverlay();
        });
        forge.addListener((LevelEvent.Load e) -> {
            // a new client world (a change of dimension): its dyes come with the server's next set
            if (e.getLevel() instanceof ClientLevel level && !level.dimension().location().toString().equals(state.dimension)) state = State.NONE;
        });
        mod.addListener(DyedPortalsClient::wrapModels);
        mod.addListener(DyedPortalTextures::addPack);
        DyedPortalLight.init(mod); // the light in the dye's colour with Colorful Lighting 2.14.4 (0.1.131)
    }

    private static Long2ByteOpenHashMap empty() {
        Long2ByteOpenHashMap map = new Long2ByteOpenHashMap();
        map.defaultReturnValue((byte) -1);
        return map;
    }

    // ------------------------------------------------------------------ the model

    private static void wrapModels(ModelEvent.ModifyBakingResult event) {
        Map<net.minecraft.resources.ResourceLocation, BakedModel> models = event.getModels();
        int wrapped = 0;
        for (BlockState s : Blocks.NETHER_PORTAL.getStateDefinition().getPossibleStates()) {
            ModelResourceLocation key = BlockModelShaper.stateToModelLocation(s);
            BakedModel model = models.get(key);
            if (model == null || model instanceof DyedPortalModel) continue;
            models.put(key, new DyedPortalModel(model));
            wrapped++;
        }
        if (wrapped == 0) net.camacraft.camafy.Camafy.LOGGER.warn("[Camafy] dyed portals: the nether portal's models were not found, portals stay purple");
    }

    // ------------------------------------------------------------------ messages

    public static void onReplace(String dimension, long[] positions, byte[] dyes) {
        received++;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().toString().equals(dimension)) return;
        Long2ByteOpenHashMap next = empty();
        int n = Math.min(positions.length, dyes.length);
        for (int i = 0; i < n; i++) if (dyes[i] >= 0 && dyes[i] < 16) next.put(positions[i], dyes[i]);
        State before = state;
        state = new State(dimension, next);
        LongOpenHashSet sections = new LongOpenHashSet();
        if (before.dimension.equals(dimension)) for (long p : before.dyes.keySet()) sections.add(section(p));
        for (long p : next.keySet()) sections.add(section(p));
        redraw(sections);
        // the blocks whose dye came, changed or went cast their light again (Colorful Lighting, 0.1.131)
        LongOpenHashSet changed = new LongOpenHashSet();
        Long2ByteOpenHashMap old = before.dimension.equals(dimension) ? before.dyes : empty();
        for (long p : old.keySet()) if (next.get(p) != old.get(p)) changed.add(p);
        for (long p : next.keySet()) if (old.get(p) != next.get(p)) changed.add(p);
        DyedPortalLight.relight(changed);
    }

    public static void onChange(String dimension, byte dye, long[] positions) {
        received++;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().toString().equals(dimension)) return;
        if (dye >= 16) return;
        State before = state;
        Long2ByteOpenHashMap next = before.dimension.equals(dimension) ? new Long2ByteOpenHashMap(before.dyes) : empty();
        next.defaultReturnValue((byte) -1);
        LongOpenHashSet sections = new LongOpenHashSet();
        LongOpenHashSet changed = new LongOpenHashSet();
        for (long p : positions) {
            byte was = next.get(p);
            if (dye < 0) next.remove(p);
            else next.put(p, dye);
            if (was != (dye < 0 ? (byte) -1 : dye)) changed.add(p);
            sections.add(section(p));
        }
        state = new State(dimension, next);
        redraw(sections);
        DyedPortalLight.relight(changed); // after the new map is in place: the engine reads the colour at once
    }

    private static long section(long pos) {
        return SectionPos.asLong(SectionPos.blockToSectionCoord(BlockPos.getX(pos)), SectionPos.blockToSectionCoord(BlockPos.getY(pos)),
                SectionPos.blockToSectionCoord(BlockPos.getZ(pos)));
    }

    private static void redraw(LongOpenHashSet sections) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer == null) return;
        for (long s : sections) mc.levelRenderer.setSectionDirty(SectionPos.x(s), SectionPos.y(s), SectionPos.z(s));
    }

    // ------------------------------------------------------------------ the swirl over the screen (0.1.133)

    /**
     * After each client tick: while the game's portal swirl is up (the player's portal time above 0, as the game's
     * overlay asks), the portal blocks the player's box touches decide its colour: the dye most of them have, or purple
     * when most are undyed. Out of every portal the colour is kept, so the swirl fades out in the colour it had; once
     * it is gone the next one starts purple. Nothing is read while the swirl is down.
     */
    private static void tickOverlay() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || (p.spinningEffectIntensity <= 0F && p.oSpinningEffectIntensity <= 0F)) {
            overlayDye = -1;
            return;
        }
        Long2ByteOpenHashMap dyes = state.dyes;
        // the blocks the game itself finds the player inside (Entity.checkInsideBlocks: the box shrunk by 1e-7)
        AABB box = p.getBoundingBox().deflate(1.0E-7);
        int[] counts = new int[17];
        boolean any = false;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX); x++) {
            for (int y = Mth.floor(box.minY); y <= Mth.floor(box.maxY); y++) {
                for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ); z++) {
                    at.set(x, y, z);
                    if (!p.level().getBlockState(at).is(Blocks.NETHER_PORTAL)) continue;
                    any = true;
                    int dye = dyes.isEmpty() ? -1 : dyes.get(at.asLong());
                    counts[dye < 0 || dye > 15 ? 0 : dye + 1]++;
                }
            }
        }
        if (!any) return;
        int best = 0;
        for (int i = 1; i < counts.length; i++) if (counts[i] > counts[best]) best = i;
        overlayDye = best - 1;
    }

    /**
     * The sprite the game's portal swirl is drawn with ({@code mixin.client.PortalOverlayDyeMixin}): the dye's copy of
     * the portal texture while the player stands in (or last touched) a dyed portal, else the game's own.
     */
    public static TextureAtlasSprite overlaySprite(TextureAtlasSprite game) {
        int dye = overlayDye;
        if (dye < 0 || dye > 15) return game;
        TextureAtlasSprite dyed = DyedPortalTextures.sprite(dye);
        if (dyed == null) return game;   // the textures were not made: purple, as without the patch
        overlayDyed++;
        return dyed;
    }

    // ------------------------------------------------------------------ reading (any thread)

    /** The dye id (0 to 15) of a portal block of the client's world, or -1. */
    public static int dyeAt(BlockPos pos) {
        Long2ByteOpenHashMap dyes = state.dyes;
        return dyes.isEmpty() ? -1 : dyes.get(pos.asLong());
    }

    /** The colour of a portal particle that starts at this point, or null for the game's purple. */
    @Nullable
    public static float[] particleColourAt(double x, double y, double z) {
        Long2ByteOpenHashMap dyes = state.dyes;
        if (dyes.isEmpty()) return null;
        int dye = dyes.get(BlockPos.asLong(Mth.floor(x), Mth.floor(y), Mth.floor(z)));
        return dye < 0 ? null : DyedPortalTextures.particleColour(dye);
    }

    /**
     * For the harness: what the client holds ({@code dimension}, {@code blocks}, {@code received}, {@code dye.<name>}
     * blocks per dye, {@code textures} made at the last reload, {@code overlay} the swirl's colour: a dye's name or
     * {@code purple}, {@code overlay.dyedFrames} how often it was drawn dyed).
     */
    public static Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        State s = state;
        out.put("dimension", s.dimension);
        out.put("blocks", String.valueOf(s.dyes.size()));
        out.put("received", String.valueOf(received));
        int[] per = new int[16];
        for (byte b : s.dyes.values()) if (b >= 0 && b < 16) per[b]++;
        for (DyeColor d : DyeColor.values()) if (per[d.getId()] > 0) out.put("dye." + d.getName(), String.valueOf(per[d.getId()]));
        out.put("textures", String.valueOf(DyedPortalTextures.lastCount));
        out.put("light", DyedPortalLight.status());
        int o = overlayDye;
        out.put("overlay", o < 0 || o > 15 ? "purple" : DyeColor.byId(o).getName());
        out.put("overlay.dyedFrames", String.valueOf(overlayDyed));
        return out;
    }
}
