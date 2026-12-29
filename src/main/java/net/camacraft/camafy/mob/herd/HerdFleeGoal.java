package net.camacraft.camafy.mob.herd;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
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
 *
 * <p>Since 0.1.138 a running member faces the way it runs, without a twitch round: it holds the look as well as the
 * moves (vanilla's look-at-player goal turned running heads back to the player), looks where it runs, takes its next
 * spot before its path runs out (at a run's speed it overshot each path's last node and stepped back to it, a turn
 * round for a moment at every spot; a spot is at least four blocks off, and a last node it has run past is never
 * walked back to), skips path nodes it has already passed, takes the path's gentle bends a block
 * early instead of snapping round at each node, and a follower that is ahead of its
 * leader heads the leader's way instead of back to the leader, never back towards the danger, turning at most
 * {@link #MAX_TURN_DEGREES} from one spot to the next.
 */
final class HerdFleeGoal extends Goal {
    /** The most a follower's way turns from one spot to the next. */
    static final double MAX_TURN_DEGREES = 60;
    /**
     * The most a follower's way is off the way straight from the danger. A path goes block to block in eight ways, so a step
     * of it can be 45 degrees off that again: a follower that ran sideways after its leader turned round to the danger.
     */
    private static final double MAX_SIDEWAYS_DEGREES = 60;
    /** How far either side of its way a member's next spot is looked for. */
    private static final double SPOT_DEGREES = 25;
    /** The nearest a running member's next spot may be (a spot in or beside its own block made a one-node path behind it). */
    private static final int MIN_SPOT_DISTANCE = 4;
    /** The fewest ticks between two spots (a path that keeps coming up short is not asked for again every tick). */
    private static final int MIN_REPATH_TICKS = 6;
    private final PathfinderMob mob;
    private int repath;
    private int sinceRepath;
    private boolean startled;

    HerdFleeGoal(PathfinderMob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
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
        sinceRepath = MIN_REPATH_TICKS;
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
        PathNavigation nav = mob.getNavigation();
        Vec3 motion = mob.getDeltaMovement().horizontalDistanceSqr() > 1.0E-3 ? HerdPos.flat(mob.getDeltaMovement()) : null;
        Vec3 along = motion != null ? motion : s.heading;
        skipPassed(nav.getPath(), along);
        cutCorner(nav.getPath());
        // run past the path's last node (a short path, or one that ends where the mob stands): never turn back onto
        // it; the next spot is asked for at once
        boolean passedEnd = passedLast(nav.getPath(), along);
        if (passedEnd) nav.stop();
        lookAlong(along);
        sinceRepath++;
        if (s.rethink) {
            // a later alarm: the danger may have moved, so the next spot is picked now (one path search per blow)
            s.rethink = false;
            repath = 0;
        }
        if (--repath > 0 && !nearEnd(nav.getPath())) return;
        if (sinceRepath < (passedEnd ? 2 : MIN_REPATH_TICKS)) return;
        sinceRepath = 0;
        repath = 30 + mob.getRandom().nextInt(16);
        HerdRules.Group g = Herds.groupOf(mob);
        double speed = (g == null ? 1.5 : g.speed()) * s.pace;
        if (mob.isBaby()) {
            PathfinderMob adult = Herds.nearestRunningAdult(mob, 12);
            if (adult != null) {
                nav.moveTo(adult, speed * 1.15);
                skipPassed(nav.getPath(), along);
                repath = 8;
                return;
            }
        }
        Vec3 threat = s.threatPos(mob.level());
        Vec3 dir = heading(s, g, threat, now);
        Vec3 away = HerdPos.flat(mob.position().subtract(threat));
        boolean fromDanger = dir != null && !leadsSideways(dir, away); // (a leader's way round a cliff may be anything)
        Vec3 to = null;
        // ten tries miss now and then on open ground too, and the game's own pick may lead sideways past the danger
        for (int i = 0; i < 3 && to == null && dir != null; i++) {
            Vec3 way = i > 0 && fromDanger && away != null ? HerdPos.turnTowards(away, dir, Math.toRadians(MAX_SIDEWAYS_DEGREES - SPOT_DEGREES)) : dir;
            to = HerdPos.towards(mob, 10, 4, way, Math.toRadians(SPOT_DEGREES), MIN_SPOT_DISTANCE);
            if (to != null && fromDanger && leadsSideways(HerdPos.flat(to.subtract(mob.position())), away)) to = null;
        }
        if (to == null) to = LandRandomPos.getPosAway(mob, 12, 5, threat);
        if (to == null) to = DefaultRandomPos.getPosAway(mob, 16, 7, threat);
        if (to == null) to = DefaultRandomPos.getPos(mob, 10, 7);
        if (to != null && nav.moveTo(to.x, to.y, to.z, speed)) skipPassed(nav.getPath(), along);
    }

    /** Whether a way is further off the one straight from the danger than a member should run. */
    private static boolean leadsSideways(Vec3 way, Vec3 away) {
        return way != null && away != null && way.x * away.x + way.z * away.z < Math.cos(Math.toRadians(MAX_SIDEWAYS_DEGREES + 0.5));
    }

    /** Whether the path is all but walked (two nodes or fewer left): time for the next spot, before the mob arrives. */
    private static boolean nearEnd(Path path) {
        return path == null || path.isDone() || path.getNodeCount() - path.getNextNodeIndex() <= 2;
    }

    /** Whether the mob has run past the path's last node (within a block and a half, behind it along {@code along}). */
    private boolean passedLast(Path path, Vec3 along) {
        if (path == null || along == null || path.isDone() || path.getNextNodeIndex() != path.getNodeCount() - 1) return false;
        BlockPos n = path.getNextNodePos();
        double dx = n.getX() + 0.5 - mob.getX(), dz = n.getZ() + 0.5 - mob.getZ();
        return dx * dx + dz * dz <= 2.25 && dx * along.x + dz * along.z < 0;
    }

    /**
     * Steps the path past nodes the mob has already run by (within a block and a half, behind it along {@code along}):
     * a fresh path starts at the block the mob stands in, which at a run's speed is often behind it, and the navigation
     * would turn the mob round to touch it. That block's middle is never walked to, wherever over or beside it the body is
     * and whether the way goes on level, up or down. A node within a block beside it counts as well: in the air over a step
     * down the game doesn't take the one below for reached, and the body swung round to it as it went by. The last node is
     * never skipped.
     */
    private void skipPassed(Path path, Vec3 along) {
        if (path == null) return;
        if (path.getNextNodeIndex() == 0 && path.getNodeCount() > 1 && touches(path.getNodePos(0))) path.advance();
        if (along == null) return;
        while (!path.isDone() && path.getNextNodeIndex() < path.getNodeCount() - 1) {
            BlockPos n = path.getNextNodePos();
            double dx = n.getX() + 0.5 - mob.getX(), dz = n.getZ() + 0.5 - mob.getZ();
            double far = dx * dx + dz * dz, ahead = dx * along.x + dz * along.z;
            if (far > 2.25 || ahead > 0 && (far > 1.0 || ahead * ahead > 0.25 * far)) return;
            path.advance();
        }
    }

    /** Whether the body is over a block's middle or reaches into its column, at about its height. */
    private boolean touches(BlockPos node) {
        double reach = 0.5 + mob.getBbWidth() / 2;
        return Math.abs(node.getX() + 0.5 - mob.getX()) < reach && Math.abs(node.getZ() + 0.5 - mob.getZ()) < reach && Math.abs(node.getY() - mob.getY()) < 1;
    }

    /**
     * Heads for the node after the next one once the next is within a block, when the path bends there by 45 degrees or
     * less and both nodes are plain walkable ground at the mob's level: a path goes block to block in eight ways, and at
     * a run's speed each bend snapped the body round at once. A sharper bend is left to the path (it goes round a
     * corner the straight line would clip), and so are steps, water and anything the path finder marks.
     */
    private void cutCorner(Path path) {
        if (path == null || path.isDone()) return;
        int i = path.getNextNodeIndex();
        if (i + 1 >= path.getNodeCount()) return;
        Node next = path.getNode(i), after = path.getNode(i + 1);
        if (next.y != after.y || next.y != mob.getBlockY() || next.type != BlockPathTypes.WALKABLE || after.type != BlockPathTypes.WALKABLE) return;
        double dx = next.x + 0.5 - mob.getX(), dz = next.z + 0.5 - mob.getZ();
        double d2 = dx * dx + dz * dz;
        if (d2 > 1.0 || d2 < 1.0E-4) return;
        double sx = after.x - next.x, sz = after.z - next.z;
        double cos = (dx * sx + dz * sz) / Math.sqrt(d2 * (sx * sx + sz * sz));
        if (cos < 0.64) return;
        path.advance();
    }

    /** Looks a few blocks ahead along the run (the herd's goal holds the look while it runs, so nothing turns the head back). */
    private void lookAlong(Vec3 along) {
        if (along == null) return;
        mob.getLookControl().setLookAt(mob.getX() + along.x * 4, mob.getEyeY(), mob.getZ() + along.z * 4);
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
        // where the leader will be in a moment, read afresh each time; beside it, or ahead of that spot already, its way
        // rather than its spot (a follower out in front ran back to its leader)
        Vec3 ahead = leader.position().add(leaderWay.scale(6)).subtract(mob.position());
        boolean inFront = ahead.x * leaderWay.x + ahead.z * leaderWay.z < 0;
        Vec3 follow = inFront || ahead.horizontalDistanceSqr() < 6.25 ? leaderWay : HerdPos.flat(ahead);
        if (follow == null) follow = leaderWay;
        Vec3 own = HerdPos.flat(mob.position().subtract(threat));
        if (own == null) own = leaderWay;
        double w = g.flight().followWeight();
        Vec3 blend = HerdPos.flat(follow.scale(w).add(own.scale(1 - w)));
        if (blend == null) blend = follow;
        Vec3 way = HerdPos.turn(blend, s.scatter);
        // no sudden swing from the way it runs now, and never back towards the danger (a danger that came round in
        // front is turned from at once)
        if (s.heading != null) way = HerdPos.turnTowards(s.heading, way, Math.toRadians(MAX_TURN_DEGREES));
        way = HerdPos.turnTowards(own, way, Math.toRadians(MAX_SIDEWAYS_DEGREES));
        s.heading = way;
        return way;
    }

    @Override
    public void stop() {
        startled = false;
        mob.getNavigation().stop();
    }
}
