package net.camacraft.camafy.mob.herd;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;

/**
 * What one herd member is doing (0.1.112): kept in memory only, on the server thread; a panic or a charge lasts
 * seconds, so nothing is saved with the world.
 */
final class HerdState {
    /** The herd it was given at joining; its settings are looked up again on every use (a reload changes them). */
    final HerdRules.Group joinedAs;
    /** Game time the panic ends at (no panic at or after it). */
    long fleeUntil = -1;
    /** The last alarm's wave and when it came. */
    long wave = -1;
    long alarmedAt = -1;
    long propagatedAt = -1000000;
    @Nullable WeakReference<Entity> threat;
    Vec3 threatPos = Vec3.ZERO;

    boolean charging;
    @Nullable WeakReference<LivingEntity> chargeTarget;
    long chargeUntil;
    int hitsLeft;
    long nextHitAt;
    int hitsLanded;

    HerdState(HerdRules.Group joinedAs) {
        this.joinedAs = joinedAs;
    }

    /** Where the danger is now: the attacker while it is around, else where it was. */
    Vec3 threatPos(net.minecraft.world.level.Level level) {
        Entity t = threat == null ? null : threat.get();
        if (t != null && t.isAlive() && t.level() == level) threatPos = t.position();
        return threatPos;
    }

    @Nullable LivingEntity chargeTarget() {
        return chargeTarget == null ? null : chargeTarget.get();
    }
}
