package net.camacraft.camafy.weight;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.entity.PartEntity;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * How heavy things are, in kilograms: the one mass model behind WeightRS (ships feel what stands
 * on them) and Full Stop (collisions and impacts), so the two agree on how heavy a cow is.
 *
 * <p>An entity's body mass is decided by the first rule that applies:
 * <ol>
 *   <li>a registered {@link EntityWeightProvider} that answers (its answer is the whole total);</li>
 *   <li>{@code entityBlacklist}: weightless;</li>
 *   <li>a dropped item weighs its stack;</li>
 *   <li>an {@code entityWeights} override, scaled with size by volume so a calf isn't as heavy as a
 *   cow and a player Pehkui shrinks to 1/16 weighs 1/4096 as much ({@code scaleOverridesBySize},
 *   clamped to {@code minSizeFactor} .. {@code maxSizeFactor});</li>
 *   <li>otherwise hitbox volume × density ({@code entityDensities}, else {@code defaultDensityKgM3}),</li>
 * </ol>
 * then × {@code entityMultipliers} × {@code globalWeightMultiplier}. What it carries (inventory,
 * equipment, cargo) is added on top for the total, times {@code carriedWeightFraction} and capped at
 * {@code maxInventoryWeightKg}. A block item weighs a litre of its placed block by default
 * ({@code itemBlockMassMultiplier}), so a stack of 64 cobblestone is 154 kg rather than 154 tonnes.
 * See {@code config/camafy-weight.toml}.
 *
 * <p>Entity results are cached per entity for {@code inventoryScanIntervalTicks} (1 s by default),
 * or until its box changes size, so asking every tick is cheap and a resize counts at once.
 * Everything here is safe to call from the server and client threads, and before the config has
 * loaded (the defaults apply). Parts of a multipart entity (the ender
 * dragon's) weigh as the whole entity: hitting any part means hitting all of it.
 */
public final class Weights {
    private Weights() {}

    // ------------------------------------------------------------------
    // Entities
    // ------------------------------------------------------------------

    /** Total mass in kg: body plus everything carried. Cached. WeightRS's "entity weight". */
    public static double massKg(Entity entity) {
        return measure(entity).totalKg();
    }

    /**
     * Mass of the entity itself in kg, without what it carries. Cached. Use this where carried
     * items shouldn't count, e.g. impact physics tuned for bodies.
     */
    public static double bodyMassKg(Entity entity) {
        return measure(entity).bodyKg();
    }

    /**
     * Mass of what the entity carries (inventory, equipment, container contents) in kg, as it
     * counts toward {@link #massKg}: after {@code carriedWeightFraction} and capped at
     * {@code maxInventoryWeightKg}. Cached.
     */
    public static double carriedMassKg(Entity entity) {
        return measure(entity).carriedKg();
    }

    /** The full breakdown (body, carried, total and which rule applied). Cached. */
    public static EntityMass measure(Entity entity) {
        return MassCache.get(root(entity));
    }

    /** {@link #measure}, computed fresh and bypassing the cache (for debug commands). */
    public static EntityMass measureNow(Entity entity) {
        return MassModel.compute(root(entity));
    }

    /** {@link #massKg}, computed fresh and bypassing the cache (still honours providers and config). */
    public static double computeMassKg(Entity entity) {
        return measureNow(entity).totalKg();
    }

    /** Total mass of the entity plus everything riding it, however deep the stack, in kg. */
    public static double massWithPassengersKg(Entity entity) {
        return entity.getSelfAndPassengers().mapToDouble(Weights::massKg).sum();
    }

    /**
     * The entity's hitbox volume in m³ (one block = one metre), in its standing pose and at its
     * actual size. This is what the density rule multiplies.
     */
    public static double hitboxVolumeM3(Entity entity) {
        return MassModel.hitboxVolumeM3(root(entity));
    }

    // ------------------------------------------------------------------
    // Items
    // ------------------------------------------------------------------

    /** Mass in kg of ONE item of this stack (count ignored): override > block mass > default. */
    public static double itemMassKg(ItemStack stack) {
        return MassModel.itemMassKg(stack, WeightConfig.settings());
    }

    /** Mass in kg of the whole stack (one item × count). */
    public static double stackMassKg(ItemStack stack) {
        return MassModel.stackMassKg(stack, WeightConfig.settings());
    }

    /**
     * Mass in kg of one full block of {@code state}, if a block mass source (Valkyrien Skies)
     * knows it. Raw: no config multiplier applied. See {@link WeightSources}.
     */
    public static OptionalDouble blockMassKg(BlockState state) {
        return WeightSources.blockMassKg(state);
    }

    // ------------------------------------------------------------------
    // Hooks
    // ------------------------------------------------------------------

    /**
     * Lets a mod weigh entities itself; providers are asked in registration order, before any of
     * Camafy's rules. Safe to call during mod construction or setup.
     */
    public static void registerProvider(EntityWeightProvider provider) {
        MassModel.PROVIDERS.add(Objects.requireNonNull(provider, "provider"));
        MassCache.invalidateAll();
    }

    /** Registered providers, in the order they are asked. */
    public static List<EntityWeightProvider> providers() {
        return Collections.unmodifiableList(MassModel.PROVIDERS);
    }

    /** Forget one entity's cached weight, e.g. right after your mod changed its cargo. */
    public static void invalidate(Entity entity) {
        MassCache.invalidate(root(entity));
    }

    /** Forget every cached weight (after changing something that affects many entities). */
    public static void invalidateAll() {
        MassCache.invalidateAll();
    }

    private static Entity root(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        if (entity instanceof PartEntity<?> part && part.getParent() != null) return part.getParent();
        return entity;
    }
}
