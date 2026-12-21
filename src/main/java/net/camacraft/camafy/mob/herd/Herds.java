package net.camacraft.camafy.mob.herd;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.gravity.Gravity;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Herds (0.1.112, patches {@code herd_panic} and {@code herd_fight_back}): a hurt herd animal alarms its herd, which
 * runs away from the attacker, the alarm spreading member to member; and now and then a hurt adult, or one beside it,
 * turns on the attacker for a blow or two instead. Since 0.1.114 a herd runs behind a leader (the same adult each time
 * while it lives: the lowest id of the adults in reach), who heads away from the danger where the ground goes on
 * ({@link #fleeHeading}); the others bolt one after another, not as one (a wait of a few ticks each, longer further from
 * the alarm, a few frozen a moment longer), head roughly where the leader goes with their own bend and pace, and run
 * for a length of their own ({@link HerdRules.Flight}). The herds and their numbers are {@code config/camafy-herds.json}
 * ({@link HerdRules}).
 *
 * <p>A herd member is given two goals when it joins a world (running away, charging), ahead of its own; they do
 * nothing until an alarm. Work happens only when a herd animal is hurt, and for the members it alarms: no tick looks at
 * animals that aren't running. Animals that already fight back on their own (an attack or target goal of their own:
 * llamas, wolves, the evil rabbit, other mods' bison and moose), work by brain (goats, camels), are hostile or are
 * pets (other mods' tamable animals) are never members. A member that is leashed, ridden or riding, sitting, a named
 * tame animal, without AI, held by another mod ({@link PhysicsOwnership}) or under a turned gravity doesn't run.
 */
public final class Herds {
    public static final ResourceLocation OWNER = Camafy.id("herds");
    public static final String PANIC = "herd_panic";
    public static final String FIGHT = "herd_fight_back";
    /** 0.1.152: a baby picked up with Carry On counts as an attack on it ({@link #babyTaken}). */
    public static final String BABY_TAKEN = "herd_baby_carry";

    private static final Map<Mob, HerdState> STATES = new WeakHashMap<>();
    private static final PriorityQueue<Pending> QUEUE = new PriorityQueue<>((a, b) -> Long.compare(a.due, b.due));
    private static final Map<Long, Wave> WAVES = new java.util.HashMap<>();
    private static long nextWave = 1;
    private static int alarms, charges, hits, babiesTaken;
    /** How long the game remembers a hurt mob's attacker ({@code LivingEntity}'s 100 ticks), and a little more. */
    static final int VANILLA_PANIC_TICKS = 105;

    private Herds() {}

    private record Pending(long due, WeakReference<PathfinderMob> mob, long wave, int hop) {}

    private static final class Wave {
        final long id;
        final Vec3 origin;
        final HerdRules.Group group;
        final Set<Integer> members = new HashSet<>();
        final long started;
        /** The hurt one (it bolts at once), the herd's leader for this run and the way the leader set off. */
        final int victim;
        @Nullable WeakReference<PathfinderMob> leader;
        @Nullable Vec3 heading;

        Wave(long id, Vec3 origin, HerdRules.Group group, long started, int victim) {
            this.id = id;
            this.origin = origin;
            this.group = group;
            this.started = started;
            this.victim = victim;
        }
    }

    public static void init(IEventBus forge) {
        net.camacraft.camafy.command.CamafyCommands.add("herds", "herds: list the herds, reload camafy-herds.json, see a mob's herd");
        forge.addListener((ServerAboutToStartEvent e) -> HerdRules.reload());
        forge.addListener((ServerStoppedEvent e) -> clear());
        forge.addListener(EventPriority.LOW, Herds::onJoin);
        forge.addListener(EventPriority.LOWEST, Herds::onHurt);
        forge.addListener(Herds::onTick);
        forge.addListener((net.minecraftforge.event.RegisterCommandsEvent e) -> HerdCommand.register(e.getDispatcher()));
        net.camacraft.camafy.compat.carryon.CarryOnHerds.init(forge);
    }

    private static boolean anyOn() {
        return Patches.isOn(PANIC) || Patches.isOn(FIGHT) || Patches.isOn(BABY_TAKEN);
    }

    private static synchronized void clear() {
        STATES.clear();
        QUEUE.clear();
        WAVES.clear();
    }

    // ---- membership -------------------------------------------------------------------------------------------------

    private static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof PathfinderMob mob) || !anyOn()) return;
        join(mob);
    }

    /** Gives {@code mob} its herd goals if it belongs to a herd; again after {@code /herds reload}. */
    static synchronized void join(PathfinderMob mob) {
        if (STATES.containsKey(mob)) return;
        HerdRules.Group g = eligibleGroup(mob);
        if (g == null) return;
        STATES.put(mob, new HerdState(g));
        mob.goalSelector.addGoal(-2, new HerdChargeGoal(mob));
        mob.goalSelector.addGoal(-1, new HerdFleeGoal(mob));
    }

    /** The herd {@code mob} belongs to, if it may be in one at all. */
    static @Nullable HerdRules.Group eligibleGroup(PathfinderMob mob) {
        if (mob instanceof Enemy || HerdRules.excluded(mob.getType())) return null;
        // brain-driven mobs (goats, camels, villagers) have no goals of their own: ours would only fight their brain
        if (mob.goalSelector.getAvailableGoals().isEmpty()) return null;
        // a mob that already fights back keeps its own way of doing it (llamas, wolves, the evil rabbit, bison)
        if (!mob.targetSelector.getAvailableGoals().isEmpty() || hasAttackGoal(mob)) return null;
        HerdRules.Group named = HerdRules.groupOf(mob.getType());
        if (named != null) return named;
        HerdRules.Group auto = HerdRules.auto();
        if (auto == null || !(mob instanceof Animal) || mob instanceof TamableAnimal || mob instanceof AbstractHorse) return null;
        // vanilla's animals are in the groups by name or left out on purpose
        if (net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace().equals("minecraft")) return null;
        for (WrappedGoal w : mob.goalSelector.getAvailableGoals()) {
            if (w.getGoal() instanceof PanicGoal) return auto;
        }
        return null;
    }

    private static boolean hasAttackGoal(Mob mob) {
        for (WrappedGoal w : mob.goalSelector.getAvailableGoals()) {
            String name = w.getGoal().getClass().getName();
            if (w.getGoal() instanceof net.minecraft.world.entity.ai.goal.MeleeAttackGoal
                    || w.getGoal() instanceof net.minecraft.world.entity.ai.goal.RangedAttackGoal
                    || w.getGoal() instanceof net.minecraft.world.entity.ai.goal.LeapAtTargetGoal
                    || name.endsWith("AttackGoal") || name.contains("Charge")) return true;
        }
        return false;
    }

    static synchronized @Nullable HerdState state(Mob mob) {
        return STATES.get(mob);
    }

    /** The herd {@code mob} is in now (a reload may have changed it): its own type's, else the automatic one. */
    static @Nullable HerdRules.Group groupOf(Mob mob) {
        HerdState s = state(mob);
        if (s == null) return null;
        HerdRules.Group named = HerdRules.groupOf(mob.getType());
        if (named != null) return named;
        return "auto".equals(s.joinedAs.id()) ? HerdRules.auto() : null;
    }

    private static boolean sameHerd(Mob a, Mob b) {
        HerdRules.Group ga = groupOf(a), gb = groupOf(b);
        if (ga == null || gb == null) return false;
        // the automatic herd is one kind each
        return "auto".equals(ga.id()) ? "auto".equals(gb.id()) && a.getType() == b.getType() : ga.id().equals(gb.id());
    }

    // ---- who may run and who may be charged --------------------------------------------------------------------------

    /** Whether the herd's goals may move {@code mob} now. */
    static boolean mayMove(Mob mob) {
        if (!mob.isAlive() || mob.isNoAi() || mob.isLeashed() || mob.isVehicle() || mob.isPassenger()) return false;
        if (mob instanceof TamableAnimal t && (t.isOrderedToSit() || t.isInSittingPose() || (t.isTame() && t.hasCustomName()))) return false;
        if (mob instanceof AbstractHorse h && h.isTamed() && h.hasCustomName()) return false;
        if (PhysicsOwnership.any() && (PhysicsOwnership.heldOutrightByOther(mob, OWNER) || PhysicsOwnership.claimedByOther(mob, PhysicsAspect.MOTION, OWNER))) return false;
        if (Gravity.available() && Gravity.up(mob).y < 0.9) return false;
        return true;
    }

    /** Whether {@code mob} may land a blow on {@code target}: alive, near, not its owner, not protected by a rule. */
    static boolean fairTarget(Mob mob, LivingEntity target) {
        if (!target.isAlive() || target.level() != mob.level() || target.isInvulnerable()) return false;
        if (target instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (mob instanceof OwnableEntity own && own.getOwnerUUID() != null && own.getOwnerUUID().equals(target.getUUID())) return false;
        if (target instanceof Mob m && sameHerd(mob, m)) return false;
        return MatchPolicies.canHarm(mob, target);
    }

    // ---- the alarm ----------------------------------------------------------------------------------------------------

    private static void onHurt(LivingHurtEvent e) {
        if (e.isCanceled() || !(e.getEntity() instanceof PathfinderMob victim) || victim.level().isClientSide() || !anyOn()) return;
        HerdState vs = state(victim);
        HerdRules.Group g = groupOf(victim);
        if (vs == null || g == null) return;
        DamageSource source = e.getSource();
        Entity cause = source.getEntity();
        Vec3 threatPos = cause != null ? cause.position() : source.getSourcePosition();
        // a fall, a fire, a cactus: the hurt animal panics as it always has, the herd doesn't hear of it
        if (threatPos == null || cause == victim) return;
        // one of its own herd ran into it (Full Stop's body collisions name the one that struck): no danger to run
        // from (0.1.138: the herd turned to flee from a member in its middle, some round towards the player)
        if (cause instanceof Mob m && state(m) != null && sameHerd(victim, m)) return;
        alarm(victim, cause, threatPos, g);
    }

    /** {@code victim} was hurt by {@code cause} at {@code threatPos}: its herd runs, and some may fight back. */
    public static synchronized void alarm(PathfinderMob victim, @Nullable Entity cause, Vec3 threatPos, HerdRules.Group g) {
        ServerLevel level = (ServerLevel) victim.level();
        long now = level.getGameTime();
        Wave wave = new Wave(nextWave++, victim.position(), g, now, victim.getId());
        WAVES.put(wave.id, wave);
        wave.members.add(victim.getId());
        int chargers = 0;
        if (Patches.isOn(FIGHT) && cause instanceof LivingEntity attacker && g.fightBack().chance() > 0 && fairTarget(victim, attacker)) {
            HerdRules.FightBack f = g.fightBack();
            boolean babyNear = babyNear(victim, 8);
            if (!victim.isBaby() && mayMove(victim) && mayTurnOn(victim, attacker, g, now)) {
                double p = f.chance() + (DefaultRandomPos.getPosAway(victim, 16, 7, threatPos) == null ? f.corneredBonus() : 0)
                        + (babyNear ? f.defendBabyBonus() : 0);
                if (level.random.nextDouble() < p) {
                    startCharge(victim, attacker, f, now);
                    chargers++;
                }
            }
            if (f.helperShare() > 0 && f.defendRadius() > 0) {
                for (PathfinderMob other : members(victim, f.defendRadius())) {
                    if (chargers >= f.maxChargers()) break;
                    if (other.isBaby() || !mayMove(other) || !fairTarget(other, attacker) || !mayTurnOn(other, attacker, g, now)) continue;
                    double p = f.chance() * f.helperShare() + (babyNear ? f.defendBabyBonus() : 0);
                    if (level.random.nextDouble() < p) {
                        startCharge(other, attacker, f, now);
                        wave.members.add(other.getId());
                        chargers++;
                    }
                }
            }
        }
        if (!Patches.isOn(PANIC)) return;
        if (g.flight().leader()) {
            // one choice per alarm: the herd in reach of the hurt one, the lowest id among the adults that may run
            PathfinderMob lead = pickLeader(victim, g, false);
            if (lead != null) {
                wave.leader = new WeakReference<>(lead);
                wave.heading = fleeHeading(lead, threatPos, null);
            }
        }
        if (wave.heading == null) wave.heading = fleeHeading(victim, threatPos, null);
        HerdState vs = state(victim);
        if (vs != null && !vs.charging) panic(victim, vs, cause, threatPos, wave, now);
        schedule(victim, wave, 1, now);
    }

    /**
     * A baby of a herd was picked up by {@code taker} (0.1.152, patch {@code herd_baby_carry}; Carry On through
     * {@code compat.carryon.CarryOnHerds}): its herd takes it as an attack on the baby. The adults of the herd within
     * its fight-back reach ({@code defendRadius}) turn on the taker, each with the herd's {@code babyTaken} chance, at
     * most {@code maxChargers}, nearest first, in a herd that fights back at all; the rest of the herd runs from the
     * taker as from any attack ({@code herd_panic}). Nothing happens for a creative or spectator player, with no adult of
     * the baby's herd within reach, or where the herd may not harm the taker (the Peaceful Zone, a match's rules:
     * {@link #fairTarget}). The baby itself is in the taker's arms by now: it neither runs nor spreads the alarm.
     *
     * @return how many adults turned on the taker (-1 when the herd didn't hear of it at all)
     */
    public static synchronized int babyTaken(PathfinderMob baby, Player taker) {
        if (!Patches.isOn(BABY_TAKEN) || !baby.isBaby() || taker.isCreative() || taker.isSpectator()) return -1;
        if (!(baby.level() instanceof ServerLevel level) || taker.level() != level) return -1;
        HerdRules.Group g = groupOf(baby);
        if (g == null) return -1;
        HerdRules.FightBack f = g.fightBack();
        double reach = Math.max(f.defendRadius(), 1);
        List<PathfinderMob> adults = new ArrayList<>();
        for (PathfinderMob m : members(baby, reach)) if (!m.isBaby()) adults.add(m);
        if (adults.isEmpty()) return -1;
        adults.sort((a, b) -> Double.compare(a.distanceToSqr(baby), b.distanceToSqr(baby)));
        long now = level.getGameTime();
        Wave wave = new Wave(nextWave++, baby.position(), g, now, baby.getId());
        WAVES.put(wave.id, wave);
        wave.members.add(baby.getId());
        int chargers = 0;
        if (f.chance() > 0 && f.babyTaken() > 0) {
            for (PathfinderMob adult : adults) {
                if (chargers >= f.maxChargers()) break;
                if (!mayMove(adult) || !fairTarget(adult, taker) || !mayTurnOn(adult, taker, g, now)) continue;
                if (f.babyTaken() < 1 && level.random.nextDouble() >= f.babyTaken()) continue;
                startCharge(adult, taker, f, now);
                wave.members.add(adult.getId());
                chargers++;
            }
        }
        if (Patches.isOn(PANIC)) {
            // the others hear of it as of a blow: the ones beside the baby run at once, and the alarm spreads from them
            Vec3 threatPos = taker.position();
            PathfinderMob lead = g.flight().leader() ? pickLeader(adults.get(0), g, false) : null;
            if (lead != null) {
                wave.leader = new WeakReference<>(lead);
                wave.heading = fleeHeading(lead, threatPos, null);
            }
            for (PathfinderMob other : members(baby, g.spreadRadius())) {
                if (wave.members.contains(other.getId())) continue;
                wave.members.add(other.getId());
                HerdState os = state(other);
                if (os == null || os.charging) continue;
                if (wave.heading == null) wave.heading = fleeHeading(other, threatPos, null);
                panic(other, os, taker, threatPos, wave, now);
                schedule(other, wave, 2, now);
            }
        }
        babiesTaken++;
        return chargers;
    }

    private static void panic(PathfinderMob mob, HerdState s, @Nullable Entity cause, Vec3 threatPos, Wave wave, long now) {
        HerdRules.Group g = groupOf(mob);
        // leashed, ridden, sitting, named and tame, held by another mod: it stays put (the alarm still passes it by)
        if (g == null || !mayMove(mob)) return;
        HerdRules.Flight f = g.flight();
        net.minecraft.util.RandomSource rnd = mob.getRandom();
        if (s.fleeUntil > now && !s.charging) {
            // already alarmed (0.1.138): a later blow, on it or on another of its herd, doesn't stop it, turn it to the
            // danger and start it over (the herd twitched round on every blow of a chase); it runs on, for longer, from
            // the newest danger, with its own way, leader and moment to bolt (the hurt one bolts now)
            int more = g.panicTicks();
            if (f.panicJitter() > 0) more = (int) Math.round(more * (1 + (rnd.nextDouble() * 2 - 1) * f.panicJitter()));
            if (mob.getId() == wave.victim) {
                more = Math.max(more, VANILLA_PANIC_TICKS);
                s.fleeFrom = Math.min(s.fleeFrom, now);
            }
            s.fleeUntil = Math.max(s.fleeUntil, now + Math.max(20, more));
            if (cause != null) s.threat = new WeakReference<>(cause);
            s.threatPos = threatPos;
            s.rethink = true;
            if (s.leader == null && f.leader()) s.leader = wave.leader;
            s.wave = wave.id;
            s.alarmedAt = now;
            alarms++;
            return;
        }
        PathfinderMob lead = wave.leader == null ? null : wave.leader.get();
        boolean leads = f.leader() && lead == mob;
        long wait = 0;
        if (mob.getId() != wave.victim && !mob.isBaby()) {
            // the hurt one bolts at once, and a baby runs the moment the adults do; the rest take a moment each,
            // longer further from the alarm, a few frozen
            int span = Math.max(0, f.reactMaxTicks() - f.reactMinTicks());
            wait = f.reactMinTicks() + (span == 0 ? 0 : rnd.nextInt(span + 1)) + Math.round(Math.sqrt(mob.distanceToSqr(wave.origin)) * f.reactPerBlockTicks());
            if (leads) wait = Math.min(wait, f.reactMinTicks() + 2);
            else if (f.freezeChance() > 0 && rnd.nextDouble() < f.freezeChance()) wait += f.freezeTicks();
        } else if (mob.isBaby()) {
            wait = f.reactMinTicks();
        }
        int run = g.panicTicks();
        if (f.panicJitter() > 0) run = (int) Math.round(run * (1 + (rnd.nextDouble() * 2 - 1) * f.panicJitter()));
        // the leader and the babies run the full length: the others follow the one, the one follows the others
        if (leads || mob.isBaby()) run = Math.max(run, g.panicTicks());
        // the hurt one runs at least as long as the game remembers its attacker: vanilla's own panic would otherwise take
        // over the last of it with a random spot, as often as not back towards the danger
        if (mob.getId() == wave.victim) run = Math.max(run, VANILLA_PANIC_TICKS);
        s.fleeFrom = now + wait;
        s.fleeUntil = s.fleeFrom + Math.max(20, run);
        s.leader = f.leader() ? (leads ? new WeakReference<>(mob) : wave.leader) : null;
        s.leaderCheckAt = now;
        s.heading = wave.heading;
        s.scatter = f.scatterDegrees() <= 0 ? 0 : (rnd.nextDouble() * 2 - 1) * Math.toRadians(f.scatterDegrees());
        s.pace = f.speedJitter() <= 0 ? 1 : 1 + (rnd.nextDouble() * 2 - 1) * f.speedJitter();
        s.threat = cause == null ? null : new WeakReference<>(cause);
        s.threatPos = threatPos;
        s.wave = wave.id;
        s.alarmedAt = now;
        alarms++;
    }

    // ---- the leader and the way ----------------------------------------------------------------------------------

    /**
     * The herd's leader as seen from {@code mob}: the adult with the lowest id among {@code mob} and its herd within the
     * herd's radius that may run (not a baby, not charging, movable), the same one on every alarm while it lives and
     * stays; with {@code running}, only ones running now. Null when there is none.
     */
    static @Nullable PathfinderMob pickLeader(PathfinderMob mob, HerdRules.Group g, boolean running) {
        long now = mob.level().getGameTime();
        PathfinderMob best = null;
        List<PathfinderMob> around = new ArrayList<>(members(mob, g.radius()));
        around.add(mob);
        for (PathfinderMob m : around) {
            HerdState s = state(m);
            if (s == null || m.isBaby() || s.charging || !mayMove(m)) continue;
            if (running && s.fleeUntil <= now) continue;
            if (best == null || m.getUUID().compareTo(best.getUUID()) < 0) best = m;
        }
        return best;
    }

    /**
     * The leader {@code mob} runs behind now, or itself when it leads, or null when it runs on its own: the one its wave
     * named while that one is alive, running, movable and within twice the herd's radius; otherwise, every two seconds,
     * another running adult of the herd in reach (the lowest id), else itself.
     */
    static @Nullable PathfinderMob leaderFor(PathfinderMob mob, HerdState s, HerdRules.Group g, long now) {
        PathfinderMob lead = s.leader();
        if (lead != null && lead != mob) {
            HerdState ls = state(lead);
            double reach = g.radius() * 2;
            if (ls == null || !lead.isAlive() || lead.level() != mob.level() || ls.fleeUntil <= now || ls.charging || !mayMove(lead)
                    || lead.distanceToSqr(mob) > reach * reach) lead = null;
        }
        if (lead == null && now - s.leaderCheckAt >= 40) {
            s.leaderCheckAt = now;
            lead = pickLeader(mob, g, true);
            if (lead == null) lead = mob;
            s.leader = new WeakReference<>(lead);
        }
        return lead;
    }

    /**
     * The way {@code mob} runs from {@code threat}: away from it, bent to where the ground goes on (no cliff, water,
     * lava or wall within twelve blocks), kept near the way it already runs ({@code keep}), with a small random twist.
     * Nine ways and three samples each: a few dozen heightmap reads, once a second for the leader.
     */
    static Vec3 fleeHeading(PathfinderMob mob, Vec3 threat, @Nullable Vec3 keep) {
        Vec3 away = HerdPos.flat(mob.position().subtract(threat));
        if (away == null) away = keep != null ? keep : new Vec3(-Math.sin(Math.toRadians(mob.getYRot())), 0, Math.cos(Math.toRadians(mob.getYRot())));
        double base = Math.atan2(away.z, away.x);
        Vec3 best = away;
        double bestScore = -1.0E9;
        for (int i = -4; i <= 4; i++) {
            double off = i * Math.toRadians(30);
            Vec3 h = new Vec3(Math.cos(base + off), 0, Math.sin(base + off));
            double score = Math.cos(off) - terrainPenalty(mob, h) + (keep == null ? 0 : 0.25 * h.dot(keep));
            if (score > bestScore) {
                bestScore = score;
                best = h;
            }
        }
        return HerdPos.turn(best, (mob.getRandom().nextDouble() - 0.5) * Math.toRadians(30));
    }

    /** What speaks against running the way {@code h} from where {@code mob} stands: 0 for open level ground. */
    private static double terrainPenalty(PathfinderMob mob, Vec3 h) {
        if (!(mob.level() instanceof ServerLevel level)) return 0;
        double penalty = 0;
        int my = mob.blockPosition().getY();
        for (int d = 4; d <= 12; d += 4) {
            int x = Mth.floor(mob.getX() + h.x * d), z = Mth.floor(mob.getZ() + h.z * d);
            // never a chunk that may still be generating: a missing one is simply unknown ground
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (my < surface - 3) continue; // underground: the heightmap says nothing about the cave floor
            int drop = my - surface;
            if (drop > 3) penalty += 0.8 + 0.1 * Math.min(drop, 12);
            else if (drop < -2) penalty += 0.5;
            FluidState fluid = chunk.getFluidState(new BlockPos(x, surface - 1, z));
            if (fluid.is(FluidTags.LAVA)) penalty += 2.0;
            else if (!fluid.isEmpty()) penalty += 0.6;
        }
        return penalty;
    }

    private static void schedule(PathfinderMob from, Wave wave, int hop, long now) {
        if (hop > wave.group.spreadSteps()) return;
        HerdState s = state(from);
        if (s != null) {
            // one that spread an alarm a moment ago doesn't spread the next one (repeated blows): its herd already runs
            if (s.wave != wave.id && now - s.propagatedAt < wave.group.propagateCooldownTicks()) return;
            s.propagatedAt = now;
        }
        QUEUE.add(new Pending(now + wave.group.spreadDelayTicks(), new WeakReference<>(from), wave.id, hop));
    }

    private static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        synchronized (Herds.class) {
            if (QUEUE.isEmpty()) {
                if (!WAVES.isEmpty()) WAVES.clear();
                return;
            }
            List<Pending> due = new ArrayList<>();
            while (!QUEUE.isEmpty()) {
                Pending p = QUEUE.peek();
                PathfinderMob mob = p.mob().get();
                if (mob == null || !mob.isAlive()) {
                    QUEUE.poll();
                    continue;
                }
                if (p.due() > mob.level().getGameTime()) break;
                due.add(QUEUE.poll());
            }
            for (Pending p : due) spread(p);
        }
    }

    private static void spread(Pending p) {
        PathfinderMob from = p.mob().get();
        Wave wave = WAVES.get(p.wave());
        if (from == null || wave == null) return;
        HerdState fs = state(from);
        long now = from.level().getGameTime();
        double r2 = wave.group.radius() * wave.group.radius();
        for (PathfinderMob other : members(from, wave.group.spreadRadius())) {
            if (wave.members.contains(other.getId()) || other.position().distanceToSqr(wave.origin) > r2) continue;
            if (wave.group.needSight() && !other.hasLineOfSight(from)) continue;
            wave.members.add(other.getId());
            HerdState os = state(other);
            if (os == null || os.charging) continue;
            Entity cause = fs == null || fs.threat == null ? null : fs.threat.get();
            Vec3 threatPos = fs == null ? wave.origin : fs.threatPos(from.level());
            panic(other, os, cause, threatPos, wave, now);
            schedule(other, wave, p.hop() + 1, now);
        }
    }

    /** The members of {@code mob}'s herd within {@code radius} of it, itself left out. */
    private static List<PathfinderMob> members(PathfinderMob mob, double radius) {
        AABB box = mob.getBoundingBox().inflate(radius);
        double r2 = radius * radius;
        return mob.level().getEntitiesOfClass(PathfinderMob.class, box,
                m -> m != mob && m.isAlive() && m.distanceToSqr(mob) <= r2 && state(m) != null && sameHerd(mob, m));
    }

    private static boolean babyNear(PathfinderMob mob, double radius) {
        for (PathfinderMob m : members(mob, radius)) if (m.isBaby()) return true;
        return false;
    }

    /** The nearest adult of {@code baby}'s herd within {@code radius} that is running too (for the baby to follow). */
    static @Nullable PathfinderMob nearestRunningAdult(PathfinderMob baby, double radius) {
        long now = baby.level().getGameTime();
        PathfinderMob best = null;
        double bestD = Double.MAX_VALUE;
        for (PathfinderMob m : members(baby, radius)) {
            HerdState s = state(m);
            if (m.isBaby() || s == null || s.fleeUntil <= now) continue;
            double d = m.distanceToSqr(baby);
            if (d < bestD) {
                bestD = d;
                best = m;
            }
        }
        return best;
    }

    // ---- fighting back ------------------------------------------------------------------------------------------------

    private static void startCharge(PathfinderMob mob, LivingEntity target, HerdRules.FightBack f, long now) {
        HerdState s = state(mob);
        if (s == null) return;
        s.charging = true;
        s.chargeTarget = new WeakReference<>(target);
        s.chargeUntil = now + f.chargeTicks();
        s.hitsLeft = f.hits();
        s.nextHitAt = now;
        s.fleeUntil = -1;
        charges++;
    }

    /** One blow: ordinary mob damage (armour, Full Stop and the rest treat it as any mob's) and a shove away. */
    static void hit(PathfinderMob mob, LivingEntity target, HerdRules.Group g, HerdState s) {
        HerdRules.FightBack f = g.fightBack();
        boolean landed = target.hurt(mob.damageSources().mobAttack(mob), f.damage());
        if (landed) {
            double dx = mob.getX() - target.getX(), dz = mob.getZ() - target.getZ();
            if (dx * dx + dz * dz < 1.0E-4) {
                dx = -Math.sin(Math.toRadians(mob.getYRot()));
                dz = Math.cos(Math.toRadians(mob.getYRot()));
            }
            if (f.knockback() > 0) target.knockback(f.knockback(), dx, dz);
            mob.setLastHurtMob(target);
            s.hitsLanded++;
            hits++;
        }
        mob.playAmbientSound();
        if (mob instanceof AbstractHorse horse) horse.makeMad();
        if (--s.hitsLeft <= 0) endCharge(mob, s);
    }

    /**
     * The charge is over: the member backs off for two seconds while the panic is on, away from the one it charged
     * (since 0.1.138 also when its blow didn't land: it used to stand where the charge ended).
     */
    static void endCharge(Mob mob, HerdState s) {
        if (!s.charging) return;
        LivingEntity target = s.chargeTarget();
        s.charging = false;
        s.chargeTarget = null;
        if (Patches.isOn(PANIC) && mob instanceof PathfinderMob && (s.hitsLanded > 0 || (target != null && target.isAlive()))) {
            long now = mob.level().getGameTime();
            s.fleeFrom = now;
            s.fleeUntil = now + 40;
            if (target != null) {
                s.threat = new WeakReference<>(target);
                s.threatPos = target.position();
                s.heading = HerdPos.flat(mob.position().subtract(target.position()));
            }
        }
    }

    /**
     * Whether {@code mob} may decide now to turn on {@code attacker} (0.1.138): not while it has been running for less
     * than its herd's {@code commitTicks} (a choice holds), and only at an attacker within the distance it would chase
     * (a charge that gives up the moment it starts is a twitch, not a charge).
     */
    private static boolean mayTurnOn(PathfinderMob mob, LivingEntity attacker, HerdRules.Group g, long now) {
        HerdState s = state(mob);
        if (s == null) return false;
        if (!s.charging && s.fleeUntil > now && s.fleeFrom <= now && now - s.fleeFrom < g.flight().commitTicks()) return false;
        double reach = g.fightBack().giveUpDistance() * 0.75;
        return mob.distanceToSqr(attacker) < reach * reach;
    }

    // ---- what tests and the command read ---------------------------------------------------------------------------

    /** Whether {@code mob} is a herd member (has the herd's goals). */
    public static boolean member(Mob mob) {
        return state(mob) != null;
    }

    /** Whether {@code mob} is running from a danger now. */
    public static boolean panicking(Mob mob) {
        HerdState s = state(mob);
        return s != null && s.fleeUntil > mob.level().getGameTime();
    }

    /** The game time of {@code mob}'s last alarm, or -1. */
    public static long lastAlarm(Mob mob) {
        HerdState s = state(mob);
        return s == null ? -1 : s.alarmedAt;
    }

    /** The game time {@code mob} bolts (or bolted) at after its last alarm, or -1: the startle lasts from the alarm to it. */
    public static long fleeStart(Mob mob) {
        HerdState s = state(mob);
        return s == null ? -1 : s.fleeFrom;
    }

    /**
     * The leader of {@code mob}'s herd: the one it runs behind (itself when it leads) while it runs; otherwise the one
     * that would lead on the next alarm. Null when it is in no herd or its herd runs each on its own.
     */
    public static @Nullable Mob leaderOf(Mob mob) {
        HerdState s = state(mob);
        HerdRules.Group g = groupOf(mob);
        if (s == null || g == null || !g.flight().leader() || !(mob instanceof PathfinderMob pm)) return null;
        PathfinderMob lead = s.leader();
        if (s.fleeUntil > mob.level().getGameTime() && lead != null && lead.isAlive()) return lead;
        return pickLeader(pm, g, false);
    }

    /** The way {@code mob} is running (unit, horizontal), or null when it has none. */
    public static @Nullable Vec3 heading(Mob mob) {
        HerdState s = state(mob);
        return s == null ? null : s.heading;
    }

    /** Whether {@code mob} is charging an attacker now. */
    public static boolean charging(Mob mob) {
        HerdState s = state(mob);
        return s != null && s.charging;
    }

    /** Whom {@code mob} is charging now, or null (0.1.152, the tests). */
    public static @Nullable LivingEntity chargeTargetOf(Mob mob) {
        HerdState s = state(mob);
        return s == null || !s.charging ? null : s.chargeTarget();
    }

    /** How many babies picked up a herd has heard of since the server started (0.1.152, the tests). */
    public static int babiesTaken() {
        return babiesTaken;
    }

    /** The blows {@code mob} has landed. */
    public static int hitsLanded(Mob mob) {
        HerdState s = state(mob);
        return s == null ? 0 : s.hitsLanded;
    }

    /** {@code {alarms, charges, hits}} since the server started. */
    public static int[] counts() {
        return new int[]{alarms, charges, hits};
    }

    /** The herd's name for {@code mob}, or null. */
    public static @Nullable String herdName(Mob mob) {
        HerdRules.Group g = groupOf(mob);
        return g == null ? null : g.id();
    }

    /** After a reload: mobs already in the worlds that now belong to a herd get its goals. */
    static int rejoinLoaded(net.minecraft.server.MinecraftServer server) {
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof PathfinderMob mob && !member(mob)) {
                    join(mob);
                    if (member(mob)) n++;
                }
            }
        }
        return n;
    }
}
