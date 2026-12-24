package net.camacraft.camafy.client.compat.particular;

import net.camacraft.camafy.compat.space.Air;
import net.minecraft.world.entity.LivingEntity;

/**
 * Patch {@code particular_breath_needs_air} (0.1.167): Particular shows a body's breath wherever it is cold, and the game
 * gets colder with height, so a player climbing out of the atmosphere breathed out clouds while running out of air. Breath
 * shows as far as there is air for it ({@link Air#visibleBreath}): none in space or on the Moon, and thinner and thinner
 * above the clouds where Full Stop's air thins.
 */
public final class BreathNeedsAir {
    private BreathNeedsAir() {
    }

    /** Whether this puff of {@code body}'s breath is left out. */
    public static boolean hidden(LivingEntity body) {
        double visible = Air.visibleBreath(body.level(), body.blockPosition());
        return visible < 1.0 && body.level().random.nextDouble() >= visible;
    }
}
