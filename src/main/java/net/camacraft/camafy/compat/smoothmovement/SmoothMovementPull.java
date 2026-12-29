package net.camacraft.camafy.compat.smoothmovement;

import net.camacraft.camafy.compat.gravity.GravitySources;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * What pulls a body in the time Smooth Movement adds to its tick (0.1.170, patch {@code smooth_movement_pull}).
 *
 * <p>On a lagging server Smooth Movement 3.x moves a mob further in each tick, and works the added time out with the
 * full {@code forge:entity_gravity}, whatever really pulls the body. Two kinds are pulled by less:
 * <ul>
 *   <li>a body without gravity (a bee, a parrot, a vex): it sank with every late tick, down to the ground;</li>
 *   <li>a body on a world with Ad Astra's gravity, which is a push up at the start of each tick: the added time went
 *       without that push, so a mob on the Moon fell almost as fast as on Earth.</li>
 * </ul>
 * {@code mixin.smoothmovement.LivingEntityStretchedPullMixin}; {@code -Dcamafy.smoothMovementPull=false} keeps it out.
 */
public final class SmoothMovementPull {
    private SmoothMovementPull() {
    }

    /**
     * The pull {@code LivingEntity.travel} goes on with: none for a body without gravity that Smooth Movement moves (a
     * mob on the server). The game asks for the flag itself wherever it uses the number, except in a glide, which keeps it.
     */
    public static double of(LivingEntity body, double pull) {
        if (pull == 0.0 || !body.isNoGravity() || body.isFallFlying()) return pull;
        return body.level().isClientSide || body instanceof Player ? pull : 0.0;
    }

    /** The speed a body gains in a tick of the added time, with Ad Astra's push in it. */
    public static Vec3 lifted(LivingEntity body, Vec3 gain, double verticalDrag) {
        double lift = GravitySources.adAstraLift(body);
        return lift == 0.0 ? gain : gain.add(0.0, lift * verticalDrag, 0.0);
    }
}
