package net.camacraft.camafy.weight;

/**
 * How heavy an entity is and where the number came from, in kilograms. Handy for debug output
 * ("75 kg body + 12 kg carried, from an override").
 *
 * @param bodyKg    the entity itself, without anything it carries (what Full Stop's impacts use)
 * @param carriedKg its inventory, equipment or cargo as it counts (after
 *                  {@code carriedWeightFraction}, capped at {@code maxInventoryWeightKg}); 0 for
 *                  {@link Basis#PROVIDER}
 * @param totalKg   body plus carried, capped at {@code maxEntityWeightKg} (so it can be less than
 *                  the sum)
 * @param basis     which rule decided the body mass
 */
public record EntityMass(double bodyKg, double carriedKg, double totalKg, Basis basis) {

    public static final EntityMass BLACKLISTED = new EntityMass(0.0, 0.0, 0.0, Basis.BLACKLISTED);

    public enum Basis {
        /** An {@link EntityWeightProvider} answered; its value is the total. */
        PROVIDER,
        /** Listed in {@code entityBlacklist}: weightless. */
        BLACKLISTED,
        /** A dropped item, weighed by its stack. */
        ITEM_STACK,
        /** An {@code entityWeights} override. */
        OVERRIDE,
        /** Hitbox volume × density. */
        VOLUME
    }
}
