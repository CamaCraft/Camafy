package net.camacraft.camafy.mob.herd;

import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * A herd member running from a danger (0.1.112): away from the attacker, picking a new spot further off whenever it
 * arrives or every second and a half, at its herd's speed; a baby runs after the nearest adult of its herd that is
 * running too. Ahead of the mob's own goals (vanilla's panic among them) while it lasts, and only then.
 */
final class HerdFleeGoal extends Goal {
    private final PathfinderMob mob;
    private int repath;

    HerdFleeGoal(PathfinderMob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        HerdState s = Herds.state(mob);
        return s != null && !s.charging && s.fleeUntil > mob.level().getGameTime() && Herds.mayMove(mob);
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        repath = 0;
    }

    @Override
    public void tick() {
        if (--repath > 0 && !mob.getNavigation().isDone()) return;
        repath = 30;
        HerdState s = Herds.state(mob);
        if (s == null) return;
        HerdRules.Group g = Herds.groupOf(mob);
        double speed = g == null ? 1.5 : g.speed();
        if (mob.isBaby()) {
            PathfinderMob adult = Herds.nearestRunningAdult(mob, 12);
            if (adult != null) {
                mob.getNavigation().moveTo(adult, speed * 1.15);
                repath = 10;
                return;
            }
        }
        Vec3 threat = s.threatPos(mob.level());
        Vec3 to = DefaultRandomPos.getPosAway(mob, 16, 7, threat);
        if (to == null) to = DefaultRandomPos.getPos(mob, 10, 7);
        if (to != null) mob.getNavigation().moveTo(to.x, to.y, to.z, speed);
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
