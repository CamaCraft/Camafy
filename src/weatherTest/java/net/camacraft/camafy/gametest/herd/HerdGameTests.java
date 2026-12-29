package net.camacraft.camafy.gametest.herd;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.mob.herd.HerdRules;
import net.camacraft.camafy.mob.herd.Herds;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Herds (0.1.112, patches herd_panic and herd_fight_back): a hurt pig's herd runs away from the attacker within the
 * herd's radius and not beyond it; a cow made to fight back (chance 1) charges its attacker, lands its one blow and
 * stops (judged by the damage the cow itself dealt: other hurts of the golem are logged, not counted); a leashed pig
 * and a named tame horse stay put, a piglet runs with the adults. Each test sets its own herds
 * ({@link HerdRules#setForTest}) and lays a stone floor round the 3x3 template, in a batch of its own.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class HerdGameTests {
    private static final String FLOOR = "weather_floor";

    private static final String RULES = """
            {"defaults": {"radius": 8, "spreadRadius": 5, "spreadDelayTicks": 2, "spreadSteps": 4, "panicTicks": 100, "speed": 1.4,
                          "fightBack": {"chance": 0.0}},
             "groups": {"farm": {"entities": ["minecraft:pig", "minecraft:horse"]},
                        "cattle": {"entities": ["minecraft:cow"],
                                   "fightBack": {"chance": 1.0, "helperShare": 0.0, "damage": 3.0, "knockback": 0.4, "hits": 1, "chargeTicks": 100}}},
             "autoPassive": false}
            """;

    private static void floor(GameTestHelper h, int x0, int z0, int x1, int z1) {
        ServerLevel level = h.getLevel();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState());
                for (int y = 1; y <= 3; y++) level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, y, z)), Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** The damage each watched body takes (after armour), from a listener registered once. */
    private static final java.util.Map<net.minecraft.world.entity.LivingEntity, java.util.function.BiConsumer<net.minecraft.world.damagesource.DamageSource, Float>> HURTS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static boolean listening;

    private static synchronized void hurts(net.minecraft.world.entity.LivingEntity body,
                                           java.util.function.BiConsumer<net.minecraft.world.damagesource.DamageSource, Float> sink) {
        if (!listening) {
            listening = true;
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, false,
                    net.minecraftforge.event.entity.living.LivingDamageEvent.class, e -> {
                        var sinkOf = HURTS.get(e.getEntity());
                        if (sinkOf != null && !e.getEntity().level().isClientSide()) sinkOf.accept(e.getSource(), e.getAmount());
                    });
        }
        HURTS.put(body, sink);
    }

    private static FakePlayer attacker(GameTestHelper h, BlockPos rel) {
        UUID id = UUID.randomUUID();
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(id, "herd_" + id.toString().substring(0, 8)));
        Vec3 at = Vec3.atBottomCenterOf(h.absolutePos(rel));
        p.setPos(at.x, at.y, at.z);
        return p;
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_flee", timeoutTicks = 200)
    public static void aHitPigsHerdRunsAwayFromTheAttackerWithinItsRadius(GameTestHelper h) {
        HerdRules.setForTest(RULES);
        floor(h, -2, -2, 12, 24);
        FakePlayer player = attacker(h, new BlockPos(0, 1, 6));
        Pig hit = h.spawn(EntityType.PIG, new BlockPos(4, 1, 6));
        List<Pig> herd = new ArrayList<>();
        for (BlockPos p : new BlockPos[]{new BlockPos(4, 1, 4), new BlockPos(4, 1, 8), new BlockPos(6, 1, 6), new BlockPos(6, 1, 8)}) {
            herd.add(h.spawn(EntityType.PIG, p));
        }
        Pig far = h.spawn(EntityType.PIG, new BlockPos(4, 1, 22)); // 16 from the hit pig: beyond the radius of 8
        h.runAfterDelay(5, () -> {
            if (!Herds.member(hit) || !Herds.member(far)) h.fail("pigs didn't join the herd");
            List<Double> before = new ArrayList<>();
            for (Pig p : herd) before.add((double) p.distanceTo(player));
            hit.hurt(h.getLevel().damageSources().playerAttack(player), 1.0f);
            h.runAfterDelay(60, () -> {
                double gain = 0;
                int alarmed = 0;
                for (int i = 0; i < herd.size(); i++) {
                    Pig p = herd.get(i);
                    if (Herds.lastAlarm(p) >= 0) alarmed++;
                    gain += p.distanceTo(player) - before.get(i);
                }
                gain /= herd.size();
                Camafy.LOGGER.info("[herd gametest] alarmed {} of {}, mean gain {} blocks from the attacker, far pig alarmed {}",
                        alarmed, herd.size(), String.format("%.2f", gain), Herds.lastAlarm(far) >= 0);
                if (alarmed != herd.size()) h.fail("only " + alarmed + " of " + herd.size() + " herd pigs were alarmed");
                else if (gain < 2.0) h.fail("the herd moved only " + String.format("%.2f", gain) + " blocks further from the attacker");
                else if (Herds.lastAlarm(far) >= 0) h.fail("a pig beyond the radius was alarmed");
                else {
                    HerdRules.setForTest(null);
                    h.succeed();
                }
            });
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_fight", timeoutTicks = 300)
    public static void aCowMadeToFightBackChargesLandsItsBlowAndStops(GameTestHelper h) {
        HerdRules.setForTest(RULES);
        floor(h, -2, -2, 12, 12);
        IronGolem golem = h.spawn(EntityType.IRON_GOLEM, new BlockPos(1, 1, 6));
        golem.setNoAi(true);
        golem.setPersistenceRequired();
        Cow cow = h.spawn(EntityType.COW, new BlockPos(6, 1, 6));
        // What hurts the golem, by whom: the cow's blows are judged, anything else only logged (the test's 15-block floor
        // reaches the places of the tests next to it, and what they leave behind, lava or a mob, once hurt the golem too)
        float[] byCow = {0f};
        List<String> others = new ArrayList<>();
        hurts(golem, (source, amount) -> {
            if (source.getEntity() == cow) byCow[0] += amount;
            else others.add(source.getMsgId() + " " + amount + (source.getEntity() == null ? "" : " by " + source.getEntity().getType().toShortString()));
        });
        h.runAfterDelay(5, () -> {
            float start = golem.getHealth();
            cow.hurt(h.getLevel().damageSources().mobAttack(golem), 1.0f);
            if (!Herds.charging(cow)) {
                h.fail("the cow didn't turn on its attacker (chance 1)");
                return;
            }
            h.runAfterDelay(100, () -> {
                float afterCharge = golem.getHealth();
                float cowAfterCharge = byCow[0];
                int landed = Herds.hitsLanded(cow);
                h.runAfterDelay(40, () -> {
                    Camafy.LOGGER.info("[herd gametest] golem {} -> {} -> {}, the cow's blows {} for {} then {}, charging {}; other hurts {}",
                            start, afterCharge, golem.getHealth(), landed, cowAfterCharge, byCow[0], Herds.charging(cow), others);
                    if (landed != 1) h.fail("the cow landed " + landed + " blows, not 1");
                    else if (Math.abs(cowAfterCharge - 3.0f) > 0.01f) h.fail("the blow took " + cowAfterCharge + ", not 3");
                    else if (Herds.charging(cow)) h.fail("the cow was still charging after its blow");
                    else if (byCow[0] != cowAfterCharge) h.fail("the cow hit again after stopping");
                    else {
                        HerdRules.setForTest(null);
                        h.succeed();
                    }
                });
            });
        });
    }

    /** Pigs that run as the pack's do (the default flight: a leader, a stagger, scatter), with or without fighting back. */
    private static String jitterRules(double fightChance) {
        return """
                {"defaults": {"radius": 16, "spreadRadius": 8, "spreadDelayTicks": 6, "spreadSteps": 4, "panicTicks": 120, "speed": 1.4,
                              "fightBack": {"chance": %s, "helperShare": 0.5, "defendRadius": 6, "maxChargers": 2, "damage": 2.0, "knockback": 0.3}},
                 "groups": {"pigs": {"entities": ["minecraft:pig"]}},
                 "autoPassive": false}
                """.formatted(fightChance);
    }

    private static String rel(GameTestHelper h, Vec3 v) {
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        return String.format("%.1f,%.1f", v.x - o.getX(), v.z - o.getZ());
    }

    /** The way a mob's body faces (unit, horizontal). */
    private static Vec3 facing(net.minecraft.world.entity.LivingEntity e) {
        double yaw = Math.toRadians(e.yBodyRot);
        return new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    private static double degreesBetween(Vec3 a, Vec3 b) {
        double la = Math.sqrt(a.x * a.x + a.z * a.z), lb = Math.sqrt(b.x * b.x + b.z * b.z);
        if (la < 1.0E-6 || lb < 1.0E-6) return 0;
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (a.x * b.x + a.z * b.z) / (la * lb)))));
    }

    /** How many fresh herds each of the three tests below chases one after the other, and how long a chase takes. */
    private static final int CHASES = 36, CHASE_TICKS = 165;

    /**
     * The flip count of herds chased and hit three times each (Camafy 0.1.138): per tick, each pig's body against the way
     * straight away from the attacker. A pig counts as running once it has bolted and faced within 70 degrees of that way
     * for 10 ticks; a flip is such a pig, not charging, turning its body more than 120 degrees off it (towards the
     * attacker) before it settles again. The flips must be 0; a charge (a pig that decided to fight back) is no flip. One
     * chase alone found a flip only now and then.
     */
    private static void chaseAndCount(GameTestHelper h, double fightChance, String label, boolean ridges) {
        HerdRules.setForTest(jitterRules(fightChance));
        floor(h, -4, -10, 64, 34);
        if (ridges) {
            // a block up, four blocks on a block down again, all the way: in the air over a step a path's next point lies right below
            for (int x = 14; x <= 64; x++) {
                if (x % 8 < 4) for (int z = -10; z <= 34; z++) h.getLevel().setBlockAndUpdate(h.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState());
            }
        }
        FakePlayer player = attacker(h, new BlockPos(0, 1, 12));
        Vec3 stand = player.position();
        List<String> notes = new ArrayList<>(), turns = new ArrayList<>();
        Chase[] chase = new Chase[1];
        int[] flips = new int[1], sharp = new int[1], chargeTicks = new int[1];
        // everything is planned now: a test that plans more from inside a planned step can lose or repeat steps
        for (int i = 0; i < CHASES; i++) {
            int from = i * CHASE_TICKS;
            h.runAfterDelay(from, () -> {
                player.setPos(stand.x, stand.y, stand.z);
                chase[0] = new Chase(h, player, notes, turns);
            });
            h.runAfterDelay(from + 5, () -> chase[0].begin());
            // the attacker chases: twice more, it stands three blocks behind the running pig nearest it and hits it
            for (int blow : new int[]{35, 70}) h.runAfterDelay(from + 5 + blow, () -> chase[0].hitTheNearest());
            h.runAfterDelay(from + 160, () -> {
                flips[0] += chase[0].flips;
                sharp[0] += chase[0].sharp;
                chargeTicks[0] += chase[0].chargeTicks;
                chase[0].herd.forEach(Pig::discard);
                chase[0] = null;
            });
        }
        h.onEachTick(() -> {
            if (chase[0] != null) chase[0].tick();
        });
        h.runAfterDelay(CHASES * CHASE_TICKS, () -> {
            Camafy.LOGGER.info("[herd gametest] {}: {} chases, flips {}, sharp turns while settled {}, charge ticks {}, alarms/charges/hits {}; {}",
                    label, CHASES, flips[0], sharp[0], chargeTicks[0], java.util.Arrays.toString(Herds.counts()), notes + " turns " + turns);
            HerdRules.setForTest(null);
            if (ridges) floor(h, -4, -10, 64, 34);
            if (flips[0] > 0) h.fail(label + ": " + flips[0] + " running pigs turned towards the attacker without fighting back: " + notes);
            else h.succeed();
        });
    }

    /** One herd of seven pigs that is chased for 150 ticks, and what its pigs did. */
    private static final class Chase {
        private static final int[][] AT = {{4, 12}, {6, 10}, {6, 14}, {8, 12}, {9, 9}, {9, 15}, {11, 12}};
        private final GameTestHelper h;
        private final FakePlayer player;
        private final List<Pig> herd = new ArrayList<>();
        private final List<String> notes, turns;
        private final int[] settled = new int[AT.length];
        private final boolean[] flipping = new boolean[AT.length], bolted = new boolean[AT.length];
        private final float[] lastYaw = new float[AT.length];
        private final Object[] lastPath = new Object[AT.length];
        private int flips, sharp, chargeTicks;
        private long start;

        private Chase(GameTestHelper h, FakePlayer player, List<String> notes, List<String> turns) {
            this.h = h;
            this.player = player;
            this.notes = notes;
            this.turns = turns;
            for (int[] p : AT) herd.add(h.spawn(EntityType.PIG, new BlockPos(p[0], 1, p[1])));
        }

        private void begin() {
            start = h.getLevel().getGameTime();
            for (int i = 0; i < herd.size(); i++) lastYaw[i] = herd.get(i).yBodyRot;
            herd.get(0).hurt(h.getLevel().damageSources().playerAttack(player), 0.5f);
        }

        private void hitTheNearest() {
            Pig target = null;
            for (Pig p : herd) if (p.isAlive() && (target == null || p.distanceToSqr(player) < target.distanceToSqr(player))) target = p;
            if (target == null) return;
            Vec3 away = target.position().subtract(player.position());
            Vec3 dir = new Vec3(away.x, 0, away.z).normalize();
            Vec3 to = target.position().subtract(dir.scale(3));
            player.setPos(to.x, target.getY(), to.z);
            // the way away from the attacker changed with its jump: every pig settles afresh before a flip counts
            java.util.Arrays.fill(settled, 0);
            java.util.Arrays.fill(flipping, false);
            target.hurt(h.getLevel().damageSources().playerAttack(player), 0.5f);
        }

        private void tick() {
            if (start == 0) return;
            long now = h.getLevel().getGameTime();
            int t = (int) (now - start);
            if (t <= 0 || t > 150) return;
            for (int i = 0; i < herd.size(); i++) {
                Pig p = herd.get(i);
                if (!p.isAlive()) continue;
                float yaw = p.yBodyRot;
                boolean charging = Herds.charging(p);
                if (charging) chargeTicks++;
                if (Herds.fleeStart(p) >= 0 && now >= Herds.fleeStart(p)) bolted[i] = true;
                Vec3 away = p.position().subtract(player.position());
                double off = degreesBetween(facing(p), away);
                boolean running = bolted[i] && Herds.panicking(p) && !charging;
                if (!running) {
                    settled[i] = 0;
                    flipping[i] = false;
                } else if (flipping[i]) {
                    if (off < 70) {
                        flipping[i] = false;
                        settled[i] = 1;
                    }
                } else if (settled[i] >= 10 && off > 120) {
                    flipping[i] = true;
                    flips++;
                    if (notes.size() < 12) {
                        notes.add("pig " + i + " at t" + t + " " + Math.round(off) + " deg off (bolt t" + (Herds.fleeStart(p) - start)
                                + ", alarm t" + (Herds.lastAlarm(p) - start) + ", leader " + (Herds.leaderOf(p) == p ? "self" : Herds.leaderOf(p) == null ? "none"
                                : String.format("%.1f", Herds.leaderOf(p).distanceTo(p)) + " off") + ", at " + rel(h, p.position()) + ", attacker at " + rel(h, player.position())
                                + ", heading " + (Herds.heading(p) == null ? "-" : Math.round(degreesBetween(Herds.heading(p), away)) + " deg off away")
                                + ", target " + Math.round(degreesBetween(new Vec3(p.getMoveControl().getWantedX() - p.getX(), 0, p.getMoveControl().getWantedZ() - p.getZ()), away)) + " deg off away and "
                                + String.format("%.2f", Math.hypot(p.getMoveControl().getWantedX() - p.getX(), p.getMoveControl().getWantedZ() - p.getZ())) + " blocks ahead, " + String.format("%.2f", p.getMoveControl().getWantedY() - p.getY())
                                + " up, motion " + Math.round(degreesBetween(p.getDeltaMovement(), away)) + " deg off away, node " + (p.getNavigation().getPath() == null ? "-" : p.getNavigation().getPath().getNextNodeIndex() + "/" + p.getNavigation().getPath().getNodeCount())
                                + (p.onGround() ? "" : ", in the air") + ")");
                    }
                } else {
                    settled[i] = off < 70 ? settled[i] + 1 : 0;
                    if (settled[i] >= 10 && Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - lastYaw[i])) > 60) {
                        sharp++;
                        if (turns.size() < 12) {
                            net.minecraft.world.level.pathfinder.Path path = p.getNavigation().getPath();
                            Vec3 wanted = new Vec3(p.getMoveControl().getWantedX() - p.getX(), 0, p.getMoveControl().getWantedZ() - p.getZ());
                            Vec3 vel = p.getDeltaMovement();
                            turns.add("pig " + i + " t" + t + " turned " + Math.round(net.minecraft.util.Mth.wrapDegrees(yaw - lastYaw[i]))
                                    + (path != lastPath[i] ? " new path" : "") + " node " + (path == null ? "-" : path.getNextNodeIndex() + "/" + path.getNodeCount())
                                    + " target " + Math.round(degreesBetween(wanted, vel)) + " deg off its motion " + String.format("%.2f", Math.sqrt(wanted.x * wanted.x + wanted.z * wanted.z)) + " away");
                        }
                    }
                }
                lastYaw[i] = yaw;
                lastPath[i] = p.getNavigation().getPath();
            }
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_jitter", timeoutTicks = CHASES * CHASE_TICKS + 100)
    public static void aChasedHerdHitAgainRunsFacingAwayWithoutFlipping(GameTestHelper h) {
        chaseAndCount(h, 0.0, "chased herd, no fighting back", false);
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_jitter2", timeoutTicks = CHASES * CHASE_TICKS + 100)
    public static void aChasedHerdThatFightsBackTurnsOnlyThoseThatChoseToFight(GameTestHelper h) {
        chaseAndCount(h, 0.35, "chased herd, fighting back 0.35", false);
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_jitter3", timeoutTicks = CHASES * CHASE_TICKS + 100)
    public static void aSecondChasedHerdHitAgainRunsFacingAwayWithoutFlipping(GameTestHelper h) {
        chaseAndCount(h, 0.0, "second chased herd, no fighting back", false);
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_jitter4", timeoutTicks = CHASES * CHASE_TICKS + 100)
    public static void aHerdChasedOverRidgesRunsFacingAwayWithoutFlipping(GameTestHelper h) {
        chaseAndCount(h, 0.0, "herd chased over ridges", true);
    }

    @GameTest(template = FLOOR, batch = "camafy_herd_exempt", timeoutTicks = 200)
    public static void leashedAndNamedTameStayPutAndAPigletRunsWithTheAdults(GameTestHelper h) {
        HerdRules.setForTest(RULES);
        floor(h, -2, -2, 14, 14);
        ServerLevel level = h.getLevel();
        FakePlayer player = attacker(h, new BlockPos(0, 1, 6));
        Pig hit = h.spawn(EntityType.PIG, new BlockPos(4, 1, 6));
        Pig adult = h.spawn(EntityType.PIG, new BlockPos(6, 1, 6));
        Pig piglet = h.spawn(EntityType.PIG, new BlockPos(6, 1, 8));
        piglet.setAge(-24000);
        BlockPos fence = new BlockPos(4, 1, 9);
        level.setBlockAndUpdate(h.absolutePos(fence), Blocks.OAK_FENCE.defaultBlockState());
        Pig leashed = h.spawn(EntityType.PIG, new BlockPos(5, 1, 9));
        leashed.setLeashedTo(LeashFenceKnotEntity.getOrCreateKnot(level, h.absolutePos(fence)), true);
        Horse horse = h.spawn(EntityType.HORSE, new BlockPos(3, 1, 4));
        horse.setTamed(true);
        horse.setCustomName(Component.literal("Clover"));
        h.runAfterDelay(5, () -> {
            Vec3 horseAt = horse.position();
            hit.hurt(level.damageSources().playerAttack(player), 1.0f);
            h.runAfterDelay(60, () -> {
                double pigletToAdult = Math.min(piglet.distanceTo(adult), piglet.distanceTo(hit));
                Camafy.LOGGER.info("[herd gametest] adult alarmed {}, piglet alarmed {} {} from an adult, leashed panicking {}, horse panicking {} moved {}",
                        Herds.lastAlarm(adult) >= 0, Herds.lastAlarm(piglet) >= 0, String.format("%.2f", pigletToAdult),
                        Herds.panicking(leashed), Herds.panicking(horse), String.format("%.2f", horse.position().distanceTo(horseAt)));
                if (Herds.lastAlarm(adult) < 0) h.fail("the adult beside the hit pig wasn't alarmed");
                else if (Herds.lastAlarm(piglet) < 0) h.fail("the piglet wasn't alarmed");
                else if (pigletToAdult > 6.0) h.fail("the piglet ended " + String.format("%.2f", pigletToAdult) + " from the adults");
                else if (Herds.panicking(leashed)) h.fail("the leashed pig panicked");
                else if (Herds.panicking(horse)) h.fail("the named tame horse panicked");
                else {
                    HerdRules.setForTest(null);
                    h.succeed();
                }
            });
        });
    }
}
