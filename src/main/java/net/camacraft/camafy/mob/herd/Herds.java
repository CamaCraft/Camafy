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
 * turns on the attacker for a blow or two instead. The herds and their numbers are {@code config/camafy-herds.json}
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

    private static final Map<Mob, HerdState> STATES = new WeakHashMap<>();
    private static final PriorityQueue<Pending> QUEUE = new PriorityQueue<>((a, b) -> Long.compare(a.due, b.due));
    private static final Map<Long, Wave> WAVES = new java.util.HashMap<>();
    private static long nextWave = 1;
    private static int alarms, charges, hits;

    private Herds() {}

    private record Pending(long due, WeakReference<PathfinderMob> mob, long wave, int hop) {}

    private static final class Wave {
        final long id;
        final Vec3 origin;
        final HerdRules.Group group;
        final Set<Integer> members = new HashSet<>();
        final long started;

        Wave(long id, Vec3 origin, HerdRules.Group group, long started) {
            this.id = id;
            this.origin = origin;
            this.group = group;
            this.started = started;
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
    }

    private static boolean anyOn() {
        return Patches.isOn(PANIC) || Patches.isOn(FIGHT);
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
        alarm(victim, cause, threatPos, g);
    }

    /** {@code victim} was hurt by {@code cause} at {@code threatPos}: its herd runs, and some may fight back. */
    public static synchronized void alarm(PathfinderMob victim, @Nullable Entity cause, Vec3 threatPos, HerdRules.Group g) {
        ServerLevel level = (ServerLevel) victim.level();
        long now = level.getGameTime();
        Wave wave = new Wave(nextWave++, victim.position(), g, now);
        WAVES.put(wave.id, wave);
        wave.members.add(victim.getId());
        int chargers = 0;
        if (Patches.isOn(FIGHT) && cause instanceof LivingEntity attacker && g.fightBack().chance() > 0 && fairTarget(victim, attacker)) {
            HerdRules.FightBack f = g.fightBack();
            boolean babyNear = babyNear(victim, 8);
            if (!victim.isBaby() && mayMove(victim)) {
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
                    if (other.isBaby() || !mayMove(other) || !fairTarget(other, attacker)) continue;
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
        HerdState vs = state(victim);
        if (vs != null && !vs.charging) panic(victim, vs, cause, threatPos, wave, now);
        schedule(victim, wave, 1, now);
    }

    private static void panic(PathfinderMob mob, HerdState s, @Nullable Entity cause, Vec3 threatPos, Wave wave, long now) {
        HerdRules.Group g = groupOf(mob);
        // leashed, ridden, sitting, named and tame, held by another mod: it stays put (the alarm still passes it by)
        if (g == null || !mayMove(mob)) return;
        s.fleeUntil = now + g.panicTicks();
        s.threat = cause == null ? null : new WeakReference<>(cause);
        s.threatPos = threatPos;
        s.wave = wave.id;
        s.alarmedAt = now;
        alarms++;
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

    /** The charge is over: the member backs off for two seconds while the panic is on. */
    static void endCharge(Mob mob, HerdState s) {
        if (!s.charging) return;
        LivingEntity target = s.chargeTarget();
        s.charging = false;
        s.chargeTarget = null;
        if (Patches.isOn(PANIC) && mob instanceof PathfinderMob && s.hitsLanded > 0) {
            long now = mob.level().getGameTime();
            s.fleeUntil = now + 40;
            if (target != null) {
                s.threat = new WeakReference<>(target);
                s.threatPos = target.position();
            }
        }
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

    /** Whether {@code mob} is charging an attacker now. */
    public static boolean charging(Mob mob) {
        HerdState s = state(mob);
        return s != null && s.charging;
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
