package net.camacraft.camafy.weight;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Lets a mod decide how heavy its own entities are (a robot whose mass depends on its parts,
 * a vehicle that knows its cargo). Registered with {@link Weights#registerProvider}; providers are
 * asked in registration order before any of Camafy's own rules, and the first answer wins.
 *
 * <p>Same shape as WeightRS's {@code com.weightrs.api.EntityWeightProvider}, so that interface
 * can simply extend this one.
 */
@FunctionalInterface
public interface EntityWeightProvider {

    /**
     * @param entity the entity being weighed (server or client side)
     * @return the entity's TOTAL weight in kilograms, carried items included, or {@code null} to
     *         defer to the next provider and then Camafy's own calculation. The answer is cached like
     *         any other, and must not ask {@link Weights} about the same entity (that would recurse).
     */
    @Nullable
    Double getWeightKg(Entity entity);
}
