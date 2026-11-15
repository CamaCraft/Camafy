package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.world.ClosedDimensions;
import net.camacraft.camafy.world.DimensionRedirects;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Ad Astra's rockets fly to VS Genesis' planets and moons (0.1.106; {@code genesis.rocketsReachGenesisBodies} in
 * camafy-common.toml, {@code -Dcamafy.genesisRocketDestinations=false} leaves it out).
 *
 * <p>A rocket that climbs out of a world's atmosphere opens Ad Astra's planet screen, which lists the planets in Ad
 * Astra's data ({@code data/<ns>/planets/*.json}); a rocket can also only be launched from a world in that data.
 * Genesis-Ad Astra adds Mars, Venus, Mercury and Glacio to Genesis' sky, but Genesis' own bodies (its moon, Malachite)
 * and every world made into a body while the server runs ({@code /planet create|moon|add}, Multiworld's worlds) were in
 * neither list: no rocket went there, and none could start there.</p>
 *
 * <p>Every Genesis body (not a star) whose world exists on this server, is not {@link ClosedDimensions closed} and is
 * not in Ad Astra's data already, is added to that data as a planet: Ad Astra's screen lists it, its rocket lands on it
 * with its own lander (at the rocket's x and z, as for any planet), and a rocket can be launched from it. The entry says
 * nothing new about the world itself: Earth's gravity and 15 degrees, Ad Astra's values for a world that isn't a planet
 * (Genesis' gravity stays Gravity Unbound's and Camafy's, Genesis-Ad Astra already answers Ad Astra's oxygen from
 * Genesis' atmosphere), and Genesis' space as its orbit. What changes with it is Ad Astra's own rule for its planets:
 * where there is no air, mobs that need it do not spawn. The tier a rocket needs is {@code genesis.rocketTiers} for the
 * body when listed, else by distance: 1 for a moon of Earth, 2 for a body of Earth's star that orbits it at 0.6 to 1.6
 * times Earth's distance (or a moon of one), 3 for the rest of that system, 4 in another star's. Its solar system on the
 * screen is Ad Astra's for Earth's star, the star's id for another.</p>
 *
 * <p>The list is worked out when the server has started, every five seconds after (a world made or deleted), and before
 * Ad Astra sends its planets to a joining player or after {@code /reload} (which reloads Ad Astra's data without them);
 * when it changes, every player is sent Ad Astra's planets again. Only with Genesis 0.7 and Ad Astra 1.15.</p>
 *
 * <p><b>Folded planets</b> (0.1.107). A planet of Ad Astra's own data whose world is redirected to a Genesis body's world
 * ({@code worlds.redirectedDimensions}: by default {@code ad_astra:moon -> genesis:moon}) is one body, not two: its entry
 * is taken off Ad Astra's screen and given to the body (Ad Astra's tier, temperature, gravity, solar power, solar system
 * and orbit; oxygen as Ad Astra answers it for the body's world), so the screen shows one Moon and its rocket lands on
 * Genesis' moon in its lander. A redirect alone would not do: Ad Astra spawns its lander in the world it set out for
 * and the redirect would send the player on without it. Taking the redirect out of the list gives the planet back;
 * {@code -Dcamafy.genesisFoldRedirectedPlanets=false} leaves the fold out for a run.</p>
 */
public final class RocketDestinations {
    private static final int PERIOD = 100;
    private static final ResourceLocation EARTH = new ResourceLocation("minecraft", "overworld");
    private static final ResourceLocation AD_ASTRA_SYSTEM = new ResourceLocation("ad_astra", "solar_system");

    /** The worlds this server added to Ad Astra's data, with their tiers. */
    private static final Map<ResourceKey<Level>, Integer> ADDED = new LinkedHashMap<>();
    /** A body's tier once worked out (positions move with the orbits; the tier should not). */
    private static final Map<ResourceLocation, Integer> TIERS = new HashMap<>();

    /** Ad Astra's own planets folded into a Genesis body: the planet's world, its entry as Ad Astra read it. */
    private static final Map<ResourceKey<Level>, Object> FOLDED = new LinkedHashMap<>();
    /** The bodies folded planets went to, with the planet each stands for. */
    private static final Map<ResourceKey<Level>, ResourceKey<Level>> FOLD_TARGETS = new LinkedHashMap<>();
    private static final boolean FOLD = !"false".equals(System.getProperty("camafy.genesisFoldRedirectedPlanets"));

    private static boolean looked, works;
    private static Map<ResourceKey<Level>, Object> planets;
    private static Map<ResourceKey<Level>, ResourceKey<Level>> launchDimensions;
    private static Constructor<?> planet;
    private static Method sync, hasOxygen, pTemperature, pGravity, pSolarPower, pSolarSystem, pOrbit, pTier;
    private static Object oxygenApi;

    private RocketDestinations() {}

    public static void init(IEventBus forge) {
        if ("false".equals(System.getProperty("camafy.genesisRocketDestinations"))) return;
        if (!ModPresence.isLoaded("ad_astra") || !ModPresence.version("genesis").startsWith("1.20.1-0.7.")) return;
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.getServer().getTickCount() % PERIOD == 7) refresh(e.getServer(), true);
        });
        // before Ad Astra's own listener sends its planets (a join, or after /reload, which cleared them)
        forge.addListener(EventPriority.HIGHEST, (OnDatapackSyncEvent e) -> {
            if (e.getPlayer() == null) { // a reload: Ad Astra's data was read anew
                ADDED.clear();
                FOLDED.clear();
                FOLD_TARGETS.clear();
            }
            refresh(e.getPlayerList().getServer(), false);
        });
        forge.addListener((ServerStoppedEvent e) -> {
            ADDED.clear();
            TIERS.clear();
            FOLDED.clear();
            FOLD_TARGETS.clear();
        });
    }

    /** The worlds Camafy added to Ad Astra's planets, with the tier each needs. Server thread. */
    public static Map<ResourceKey<Level>, Integer> added() {
        return Map.copyOf(ADDED);
    }

    private static void refresh(MinecraftServer server, boolean resync) {
        if (!CamafyConfig.genesisRocketsReachBodies()) {
            if ((!ADDED.isEmpty() || !FOLDED.isEmpty()) && look()) {
                unfoldAll();
                ADDED.keySet().forEach(k -> {
                    planets.remove(k);
                    launchDimensions.remove(k);
                });
                ADDED.clear();
                if (resync) resyncAll(server);
            }
            return;
        }
        if (!look()) return;
        boolean folded = fold(server);
        ServerLevel overworld = server.overworld();
        List<Celestials.Body> bodies = Celestials.bodies(overworld);
        if (bodies.isEmpty()) return;
        Map<ResourceLocation, Celestials.Body> byId = new HashMap<>();
        for (Celestials.Body b : bodies) byId.put(b.id(), b);
        Map<ResourceKey<Level>, Integer> wanted = new LinkedHashMap<>();
        for (Celestials.Body b : bodies) {
            if (b.kind() != Celestials.Kind.BODY) continue;
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, b.id());
            ServerLevel world = server.getLevel(key);
            if (world == null || ClosedDimensions.isClosed(world) || Celestials.isSpace(world)) continue;
            if (FOLD_TARGETS.containsKey(key)) continue; // stands for a folded planet of Ad Astra's
            if (planets.containsKey(key) && !ADDED.containsKey(key)) continue; // Ad Astra's own entry
            wanted.put(key, tier(b, byId));
        }
        Map<ResourceKey<Level>, Integer> mine = new LinkedHashMap<>(ADDED);
        mine.keySet().removeAll(FOLD_TARGETS.keySet());
        if (wanted.equals(mine) && wanted.keySet().stream().allMatch(planets::containsKey)) {
            if (folded && resync) resyncAll(server);
            return;
        }
        boolean changed = folded;
        for (ResourceKey<Level> gone : new ArrayList<>(ADDED.keySet())) {
            if (!wanted.containsKey(gone) && !FOLD_TARGETS.containsKey(gone)) {
                planets.remove(gone);
                launchDimensions.remove(gone);
                ADDED.remove(gone);
                changed = true;
            }
        }
        List<String> named = new ArrayList<>();
        for (Map.Entry<ResourceKey<Level>, Integer> e : wanted.entrySet()) {
            ResourceKey<Level> key = e.getKey();
            if (ADDED.get(key) != null && ADDED.get(key).equals(e.getValue()) && planets.containsKey(key)) continue;
            Object entry = entry(key, e.getValue(), systemOf(byId.get(key.location()), byId));
            if (entry == null) return;
            planets.put(key, entry);
            launchDimensions.put(key, key);
            ADDED.put(key, e.getValue());
            named.add(key.location() + " (tier " + e.getValue() + ")");
            changed = true;
        }
        if (!named.isEmpty()) {
            Camafy.LOGGER.info("Ad Astra's rockets reach VS Genesis' bodies: {} added to its planets (genesis.rocketsReachGenesisBodies)", String.join(", ", named));
        }
        if (changed && resync) resyncAll(server);
    }

    /**
     * Folds Ad Astra's planets redirected to a Genesis body's world into that body, and gives back the ones whose
     * redirect is gone (see the class notes). True when Ad Astra's data changed.
     */
    private static boolean fold(MinecraftServer server) {
        if (!FOLD) return false;
        boolean changed = false;
        // given back: a folded planet whose redirect no longer leads to the same body
        for (ResourceKey<Level> from : new ArrayList<>(FOLDED.keySet())) {
            ResourceKey<Level> to = foldTarget(server, from);
            if (to == null || !from.equals(FOLD_TARGETS.get(to))) {
                unfold(from);
                changed = true;
            }
        }
        for (ResourceKey<Level> from : new ArrayList<>(planets.keySet())) {
            if (FOLDED.containsKey(from) || ADDED.containsKey(from)) continue;
            ResourceKey<Level> to = foldTarget(server, from);
            if (to == null || FOLD_TARGETS.containsKey(to)) continue;
            Object original = planets.get(from);
            Object entry = foldedEntry(to, original);
            if (entry == null) return changed;
            int tier;
            try {
                tier = (int) pTier.invoke(original);
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
                return changed;
            }
            // the body's own entry, if it was added as a Genesis body before, gives way to the folded one
            planets.remove(from);
            launchDimensions.values().removeIf(from::equals);
            planets.put(to, entry);
            launchDimensions.put(to, to);
            FOLDED.put(from, original);
            FOLD_TARGETS.put(to, from);
            ADDED.put(to, tier);
            Camafy.LOGGER.info("Ad Astra's {} is VS Genesis' {} on the rocket screen (tier {}; worlds.redirectedDimensions)",
                    from.location(), to.location(), tier);
            changed = true;
        }
        return changed;
    }

    /** The Genesis body world Ad Astra's planet {@code from} is redirected to, or null when it isn't (or isn't there). */
    private static @Nullable ResourceKey<Level> foldTarget(MinecraftServer server, ResourceKey<Level> from) {
        ServerLevel fromLevel = server.getLevel(from);
        DimensionRedirects.Route r = DimensionRedirects.routeFor(from, fromLevel == null ? null : fromLevel.dimensionTypeId());
        if (r == null || r.near() != null) return null; // into space beside a body: an orbit, not a planet
        ResourceKey<Level> to = ResourceKey.create(Registries.DIMENSION, r.to());
        ServerLevel world = server.getLevel(to);
        if (world == null || ClosedDimensions.isClosed(world) || Celestials.isSpace(world)) return null;
        return Celestials.bodyOf(world) != null ? to : null;
    }

    /** The entry Ad Astra's planet gives the body it was folded into: its own values, the body's world and oxygen. */
    private static @Nullable Object foldedEntry(ResourceKey<Level> to, Object original) {
        try {
            boolean oxygen = (boolean) hasOxygen.invoke(oxygenApi, to);
            return planet.newInstance(to, oxygen, pTemperature.invoke(original), pGravity.invoke(original), pSolarPower.invoke(original),
                    pSolarSystem.invoke(original), pOrbit.invoke(original), pTier.invoke(original), List.of());
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return null;
        }
    }

    private static void unfold(ResourceKey<Level> from) {
        Object original = FOLDED.remove(from);
        ResourceKey<Level> to = null;
        for (Map.Entry<ResourceKey<Level>, ResourceKey<Level>> e : FOLD_TARGETS.entrySet()) {
            if (e.getValue().equals(from)) to = e.getKey();
        }
        if (to != null) {
            FOLD_TARGETS.remove(to);
            ADDED.remove(to);
            planets.remove(to);
            launchDimensions.remove(to);
        }
        if (original != null) {
            planets.put(from, original);
            launchDimensions.put(from, from);
        }
    }

    private static void unfoldAll() {
        for (ResourceKey<Level> from : new ArrayList<>(FOLDED.keySet())) unfold(from);
    }

    /** Ad Astra's planets folded into Genesis bodies: planet world -> body world. Server thread. */
    public static Map<ResourceKey<Level>, ResourceKey<Level>> folded() {
        Map<ResourceKey<Level>, ResourceKey<Level>> out = new LinkedHashMap<>();
        FOLD_TARGETS.forEach((to, from) -> out.put(from, to));
        return out;
    }

    /** The tier a rocket needs for this body (see the class notes). */
    private static int tier(Celestials.Body body, Map<ResourceLocation, Celestials.Body> byId) {
        Integer listed = listedTier(body.id());
        if (listed != null) return listed;
        return TIERS.computeIfAbsent(body.id(), id -> {
            if (EARTH.equals(body.parent())) return 1;
            Celestials.Body earth = byId.get(EARTH);
            Celestials.Body star = rootStar(body, byId);
            Celestials.Body earthStar = earth == null ? null : rootStar(earth, byId);
            if (star == null || earthStar == null || !star.id().equals(earthStar.id())) return 4;
            // a moon of a planet goes by its planet's distance
            Celestials.Body planet = body;
            while (planet.parent() != null && !planet.parent().equals(star.id())) {
                Celestials.Body up = byId.get(planet.parent());
                if (up == null) break;
                planet = up;
            }
            double earthDistance = earth.position().distanceTo(star.position());
            if (earthDistance <= 0.0) return 3;
            double ratio = planet.position().distanceTo(star.position()) / earthDistance;
            return ratio >= 0.6 && ratio <= 1.6 ? 2 : 3;
        });
    }

    private static @Nullable Integer listedTier(ResourceLocation id) {
        for (String raw : CamafyConfig.genesisRocketTiers()) {
            int eq = raw.indexOf('=');
            if (eq <= 0) continue;
            try {
                if (new ResourceLocation(raw.substring(0, eq).trim()).equals(id)) {
                    return Math.max(1, Integer.parseInt(raw.substring(eq + 1).trim()));
                }
            } catch (RuntimeException ignored) {
                // a malformed entry is skipped (the config's check refuses most)
            }
        }
        return null;
    }

    private static @Nullable Celestials.Body rootStar(Celestials.Body body, Map<ResourceLocation, Celestials.Body> byId) {
        Celestials.Body at = body;
        for (int i = 0; i < 16 && at != null; i++) {
            if (at.kind() == Celestials.Kind.STAR) return at;
            if (at.parent() == null) return null;
            at = byId.get(at.parent());
        }
        return null;
    }

    private static ResourceLocation systemOf(@Nullable Celestials.Body body, Map<ResourceLocation, Celestials.Body> byId) {
        Celestials.Body earth = byId.get(EARTH);
        Celestials.Body star = body == null ? null : rootStar(body, byId);
        Celestials.Body earthStar = earth == null ? null : rootStar(earth, byId);
        if (star == null || earthStar == null || star.id().equals(earthStar.id())) return AD_ASTRA_SYSTEM;
        return star.id();
    }

    private static @Nullable Object entry(ResourceKey<Level> key, int tier, ResourceLocation system) {
        try {
            boolean oxygen = (boolean) hasOxygen.invoke(oxygenApi, key);
            ResourceKey<Level> orbit = ResourceKey.create(Registries.DIMENSION, Celestials.SPACE);
            return planet.newInstance(key, oxygen, (short) 15, 9.807F, 16, system, Optional.of(orbit), tier, List.of());
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return null;
        }
    }

    private static void resyncAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            try {
                sync.invoke(null, p);
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
                return;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean look() {
        if (looked) return works;
        looked = true;
        try {
            Class<?> data = Class.forName("earth.terrarium.adastra.common.planets.AdAstraData");
            planets = (Map<ResourceKey<Level>, Object>) data.getMethod("planets").invoke(null);
            Field f = data.getDeclaredField("DIMENSIONS_TO_PLANETS");
            f.setAccessible(true);
            launchDimensions = (Map<ResourceKey<Level>, ResourceKey<Level>>) f.get(null);
            Class<?> record = Class.forName("earth.terrarium.adastra.api.planets.Planet");
            planet = record.getConstructor(ResourceKey.class, boolean.class, short.class, float.class, int.class,
                    ResourceLocation.class, Optional.class, int.class, List.class);
            pTemperature = record.getMethod("temperature");
            pGravity = record.getMethod("gravity");
            pSolarPower = record.getMethod("solarPower");
            pSolarSystem = record.getMethod("solarSystem");
            pOrbit = record.getMethod("orbit");
            pTier = record.getMethod("tier");
            sync = Class.forName("earth.terrarium.adastra.AdAstra").getMethod("onDatapackSync", ServerPlayer.class);
            Class<?> oxygen = Class.forName("earth.terrarium.adastra.api.systems.OxygenApi");
            oxygenApi = oxygen.getField("API").get(null);
            hasOxygen = oxygen.getMethod("hasOxygen", ResourceKey.class);
            works = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("Ad Astra's planet data is not where Camafy looks: rockets reach only Ad Astra's own planets ({})", e.toString());
            works = false;
        }
        return works;
    }

    private static void fail(Throwable t) {
        if (works) Camafy.LOGGER.warn("Ad Astra's rockets to VS Genesis' bodies stopped", t);
        works = false;
    }

    /** For a log line or a command: the added worlds and tiers. */
    public static String describe() {
        if (ADDED.isEmpty()) return "none";
        // folded planets are in ADDED under their body, with the planet's tier
        List<String> out = new ArrayList<>();
        ADDED.forEach((k, t) -> out.add(String.format(Locale.ROOT, "%s tier %d", k.location(), t)));
        return String.join(", ", out);
    }
}
