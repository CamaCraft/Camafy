package net.camacraft.camafy.client.sereneseasons;

import com.google.common.collect.Multimap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.client.season.ClientSeasons;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * Serene Seasons' grass and foliage colours cached per thread ({@code render.sereneSeasonsColorCache} in
 * camafy-client.toml, on; {@code -Dcamafy.sereneSeasonsColorCache=false} for a run).
 *
 * <p>Serene Seasons 9.x replaces {@code BiomeColors.GRASS_COLOR_RESOLVER} and {@code FOLIAGE_COLOR_RESOLVER} with
 * resolvers that work every colour out afresh: vanilla's colour for the biome at the position, the biome's registry
 * entry looked up through two {@code Optional}s, its tags checked (blacklisted, tropical), the sub-season's or
 * tropical season's overlay blended in and the colour saturated through an HSV round trip. The game's biome blend asks
 * a resolver 25 times per block, Xaero's World Map asks the block colours for every map pixel it writes, and the chunk
 * builders ask for every tinted face: in the owner's main-pack profile of 2026-11-03 the resolver was 7% of the render
 * thread (2.1 of 30 s, half of it tag checks), most of it under Xaero's writer. The answer depends only on the biome,
 * vanilla's original colour, the season and the dimension, so this wraps both resolvers with a cache keyed by biome and
 * original colour, per thread (the render thread, the chunk builders and Distant Horizons' workers all resolve
 * colours), cleared the moment Serene Seasons' sub-season or tropical season changes (its own client counter is read on
 * every call, so no event ordering is relied on), when the world changes, and once a minute as a safety valve;
 * Serene Seasons is asked only for a colour not seen yet.
 *
 * <p>Installed at the title screen: a {@code ClientLevel} keys its tint caches by the resolver objects it finds in the
 * fields when it is made, so the fields are swapped only while no world is loaded, and a switch flipped in a world
 * takes effect at the next one. Installed only while Serene Seasons' own resolvers hold the fields (another mod's
 * wrapper there may depend on the position) and no mod has registered a colour override with Serene Seasons (its
 * {@code resolverOverrides} take the position); otherwise it stands down with a log line. Nothing of Serene Seasons is
 * named at compile time; its access transformer opens the two fields.
 *
 * @since 0.1.72
 */
public final class SeasonColorCache {
    /** {@code BiomeColors.GRASS_COLOR_RESOLVER} and {@code FOLIAGE_COLOR_RESOLVER}. */
    private static final String[] RESOLVER_FIELDS = {"f_108789_", "f_108790_"};
    /** Serene Seasons' copies of vanilla's resolvers, kept in {@code sereneseasons.season.SeasonColorHandlers}. */
    private static final String[] SERENE_ORIGINALS = {"originalGrassColorResolver", "originalFoliageColorResolver"};
    private static final String SERENE_HANDLERS = "sereneseasons.season.SeasonColorHandlers";
    /** Marks a stored colour (a colour's 32 bits plus this bit are never 0, the map's miss value). */
    private static final long PRESENT = 1L << 32;
    private static final long NO_SEASON = Long.MIN_VALUE;
    private static final long REVALIDATE_MS = 60_000L;
    /** Ticks at the title screen to wait for Serene Seasons' resolvers before giving up. */
    private static final int GIVE_UP_TICKS = 20 * 30;

    private static final ThreadLocal<Local> LOCAL = ThreadLocal.withInitial(Local::new);
    private static final LongAdder HITS = new LongAdder(), MISSES = new LongAdder();
    private static final Cached[] INSTALLED = new Cached[2];
    private static volatile boolean installed;
    private static boolean gaveUp;
    private static int triesLeft = GIVE_UP_TICKS;
    @Nullable
    private static MethodHandle seasonState, subSeason, tropicalSeason;
    private static boolean handlesTried;

    private SeasonColorCache() {
    }

