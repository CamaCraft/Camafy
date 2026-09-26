package net.camacraft.camafy.physics;

import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * An entity and everything riding it, recursively: a horse, its rider, and whatever sits on the
 * rider's shoulders. Impact and weight maths want the whole stack, not just the direct
 * passengers {@link Entity#getPassengers()} returns.
 *
 * <p>Order is depth-first with each entity before its passengers, the same as vanilla's
 * {@code getSelfAndPassengers()}, but as a list or a sum instead of a stream.
 */
public final class EntityStack {
    private EntityStack() {}

    /** {@code start} followed by all its passengers, recursively. */
    public static List<Entity> selfAndPassengers(Entity start) {
        List<Entity> list = new ArrayList<>();
        collect(start, list);
        return list;
    }

    /** All passengers of {@code entity}, recursively, without the entity itself. */
    public static List<Entity> passengersRecursive(Entity entity) {
        List<Entity> list = new ArrayList<>();
        for (Entity passenger : entity.getPassengers()) {
            collect(passenger, list);
        }
        return list;
    }

    /** How many entities are in the stack, {@code entity} included. */
    public static int size(Entity entity) {
        int size = 1;
        for (Entity passenger : entity.getPassengers()) {
            size += size(passenger);
        }
        return size;
    }

    /**
     * The sum of {@code value} over the whole stack, {@code entity} included: the mass of a
     * horse with its rider, say. Allocation-free.
     */
    public static double sum(Entity entity, ToDoubleFunction<Entity> value) {
        double total = value.applyAsDouble(entity);
        for (Entity passenger : entity.getPassengers()) {
            total += sum(passenger, value);
        }
        return total;
    }

    /**
     * Whether {@code possibleAncestor} carries {@code possibleDescendant}, directly or through
     * other riders. Walks up from the descendant, so it costs the depth of the stack, not its
     * size. Same answer as vanilla's {@code possibleAncestor.hasIndirectPassenger(...)}.
     */
    public static boolean isInPassengerChain(Entity possibleAncestor, Entity possibleDescendant) {
        Entity vehicle = possibleDescendant.getVehicle();
        while (vehicle != null) {
            if (vehicle == possibleAncestor) return true;
            vehicle = vehicle.getVehicle();
        }
        return false;
    }

    private static void collect(Entity entity, List<Entity> into) {
        into.add(entity);
        for (Entity passenger : entity.getPassengers()) {
            collect(passenger, into);
        }
    }
}
