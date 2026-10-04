package net.camacraft.camafy.liquid;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidType;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The liquid registry: every {@link LiquidProperties} by id, and the fluids each one is bound to,
 * so {@code Liquids.at(level, pos)} answers for a liquid mod's fluids and for vanilla water and
 * lava alike. A mod that adds liquids registers the description and binds its still and flowing
 * fluids to it; a mod that reads liquids (a ship's buoyancy, a weather effect) asks here and never
 * names the liquid mod.
 *
 * <p>Thread-safe. The density, viscosity and temperature helpers fall back to the fluid's own
 * {@code FluidType} for fluids nobody described, so they answer for every fluid in the game.
 *
 * @since 0.1.17
 */
public final class Liquids {
    private static final Map<ResourceLocation, LiquidProperties> BY_ID = new ConcurrentHashMap<>();
    private static final Map<Fluid, LiquidProperties> BY_FLUID = Collections.synchronizedMap(new IdentityHashMap<>());

    /** Vanilla water, the baseline. */
    public static final LiquidProperties WATER = LiquidProperties.builder(new ResourceLocation("minecraft", "water"))
            .descriptionId("block.minecraft.water")
            .family("vanilla")
            .tint(0xFF3F76E4)
            .evaporation(LiquidProperties.EvaporationTrigger.NETHER, 1.0)
            .waterLike(true)
            .boatable(true)
            .coat(LiquidProperties.Coat.wet(200)) // ten seconds wet: fire goes out and doesn't catch
            .build();

    /** Vanilla lava. */
    public static final LiquidProperties LAVA = LiquidProperties.builder(new ResourceLocation("minecraft", "lava"))
            .descriptionId("block.minecraft.lava")
            .family("vanilla")
            .tint(0xFFFF6B00)
            .flowSpeed(5.0 / 30.0)
            .spreadDistance(3)
            .slopeFindDistance(2)
            .infiniteSource(false)
            .density(3100)
            .viscosity(6000)
            .temperature(1300)
            .lightLevel(15)
            .fog(0x991900, 1.0F)
            .breathability(LiquidProperties.Breathability.SUFFOCATES)
            .contactDamage(4.0F, 10, new ResourceLocation("minecraft", "lava"))
            .contactFire(15)
            .swimmable(false)
            .build();

    static {
        register(WATER);
        register(LAVA);
        bind(Fluids.WATER, WATER);
        bind(Fluids.FLOWING_WATER, WATER);
        bind(Fluids.LAVA, LAVA);
        bind(Fluids.FLOWING_LAVA, LAVA);
    }

    private Liquids() {}

    /** Registers (or replaces) a description. Returns it, for chaining into a field. */
    public static LiquidProperties register(LiquidProperties properties) {
        BY_ID.put(properties.id(), properties);
        return properties;
    }

    /** Binds a fluid (still or flowing) to its description; the fluid's queries answer with it. */
    public static void bind(Fluid fluid, LiquidProperties properties) {
        BY_FLUID.put(fluid, properties);
        BY_ID.putIfAbsent(properties.id(), properties);
    }

    public static Optional<LiquidProperties> get(ResourceLocation id) {
        return Optional.ofNullable(BY_ID.get(id));
    }

    public static Optional<LiquidProperties> of(Fluid fluid) {
        return fluid == null ? Optional.empty() : Optional.ofNullable(BY_FLUID.get(fluid));
    }

    public static Optional<LiquidProperties> of(FluidState state) {
        return state == null || state.isEmpty() ? Optional.empty() : of(state.getType());
    }

    /** The liquid at a position, if any (empty for air and for fluids nobody described). */
    public static Optional<LiquidProperties> at(BlockGetter level, BlockPos pos) {
        return of(level.getFluidState(pos));
    }

    /** Every described liquid, vanilla's included. */
    public static Collection<LiquidProperties> all() {
        return Collections.unmodifiableCollection(BY_ID.values());
    }

    /** Whether the fluid is one a liquid mod described (vanilla water and lava count). */
    public static boolean isDescribed(Fluid fluid) {
        return fluid != null && BY_FLUID.containsKey(fluid);
    }

    /** Density in kg/m3: the description's, else the fluid type's (Forge's default 1000). */
    public static double density(Fluid fluid) {
        LiquidProperties p = fluid == null ? null : BY_FLUID.get(fluid);
        if (p != null) return p.density();
        FluidType type = fluid == null ? null : fluid.getFluidType();
        return type == null ? 1000.0 : type.getDensity();
    }

    /** Viscosity: the description's, else the fluid type's (Forge's default 1000). */
    public static double viscosity(Fluid fluid) {
        LiquidProperties p = fluid == null ? null : BY_FLUID.get(fluid);
        if (p != null) return p.viscosity();
        FluidType type = fluid == null ? null : fluid.getFluidType();
        return type == null ? 1000.0 : type.getViscosity();
    }

    /** Temperature in kelvin: the description's, else the fluid type's (Forge's default 300). */
    public static double temperature(Fluid fluid) {
        LiquidProperties p = fluid == null ? null : BY_FLUID.get(fluid);
        if (p != null) return p.temperature();
        FluidType type = fluid == null ? null : fluid.getFluidType();
        return type == null ? 300.0 : type.getTemperature();
    }

    /**
     * Whether the liquid in this state acts as a solid block for a body moving into it at
     * {@code speedIntoMps} (metres per second, the body's speed toward the liquid; a negative or
     * zero speed is never solid): true when the liquid declares {@link LiquidProperties#solidAboveMps()}
     * above 0 and the speed reaches it. False for air and for fluids nobody described.
     *
     * @since 0.1.20
     */
    public static boolean actsSolid(FluidState state, double speedIntoMps) {
        if (state == null || state.isEmpty() || !(speedIntoMps > 0.0)) return false;
        LiquidProperties p = BY_FLUID.get(state.getType());
        return p != null && p.solidAboveMps() > 0.0 && speedIntoMps >= p.solidAboveMps();
    }

    /** Density of the fluid at a position relative to water (1 = water, 0 = none there). */
    public static double relativeDensityAt(BlockGetter level, BlockPos pos) {
        FluidState state = level.getFluidState(pos);
        return state.isEmpty() ? 0.0 : density(state.getType()) / 1000.0;
    }
}
