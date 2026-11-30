package net.camacraft.camafy.mob.herd;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;

/**
 * What one herd member is doing (0.1.112): kept in memory only, on the server thread; a panic or a charge lasts
 * seconds, so nothing is saved with the world. Since 0.1.114 it also holds how this member runs: when it bolts
 * ({@link #fleeFrom}), whom it follows, which way it is heading and its own scatter and pace.
 */
final class HerdState {
    /** The herd it was given at joining; its settings are looked up again on every use (a reload changes them). */
    final HerdRules.Group joinedAs;
    /** Game time the panic ends at (no panic at or after it). */
    long fleeUntil = -1;
    /** Game time the member bolts at: alarmed before it, it stands startled, looking at the danger. */
    long fleeFrom = -1;
    /** The last alarm's wave and when it came. */
    long wave = -1;
    long alarmedAt = -1;
    long propagatedAt = -1000000;
    @Nullable WeakReference<Entity> threat;
    Vec3 threatPos = Vec3.ZERO;

    /** The member this one runs behind (itself when it leads; null: on its own), and when it last looked for one. */
    @Nullable WeakReference<PathfinderMob> leader;
    long leaderCheckAt = -1;
    /** The way it is running (unit, horizontal), or null before it has picked one. */
    @Nullable Vec3 heading;
    /** This run's own bend off the leader's way (radians) and pace (a factor on the herd's speed). */
    double scatter;
    double pace = 1;
    /** A later alarm came while it ran (0.1.138): it picks its next spot at once, from where the danger is now. */
    boolean rethink;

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

    @Nullable PathfinderMob leader() {
        return leader == null ? null : leader.get();
    }
}
