package net.camacraft.camafy.mob.herd;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

import java.util.EnumSet;

/**
 * A herd member turning on its attacker (0.1.112): it charges at the herd's charge speed, lands its blows when close
 * enough (the reach of vanilla's melee goal), a second apart, and gives up when its blows are spent, its time is up, or
 * the attacker is gone, out of reach of the chase, or no longer a fair target. Then it backs off for two seconds while
 * the herd's panic is on.
 */
final class HerdChargeGoal extends Goal {
    private final PathfinderMob mob;
    private int repath;

    HerdChargeGoal(PathfinderMob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        HerdState s = Herds.state(mob);
        if (s == null || !s.charging) return false;
        LivingEntity target = s.chargeTarget();
        HerdRules.Group g = Herds.groupOf(mob);
        boolean ok = target != null && g != null && mob.level().getGameTime() < s.chargeUntil && s.hitsLeft > 0
                && Herds.mayMove(mob) && Herds.fairTarget(mob, target)
                && mob.distanceToSqr(target) < g.fightBack().giveUpDistance() * g.fightBack().giveUpDistance();
        if (!ok) Herds.endCharge(mob, s);
        return ok;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        repath = 0;
        if (mob instanceof AbstractHorse horse) horse.makeMad();
    }

    @Override
    public void tick() {
        HerdState s = Herds.state(mob);
        HerdRules.Group g = Herds.groupOf(mob);
        if (s == null || g == null) return;
        LivingEntity target = s.chargeTarget();
        if (target == null) return;
        mob.getLookControl().setLookAt(target, 30f, 30f);
        if (--repath <= 0) {
            repath = 8;
            mob.getNavigation().moveTo(target, g.fightBack().chargeSpeed());
        }
        double reach = mob.getBbWidth() * 2.0 * mob.getBbWidth() * 2.0 + target.getBbWidth();
        long now = mob.level().getGameTime();
        if (now >= s.nextHitAt && mob.distanceToSqr(target) <= reach && mob.hasLineOfSight(target)) {
            s.nextHitAt = now + 20;
            Herds.hit(mob, target, g, s);
        }
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
