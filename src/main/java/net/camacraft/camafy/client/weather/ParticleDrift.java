package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.weather.Wind;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Particles drift with the wind ({@code weather.particlesDriftWithWind} in camafy-client.toml). Every particle that
 * moves by vanilla's rules (its tick moves it through {@code Particle.move}: smoke, campfire smoke, dust, falling
 * leaves, snowflakes, rain splashes, drips, flames, explosion smoke, most mods' particles) has its velocity eased toward the
 * wind's ({@link Wind#at}, More Weathers' base breeze and every storm's wind) each tick, by its weight: fully for
 * what has no weight to it, less the harder it falls (a particle's {@code gravity}: 0.06 is a drip, 1 a falling
 * block's dust), and not at all under a roof or underground (the column's heightmap: a draught indoors would look
 * wrong). The wind is sampled once per 8-block cell per tick and shared between the particles in it (thousands of
 * particles, several threads with AsyncParticles: everything here is lock-free), so the cost is a few hash lookups
 * per particle. Particles that steer themselves (portal and enchantment particles, vibrations) set their position
 * outright and never move through {@code move}, so they are untouched; {@code weather.particleDriftExcluded} names more.
 * The owner (2026-10-17): "More Weathers wind should have an influence on particles movement."
 *
 * <p>Since 0.1.43 a particle that is placed rather than thrown never drifts ({@link #placed}): one that enters its
 * first move with no motion of its own and no gravity (vanilla's block markers, the picture of a barrier or a light
 * block drawn for a creative player holding the item, which do pass through {@code move} with a zero step every tick;
 * the elder guardian's face; a firework's flash), and the marker classes by name whatever their motion. 0.1.42 eased
 * those toward the wind like smoke, so the markers of light blocks and barriers blew away (the owner, 2026-10-18:
 * "every type of particle is being pushed, even the light block and barrier block particles which is hilarious but
 * not intentional"). {@code -Dcamafy.particleDriftPlaced=false} puts the 0.1.42 behaviour back for a run.
 *
 * @since 0.1.42
 */
public final class ParticleDrift {
    /** The share of the gap to the wind's velocity closed each tick at full weight. */
    private static final double FOLLOW = 0.08;
    private static final int CELL_SHIFT = 3;
    private static final int MAX_CACHE = 4096;

    private record Sample(long tick, double x, double z) {}

    private static final Map<Long, Sample> CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Boolean> EXCLUDED = new ConcurrentHashMap<>();
    /** Particles that are a picture at a place, never a thing in the air, whatever motion they carry. @since 0.1.43 */
    private static final Set<String> PLACED_CLASSES = Set.of(
            "net.minecraft.client.particle.BlockMarker",
            "net.minecraft.client.particle.MobAppearanceParticle");
    private static final boolean PLACED_RULE = !"false".equalsIgnoreCase(System.getProperty("camafy.particleDriftPlaced"));
    private static volatile Level cacheLevel;

    // the config, read once a tick (a ConfigValue read walks the config's map: too dear per particle)
    private static volatile long configTick = Long.MIN_VALUE;
    private static volatile boolean on;
    private static volatile double strength = 1.0;

    private ParticleDrift() {}

    /** Whether the drift is on (the config, read once a tick). */
    public static boolean on(ClientLevel level) {
        if (level == null) return false;
        long tick = level.getGameTime();
        if (tick != configTick) {
            on = CamafyClientConfig.particlesDriftWithWind();
            strength = on ? CamafyClientConfig.particleDriftStrength() : 0.0;
            configTick = tick;
            if (level != cacheLevel) {
                CACHE.clear();
                cacheLevel = level;
            } else if (CACHE.size() > MAX_CACHE) {
                CACHE.clear();
            }
        }
        return on && strength > 0.0;
    }

    /**
     * How much of the gap between a particle's velocity and the wind's it closes this tick (0: left alone): its
     * weight by gravity, nothing where the column is covered, nothing for an excluded or unrendered particle.
     */
    public static double follow(Particle particle, ClientLevel level, double x, double y, double z, float gravity) {
        if (excluded(particle)) return 0.0;
        int bx = Mth.floor(x), bz = Mth.floor(z);
        LevelChunk chunk = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null) return 0.0;
        if (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx & 15, bz & 15) + 1 > y) return 0.0;
        double weight = gravity <= 0.0F ? 1.0 : Mth.clamp(1.0 - gravity, 0.25, 1.0);
        return FOLLOW * strength * weight;
    }

    /**
     * Whether a particle is placed rather than thrown, decided as it enters its first move: no motion of its own
     * (velocity exactly zero on every axis) and no gravity, or one of the marker classes. A placed particle never
     * drifts. Everything that moves by vanilla's rules carries some velocity or gravity from its first tick (campfire
     * smoke rises, a drip falls, smoke and flames start with a random push), so this leaves them alone.
     *
     * @since 0.1.43
     */
    public static boolean placed(Particle particle, double xd, double yd, double zd, float gravity) {
        if (!PLACED_RULE) return false;
        if (xd == 0.0 && yd == 0.0 && zd == 0.0 && gravity == 0.0F) return true;
        return PLACED_CLASSES.contains(particle.getClass().getName());
    }

    private static boolean excluded(Particle particle) {
        Class<?> cls = particle.getClass();
        Boolean known = EXCLUDED.get(cls);
        if (known != null) return known;
        boolean out = false;
        try {
            ParticleRenderType type = particle.getRenderType();
            out = type == ParticleRenderType.NO_RENDER;
        } catch (RuntimeException ignored) {
        }
        if (!out) {
            String name = cls.getName();
            List<? extends String> list = CamafyClientConfig.particleDriftExcluded();
            for (String prefix : list) {
                if (!prefix.isEmpty() && name.startsWith(prefix)) {
                    out = true;
                    break;
                }
            }
        }
        EXCLUDED.put(cls, out);
        return out;
    }

    /** The wind at a point in blocks per tick (x and z; the wind field is horizontal), sampled per 8-block cell per tick. */
    public static double windX(ClientLevel level, double x, double y, double z) {
        return sample(level, x, y, z).x;
    }

    public static double windZ(ClientLevel level, double x, double y, double z) {
        return sample(level, x, y, z).z;
    }

    private static Sample sample(ClientLevel level, double x, double y, double z) {
        int cx = Mth.floor(x) >> CELL_SHIFT, cy = Mth.floor(y) >> CELL_SHIFT, cz = Mth.floor(z) >> CELL_SHIFT;
        long key = ((long) (cx & 0x1FFFFF) << 42) | ((long) (cy & 0x1FFFFF) << 21) | (cz & 0x1FFFFF);
        long tick = level.getGameTime();
        Sample s = CACHE.get(key);
        if (s != null && s.tick == tick) return s;
        Vec3 wind = Wind.at(level, (cx << CELL_SHIFT) + 4.0, (cy << CELL_SHIFT) + 4.0, (cz << CELL_SHIFT) + 4.0);
        s = new Sample(tick, wind.x / 20.0, wind.z / 20.0);
        CACHE.put(key, s);
        return s;
    }

    /** For the harness: cells sampled this session. */
    public static int cachedCells() {
        return CACHE.size();
    }
}
