package net.camacraft.camafy.compat.gravity;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeMod;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The separate sources of gravity that {@link Gravity#strength} and
 * {@link Gravity#ambientStrength} combine, for tests, debug readouts and callers that need one
 * of them alone. Every bridge to another mod is reflective and fails soft: without the mod, or
 * after its API changed, it answers "no change" (1.0, false), and the first failure is logged.
 *
 * <p>How the space mods make gravity (read from the jars in the user's pack):
 * <ul>
 * <li><b>Forge's {@code forge:entity_gravity} attribute</b> (default 0.08): what vanilla
 *     {@code LivingEntity.travel} pulls a living entity down by each tick. Gravity Unbound
 *     applies its strength through it, slow falling adds a modifier, and any mod that wants
 *     low gravity the standard way uses it.</li>
 * <li><b>The no-gravity flag.</b> VS Genesis (0.7.3) sets {@code setNoGravity(true)} on every
 *     entity added to its space dimensions ({@code genesis:great_unknown},
 *     {@code genesis:subspace}) and clears it everywhere else; vanilla then skips gravity
 *     entirely. It also zeroes Valkyrien Skies' ship gravity there.</li>
 * <li><b>Ad Astra</b> (1.15) ignores the attribute. Each planet has a gravity (Earth 9.807,
 *     Moon 1.622, every orbit 0 m/s²); {@code GravityApi.getGravity(Entity)} gives it as a
 *     fraction of Earth's at the entity's eyes (its Gravity Normalizer overrides included) and
 *     fires an event other mods may answer. Its {@code LivingEntity.travel} hook replaces
 *     vanilla movement with its own floating at a fraction of {@value #AD_ASTRA_ZERO_G} or
 *     less, and otherwise adds {@code 0.08 × (1 - fraction)} upward each tick; items, arrows,
 *     boats, minecarts, TNT, hooks and thrown items get the same correction at their own
 *     gravity. Falling blocks, XP orbs and other mods' entities keep Earth gravity.</li>
 * </ul>
 * Nothing here caches across ticks except the per-dimension Genesis answer.
 */
public final class GravitySources {
    /** Vanilla's gravity for living entities, blocks per tick squared (the attribute's default). */
    public static final double VANILLA_ACCEL = 0.08;
    /** At or below this fraction of Earth, Ad Astra's travel hook floats living entities instead. */
    public static final float AD_ASTRA_ZERO_G = 0.05F;

    private GravitySources() {}

    // ---- the Forge attribute ---------------------------------------------------------------

    /**
     * The id of vanilla's slow-falling modifier on {@code forge:entity_gravity}
     * ({@code LivingEntity.SLOW_FALLING_ID}), which travel() adds while a slow-falling entity
     * isn't rising, standing included.
     */
    public static final UUID SLOW_FALLING_ID = UUID.fromString("A5B6CF2A-2F7C-31EF-9022-7C3E7D5E6ABA");

    /**
     * The entity's {@code forge:entity_gravity} as a multiple of its default 0.08; 1.0 for an
     * entity without the attribute (anything not living) and exactly 1.0 when it is unmodified.
     * {@code exclude} names one modifier to leave out (the gravity mod's own, see
     * {@link GravityProvider#strengthModifierId}). Vanilla's slow falling is always left out: it
     * brakes a descent (and is on while standing), it doesn't make anything lighter, so a
     * slow-falling rider still weighs its weight and a rope still swings at full gravity.
     */
    public static double attributeRatio(Entity entity, @Nullable UUID exclude) {
        if (!(entity instanceof LivingEntity living)) return 1.0;
        AttributeInstance attribute = living.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (attribute == null) return 1.0;
        double value = attribute.getValue();
        AttributeModifier own = exclude != null ? attribute.getModifier(exclude) : null;
        AttributeModifier slowFalling = attribute.getModifier(SLOW_FALLING_ID);
        if (own != null || slowFalling != null) value = valueWithout(attribute, own, slowFalling);
        if (value == VANILLA_ACCEL) return 1.0;
        double ratio = value / VANILLA_ACCEL;
        return Double.isFinite(ratio) ? ratio : 1.0;
    }

    /** {@code AttributeInstance.calculateValue} with up to two modifiers left out. */
    private static double valueWithout(AttributeInstance attribute, @Nullable AttributeModifier a, @Nullable AttributeModifier b) {
        double base = attribute.getBaseValue();
        for (AttributeModifier m : attribute.getModifiers(AttributeModifier.Operation.ADDITION)) {
            if (m != a && m != b) base += m.getAmount();
        }
        double value = base;
        for (AttributeModifier m : attribute.getModifiers(AttributeModifier.Operation.MULTIPLY_BASE)) {
            if (m != a && m != b) value += base * m.getAmount();
        }
        for (AttributeModifier m : attribute.getModifiers(AttributeModifier.Operation.MULTIPLY_TOTAL)) {
            if (m != a && m != b) value *= 1.0 + m.getAmount();
        }
        return attribute.getAttribute().sanitizeValue(value);
    }

    // ---- VS Genesis --------------------------------------------------------------------------

    private static final boolean GENESIS = ModPresence.isLoaded("genesis");
    private static final Map<ResourceKey<Level>, Boolean> GENESIS_SPACE = new ConcurrentHashMap<>();
    private static final ResourceLocation GENESIS_GREAT_UNKNOWN = ResourceLocation.fromNamespaceAndPath("genesis", "great_unknown");
    private static final ResourceLocation GENESIS_SUBSPACE = ResourceLocation.fromNamespaceAndPath("genesis", "subspace");
    @Nullable
    private static volatile MethodHandle genesisMiniScale;
    private static volatile boolean genesisLooked;

    /**
     * Whether this is one of VS Genesis's zero-gravity space dimensions (the Great Unknown and
     * subspace: its "mini-scale" dimensions, where entities are flagged no-gravity and ships
     * have none). Answered once per dimension.
     */
    public static boolean isGenesisSpace(Level level) {
        return level != null && isGenesisSpace(level.dimension());
    }

    /**
     * {@link #isGenesisSpace(Level)} by dimension key, for when the level doesn't exist yet
     * (server start, before the levels are built).
     *
     * @since 0.1.8
     */
    public static boolean isGenesisSpace(ResourceKey<Level> dimension) {
        if (!GENESIS || dimension == null) return false;
        Boolean known = GENESIS_SPACE.get(dimension);
        if (known != null) return known;
        boolean space = askGenesis(dimension);
        GENESIS_SPACE.put(dimension, space);
        return space;
    }

    private static boolean askGenesis(ResourceKey<Level> dimension) {
        if (!genesisLooked) {
            genesisLooked = true;
            try {
                genesisMiniScale = MethodHandles.publicLookup().findStatic(Class.forName("shipwrights.genesis.GenesisMod"),
                        "isMiniScale", MethodType.methodType(boolean.class, ResourceLocation.class));
            } catch (Throwable t) {
                Camafy.LOGGER.info("VS Genesis: GenesisMod.isMiniScale is unavailable ({}); using its known space dimensions", t.toString());
            }
        }
        ResourceLocation id = dimension.location();
        MethodHandle handle = genesisMiniScale;
        if (handle != null) {
            try {
                return (boolean) handle.invokeExact(id);
            } catch (Throwable t) {
                genesisMiniScale = null;
                Camafy.LOGGER.warn("VS Genesis: isMiniScale failed; using its known space dimensions", t);
            }
        }
        return id.equals(GENESIS_GREAT_UNKNOWN) || id.equals(GENESIS_SUBSPACE);
    }

    // ---- Ad Astra ----------------------------------------------------------------------------

    /** Whether Ad Astra is installed and its gravity API answered. */
    public static boolean adAstraActive() {
        return AdAstra.READY;
    }

    /**
     * Ad Astra's gravity for this entity as a fraction of Earth's (1.0 without Ad Astra, 0 in
     * its orbits), exactly as its own hooks read it: the entity's position on the server (its
     * Gravity Normalizer included), the synced planet data for the local player on the client,
     * each passed through Ad Astra's gravity event (so a mod that overrides it for an entity,
     * like Gravity Unbound inside its fields, is heard). The same value is returned for every
     * call about one entity within one tick of one thread.
     */
    public static float adAstraFraction(Entity entity) {
        if (!AdAstra.READY || entity == null) return 1.0F;
        return AdAstra.fraction(entity);
    }

    /** Ad Astra's gravity at a position (fraction of Earth), for things with no entity; 1.0 without Ad Astra. */
    public static float adAstraFraction(Level level, BlockPos pos) {
        if (!AdAstra.READY || level == null) return 1.0F;
        return AdAstra.fraction(level, pos);
    }

    /**
     * The gravity Ad Astra gives a whole dimension, as a fraction of Earth's: its planet data
     * (Moon 1.622 / 9.807, Mars 3.72076 / 9.807, every orbit 0, addon planets included), read
     * through its {@code PlanetApi} and {@code GravityApi}. NaN where Ad Astra gives the
     * dimension none: no planet or orbit in its data is that dimension, Ad Astra isn't
     * installed, its {@code disableGravity} setting is on (then everything is Earth gravity), or
     * its API couldn't be read. Gravity Normalizers and the per-entity event don't enter into
     * it. Needs only the planet data, which Ad Astra loads with the datapacks (and syncs to
     * clients), so it works before the dimension's level exists.
     *
     * @since 0.1.8
     */
    public static double adAstraDimensionFraction(ResourceKey<Level> dimension) {
        if (!AdAstra.READY || dimension == null) return Double.NaN;
        return AdAstra.dimensionFraction(dimension);
    }

    /**
     * The upward speed (blocks per tick, added to {@code deltaMovement.y}) Ad Astra's travel hook
     * gives this living entity at the START of its move this tick, before the move and before
     * vanilla's own gravity: {@code 0.08 × (1 - fraction)} on a planet, which nets vanilla's
     * 0.08 down to the planet's pull. 0 without Ad Astra, at Earth gravity, in orbit (Ad Astra
     * floats the entity instead), in water or lava, gliding, slow falling, in creative flight,
     * and wherever Ad Astra's gravity event reads 1 (Gravity Unbound's fields).
     */
    public static double adAstraLift(Entity entity) {
        if (!AdAstra.READY || !(entity instanceof LivingEntity living)) return 0.0;
        if (living instanceof Player player && player.getAbilities().flying) return 0.0;
        float fraction = adAstraFraction(entity);
        if (fraction >= 1.0F || fraction <= AD_ASTRA_ZERO_G) return 0.0;
        if (living.isInWater() || living.isInLava() || living.isFallFlying() || living.hasEffect(MobEffects.SLOW_FALLING)) return 0.0;
        // Ad Astra's own arithmetic: velocity.y + (double) 0.08F - (double) (0.08F * gravity)
        return (double) 0.08F - (double) (0.08F * fraction);
    }

    /** The reflective Ad Astra bridge; loaded only when Ad Astra is present. */
    private static final class AdAstra {
        static final boolean READY;
        @Nullable
        static final MethodHandle ENTITY;
        @Nullable
        static final MethodHandle AT;
        @Nullable
        static final MethodHandle FIRE_EVENT;
        @Nullable
        static final MethodHandle DATA_GRAVITY;
        @Nullable
        static final Field DISABLE_GRAVITY;
        /** {@code PlanetApi.API.getPlanet(ResourceKey)} and {@code GravityApi.API.getGravity(ResourceKey)}. */
        @Nullable
        static final MethodHandle PLANET;
        @Nullable
        static final MethodHandle DIMENSION;
        static volatile boolean dimensionFailed;

        // client-only bits, looked up the first time the local player asks
        @Nullable
        static volatile MethodHandle localData;
        static volatile boolean localLooked;
        static volatile boolean failed;

        /** One cached answer per thread: consecutive questions about one entity in one tick. */
        static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);

        static final class Last {
            WeakReference<Entity> entity = new WeakReference<>(null);
            long time = Long.MIN_VALUE;
            float value;
        }

        static {
            boolean ready = false;
            MethodHandle entity = null, at = null, fire = null, dataGravity = null, planet = null, dimension = null;
            Field disable = null;
            if (ModPresence.isLoaded("ad_astra")) {
                try {
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    Class<?> api = Class.forName("earth.terrarium.adastra.api.systems.GravityApi");
                    Object instance = api.getField("API").get(null);
                    entity = lookup.findVirtual(api, "getGravity", MethodType.methodType(float.class, Entity.class)).bindTo(instance);
                    at = lookup.findVirtual(api, "getGravity", MethodType.methodType(float.class, Level.class, BlockPos.class)).bindTo(instance);
                    try {
                        Class<?> event = Class.forName("earth.terrarium.adastra.api.events.AdAstraEvents$EntityGravityEvent");
                        fire = lookup.findStatic(event, "fire", MethodType.methodType(float.class, Entity.class, float.class));
                        Class<?> data = Class.forName("earth.terrarium.adastra.api.systems.PlanetData");
                        dataGravity = lookup.findVirtual(data, "gravity", MethodType.methodType(float.class));
                    } catch (Throwable t) {
                        fire = null;
                        dataGravity = null;
                    }
                    try {
                        disable = Class.forName("earth.terrarium.adastra.common.config.AdAstraConfig").getField("disableGravity");
                    } catch (Throwable t) {
                        disable = null;
                    }
                    try {
                        Class<?> planets = Class.forName("earth.terrarium.adastra.api.planets.PlanetApi");
                        planet = lookup.findVirtual(planets, "getPlanet", MethodType.methodType(
                                        Class.forName("earth.terrarium.adastra.api.planets.Planet"), ResourceKey.class))
                                .bindTo(planets.getField("API").get(null))
                                .asType(MethodType.methodType(Object.class, ResourceKey.class));
                        dimension = lookup.findVirtual(api, "getGravity", MethodType.methodType(float.class, ResourceKey.class)).bindTo(instance);
                    } catch (Throwable t) {
                        planet = null;
                        dimension = null;
                        Camafy.LOGGER.info("Ad Astra: its per-dimension gravity can't be read ({}); ships keep Valkyrien Skies' gravity there", t.toString());
                    }
                    ready = true;
                    Camafy.LOGGER.info("Ad Astra detected: gravity readings include its planets and orbits");
                } catch (Throwable t) {
                    Camafy.LOGGER.warn("Ad Astra is present but its gravity API could not be read; its planets count as Earth gravity", t);
                }
            }
            READY = ready;
            ENTITY = entity;
            AT = at;
            FIRE_EVENT = fire;
            DATA_GRAVITY = dataGravity;
            DISABLE_GRAVITY = disable;
            PLANET = planet;
            DIMENSION = dimension;
        }

        static double dimensionFraction(ResourceKey<Level> dimension) {
            if (PLANET == null || DIMENSION == null || dimensionFailed || disabled()) return Double.NaN;
            try {
                // GravityApi.getGravity(key) is the planet's gravity / 9.807, or 1.0 for a
                // dimension without one; only a dimension in its planet data counts as set.
                if ((Object) PLANET.invokeExact(dimension) == null) return Double.NaN;
                float fraction = (float) DIMENSION.invokeExact(dimension);
                return Float.isFinite(fraction) && fraction >= 0.0F ? fraction : Double.NaN;
            } catch (Throwable t) {
                if (!dimensionFailed) {
                    dimensionFailed = true;
                    Camafy.LOGGER.error("Reading Ad Astra's planet gravity failed; ships keep Valkyrien Skies' gravity in its dimensions", t);
                }
                return Double.NaN;
            }
        }

        static float fraction(Entity entity) {
            if (failed) return 1.0F;
            Last last = LAST.get();
            long time = entity.level().getGameTime();
            if (last.time == time && last.entity.get() == entity) return last.value;
            float value = sanitize(read(entity));
            last.entity = new WeakReference<>(entity);
            last.time = time;
            last.value = value;
            return value;
        }

        private static float read(Entity entity) {
            try {
                if (entity.level().isClientSide() && entity instanceof Player player && player.isLocalPlayer()) {
                    Float local = localPlayer(player);
                    if (local != null) return local;
                }
                return (float) ENTITY.invokeExact(entity);
            } catch (Throwable t) {
                fail(t);
                return 1.0F;
            }
        }

        /**
         * Ad Astra moves the local player by the planet data the server syncs for its position
         * (not by the entity query), so read the same, through the gravity event.
         */
        @Nullable
        private static Float localPlayer(Player player) throws Throwable {
            if (FIRE_EVENT == null || DATA_GRAVITY == null || disabled()) return null;
            if (!localLooked) {
                localLooked = true;
                try {
                    localData = MethodHandles.publicLookup().findStatic(Class.forName("earth.terrarium.adastra.client.utils.ClientData"),
                            "getLocalData", MethodType.methodType(Class.forName("earth.terrarium.adastra.api.systems.PlanetData")));
                } catch (Throwable t) {
                    localData = null;
                }
            }
            MethodHandle handle = localData;
            if (handle == null) return null;
            Object data = handle.invoke();
            if (data == null) return null;
            float gravity = (float) DATA_GRAVITY.invoke(data);
            return (float) FIRE_EVENT.invokeExact((Entity) player, gravity);
        }

        static float fraction(Level level, BlockPos pos) {
            if (failed || disabled()) return 1.0F;
            try {
                // Ad Astra's own getGravity(Level, BlockPos) reads its normalizer data on a server
                // level and the dimension's planet on a client one.
                return sanitize((float) AT.invokeExact(level, pos));
            } catch (Throwable t) {
                fail(t);
                return 1.0F;
            }
        }

        /** Ad Astra's {@code disableGravity} setting, which switches its whole gravity system off. */
        private static boolean disabled() {
            try {
                return DISABLE_GRAVITY != null && DISABLE_GRAVITY.getBoolean(null);
            } catch (Throwable t) {
                return false;
            }
        }

        private static float sanitize(float fraction) {
            return Float.isFinite(fraction) && fraction >= 0.0F ? fraction : 1.0F;
        }

        private static void fail(Throwable t) {
            if (failed) return;
            failed = true;
            Camafy.LOGGER.error("Reading Ad Astra's gravity failed; its planets count as Earth gravity for the rest of this session", t);
        }
    }
}
