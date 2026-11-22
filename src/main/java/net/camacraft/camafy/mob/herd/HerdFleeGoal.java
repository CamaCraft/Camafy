package net.camacraft.camafy.mob.herd;

import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * A herd member running from a danger (0.1.112; a leader, a startle and ragged edges 0.1.114). Alarmed, it first
 * stands startled and looks at the danger until its own moment comes ({@link HerdState#fleeFrom}; the hurt one bolts
 * at once), then runs at its herd's speed, give or take its own pace, picking a new spot ahead whenever it arrives or
 * about every second. The herd's leader heads away from the danger where the ground goes on ({@link Herds#fleeHeading});
 * a follower heads roughly where the leader is going (its position a little ahead of it, read afresh each time, never
 * copied once), bent off by its own scatter and blended with its own flight from the danger, so the herd flows one way
 * with ragged edges; one that has lost its leader looks for another running adult now and then, else runs on its own.
 * A baby runs after the nearest adult of its herd that is running too. Ahead of the mob's own goals (vanilla's panic
 * among them) while it lasts, and only then.
 */
final class HerdFleeGoal extends Goal {
    private final PathfinderMob mob;
    private int repath;
    private boolean startled;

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
        startled = false;
    }

    @Override
    public void tick() {
        HerdState s = Herds.state(mob);
        if (s == null) return;
        long now = mob.level().getGameTime();
        if (now < s.fleeFrom) {
            // startled: it stands and looks at the danger until its moment comes
            if (!startled) {
                mob.getNavigation().stop();
                startled = true;
            }
            Vec3 t = s.threatPos(mob.level());
            mob.getLookControl().setLookAt(t.x, mob.getEyeY(), t.z);
            return;
        }
        if (startled) {
            startled = false;
            repath = 0;
        }
        if (--repath > 0 && !mob.getNavigation().isDone()) return;
        repath = 16 + mob.getRandom().nextInt(10);
        HerdRules.Group g = Herds.groupOf(mob);
        double speed = (g == null ? 1.5 : g.speed()) * s.pace;
        if (mob.isBaby()) {
            PathfinderMob adult = Herds.nearestRunningAdult(mob, 12);
            if (adult != null) {
                mob.getNavigation().moveTo(adult, speed * 1.15);
                repath = 8;
                return;
            }
        }
        Vec3 threat = s.threatPos(mob.level());
        Vec3 dir = heading(s, g, threat, now);
        Vec3 to = dir == null ? null : HerdPos.towards(mob, 10, 4, dir, Math.toRadians(25));
        if (to == null) to = LandRandomPos.getPosAway(mob, 12, 5, threat);
        if (to == null) to = DefaultRandomPos.getPosAway(mob, 16, 7, threat);
        if (to == null) to = DefaultRandomPos.getPos(mob, 10, 7);
        if (to != null) mob.getNavigation().moveTo(to.x, to.y, to.z, speed);
    }

    /** The way to run now: the leader's way, bent and blended with its own, or its own when it leads or has nobody. */
    private Vec3 heading(HerdState s, HerdRules.Group g, Vec3 threat, long now) {
        boolean leaders = g != null && g.flight().leader();
        PathfinderMob leader = leaders ? Herds.leaderFor(mob, s, g, now) : null;
        if (leader == null || leader == mob) {
            Vec3 own = Herds.fleeHeading(mob, threat, s.heading);
            s.heading = own;
            return own;
        }
        HerdState ls = Herds.state(leader);
        Vec3 leaderWay = ls == null || ls.heading == null ? HerdPos.flat(leader.position().subtract(threat)) : ls.heading;
        if (leaderWay == null) leaderWay = Herds.fleeHeading(mob, threat, s.heading);
        // where the leader will be in a moment, read afresh each time; beside it, its way rather than its spot
        Vec3 ahead = leader.position().add(leaderWay.scale(6)).subtract(mob.position());
        Vec3 follow = ahead.horizontalDistanceSqr() < 6.25 ? leaderWay : HerdPos.flat(ahead);
        if (follow == null) follow = leaderWay;
        Vec3 own = HerdPos.flat(mob.position().subtract(threat));
        if (own == null) own = leaderWay;
        double w = g.flight().followWeight();
        Vec3 blend = HerdPos.flat(follow.scale(w).add(own.scale(1 - w)));
        if (blend == null) blend = follow;
        Vec3 way = HerdPos.turn(blend, s.scatter);
        s.heading = way;
        return way;
    }

    @Override
    public void stop() {
        startled = false;
        mob.getNavigation().stop();
    }
}