    /** Client setup: with Serene Seasons installed, follows the switch each client tick. */
    public static void init(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("sereneseasons")) return;
        forgeBus.addListener(SeasonColorCache::onClientTick);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || gaveUp) return;
        boolean want = CamafyClientConfig.sereneSeasonsColorCache() && !"false".equals(System.getProperty("camafy.sereneSeasonsColorCache"));
        if (want == installed) return;
        if (Minecraft.getInstance().level != null) return; // a ClientLevel keys its tint caches by the resolver objects at construction: swap only between worlds
        if (want) tryInstall();
        else uninstall();
    }

    private static void tryInstall() {
        try {
            Class<?> handlers = Class.forName(SERENE_HANDLERS);
            Field overridesField = handlers.getDeclaredField("resolverOverrides");
            overridesField.setAccessible(true);
            Object overrides = overridesField.get(null);
            if (overrides instanceof Multimap<?, ?> m && !m.isEmpty()) {
                standDown(m.size() + " colour override(s) registered with Serene Seasons may depend on the position");
                return;
            }
            ColorResolver[] serene = new ColorResolver[2], vanilla = new ColorResolver[2];
            for (int i = 0; i < 2; i++) {
                ColorResolver current = (ColorResolver) resolverField(i).get(null);
                if (current == null || !current.getClass().getName().startsWith("sereneseasons.")) {
                    // Serene Seasons hasn't set its resolvers up yet, or another mod wrapped them: wait, then stand down
                    if (--triesLeft <= 0) standDown("the colour resolver is " + (current == null ? "null" : current.getClass().getName()) + ", not Serene Seasons'");
                    return;
                }
                Field original = handlers.getDeclaredField(SERENE_ORIGINALS[i]);
                original.setAccessible(true);
                vanilla[i] = (ColorResolver) original.get(null);
                if (vanilla[i] == null) {
                    standDown("Serene Seasons keeps no " + SERENE_ORIGINALS[i]);
                    return;
                }
                serene[i] = current;
            }
            Cached grass = new Cached(0, serene[0], vanilla[0]);
            resolverField(0).set(null, grass);
            try {
                Cached foliage = new Cached(1, serene[1], vanilla[1]);
                resolverField(1).set(null, foliage);
                INSTALLED[0] = grass;
                INSTALLED[1] = foliage;
            } catch (ReflectiveOperationException | RuntimeException e) {
                resolverField(0).set(null, serene[0]);
                throw e;
            }
            installed = true;
            Camafy.LOGGER.info("[camafy] Serene Seasons' grass and foliage colours are cached per biome, colour and season");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            standDown(e.toString());
        }
    }

    private static void uninstall() {
        try {
            for (int i = 0; i < 2; i++) {
                Field f = resolverField(i);
                if (INSTALLED[i] != null && f.get(null) == INSTALLED[i]) f.set(null, INSTALLED[i].serene);
                INSTALLED[i] = null;
            }
            installed = false;
            Camafy.LOGGER.info("[camafy] Serene Seasons' colours are no longer cached (render.sereneSeasonsColorCache off)");
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[camafy] Serene Seasons' colour cache couldn't be taken out: {}", e.toString());
        }
    }

    private static Field resolverField(int type) {
        return ObfuscationReflectionHelper.findField(BiomeColors.class, RESOLVER_FIELDS[type]);
    }

    private static void standDown(String reason) {
        gaveUp = true;
        Camafy.LOGGER.warn("[camafy] Serene Seasons' colours aren't cached: {}", reason);
    }

    /** Whether the two resolvers are wrapped right now. */
    public static boolean installed() {
        return installed;
    }

    /** Colours answered from the cache since the client started. */
    public static long hits() {
        return HITS.sum();
    }

    /** Colours Serene Seasons was asked for since the client started. */
    public static long misses() {
        return MISSES.sum();
    }

    /** The caching resolver installed for the type (0 grass, 1 foliage), or null. */
    @Nullable
    public static ColorResolver cached(int type) {
        return INSTALLED[type];
    }

    /** Serene Seasons' own resolver the cache wraps for the type (0 grass, 1 foliage), or null. */
    @Nullable
    public static ColorResolver serene(int type) {
        Cached c = INSTALLED[type];
        return c == null ? null : c.serene;
    }

    /**
     * Serene Seasons' client counter for the level's dimension ({@code SeasonHandlerClient.clientSeasonCycleTicks}), or
     * {@code Integer.MIN_VALUE} while it has none: it moves every client tick and is what its sub-season is read from.
     */
    private static int clientCounter(Level level) {
        Map<Object, Integer> counters = ClientSeasons.sereneCounters();
        if (counters == null) return Integer.MIN_VALUE;
        Integer ticks = counters.get(level.dimension());
        return ticks == null ? Integer.MIN_VALUE : ticks;
    }

    /**
     * What Serene Seasons' colours depend on besides the biome and the original colour: its sub-season and tropical
     * season for the level, through its own API ({@code SeasonHelper.getSeasonState}), or {@link #NO_SEASON}.
     */
    private static long clientSeasonKey(Level level) {
        if (!handlesTried) {
            handlesTried = true;
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> helper = Class.forName("sereneseasons.api.season.SeasonHelper");
                Class<?> state = Class.forName("sereneseasons.api.season.ISeasonState");
                Class<?> sub = Class.forName("sereneseasons.api.season.Season$SubSeason");
                Class<?> tropical = Class.forName("sereneseasons.api.season.Season$TropicalSeason");
                seasonState = lookup.findStatic(helper, "getSeasonState", MethodType.methodType(state, Level.class));
                subSeason = lookup.findVirtual(state, "getSubSeason", MethodType.methodType(sub));
                tropicalSeason = lookup.findVirtual(state, "getTropicalSeason", MethodType.methodType(tropical));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                Camafy.LOGGER.warn("[camafy] Serene Seasons' season state couldn't be reached ({}); its colours aren't cached", e.toString());
            }
        }
        if (seasonState == null || subSeason == null || tropicalSeason == null) return NO_SEASON;
        try {
            Object s = seasonState.invoke(level);
            if (s == null) return NO_SEASON;
            int a = ((Enum<?>) subSeason.invoke(s)).ordinal();
            int b = ((Enum<?>) tropicalSeason.invoke(s)).ordinal();
            return ((long) b << 8) | a;
        } catch (Throwable t) {
            return NO_SEASON;
        }
    }

    /** One thread's cache: the two biome maps, and the level, counter and season they are good for. */
    private static final class Local {
        /** Weakly: a thread that stops colouring (a chunk builder's worker) kept the world it last coloured, left or not (0.1.121). */
        java.lang.ref.WeakReference<ClientLevel> level = new java.lang.ref.WeakReference<>(null);
        int counter = Integer.MIN_VALUE;
        long seasonKey = NO_SEASON;
        long validatedAt;
        final Reference2ObjectOpenHashMap<Biome, Long2LongOpenHashMap> grass = new Reference2ObjectOpenHashMap<>();
        final Reference2ObjectOpenHashMap<Biome, Long2LongOpenHashMap> foliage = new Reference2ObjectOpenHashMap<>();

        Reference2ObjectOpenHashMap<Biome, Long2LongOpenHashMap> maps(int type) {
            return type == 0 ? grass : foliage;
        }

        /**
         * Brings the cache up to date with the world and Serene Seasons' counter (a map lookup per call; its season is
         * worked out again only when the counter has moved, once a tick per thread) and says whether it may be used.
         */
        boolean refresh() {
            ClientLevel now = Minecraft.getInstance().level;
            if (now == null) return false;
            int c = clientCounter(now);
            if (now == level.get() && c == counter) return seasonKey != NO_SEASON;
            long key = c == Integer.MIN_VALUE ? NO_SEASON : clientSeasonKey(now);
            long t = System.currentTimeMillis();
            if (now != level.get() || key != seasonKey || t - validatedAt > REVALIDATE_MS) {
                grass.clear();
                foliage.clear();
                validatedAt = t;
            }
            if (now != level.get()) level = new java.lang.ref.WeakReference<>(now);
            counter = c;
            seasonKey = key;
            return key != NO_SEASON;
        }
    }

    /** The resolver in the field: vanilla's colour first, then the cache, then Serene Seasons for a colour not seen yet. */
    private static final class Cached implements ColorResolver {
        final int type;
        final ColorResolver serene, vanilla;

        Cached(int type, ColorResolver serene, ColorResolver vanilla) {
            this.type = type;
            this.serene = serene;
            this.vanilla = vanilla;
        }

        @Override
        public int getColor(Biome biome, double x, double z) {
            Local local = LOCAL.get();
            if (!local.refresh()) return serene.getColor(biome, x, z);
            int original = vanilla.getColor(biome, x, z);
            Reference2ObjectOpenHashMap<Biome, Long2LongOpenHashMap> byBiome = local.maps(type);
            Long2LongOpenHashMap colours = byBiome.get(biome);
            if (colours != null) {
                long v = colours.get(original);
                if (v != 0L) {
                    HITS.increment();
                    return (int) v;
                }
            } else {
                colours = new Long2LongOpenHashMap();
                byBiome.put(biome, colours);
            }
            int resolved = serene.getColor(biome, x, z);
            colours.put(original, (resolved & 0xFFFFFFFFL) | PRESENT);
            MISSES.increment();
            return resolved;
        }
    }
}
