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
 * stops; a leashed pig and a named tame horse stay put, a piglet runs with the adults. Each test sets its own herds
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
        h.runAfterDelay(5, () -> {
            float start = golem.getHealth();
            cow.hurt(h.getLevel().damageSources().mobAttack(golem), 1.0f);
            if (!Herds.charging(cow)) {
                h.fail("the cow didn't turn on its attacker (chance 1)");
                return;
            }
            h.runAfterDelay(100, () -> {
                float afterCharge = golem.getHealth();
                int landed = Herds.hitsLanded(cow);
                h.runAfterDelay(40, () -> {
                    Camafy.LOGGER.info("[herd gametest] golem {} -> {} -> {}, blows {}, charging {}", start, afterCharge, golem.getHealth(), landed, Herds.charging(cow));
                    if (landed != 1) h.fail("the cow landed " + landed + " blows, not 1");
                    else if (Math.abs(start - afterCharge - 3.0f) > 0.01f) h.fail("the blow took " + (start - afterCharge) + ", not 3");
                    else if (Herds.charging(cow)) h.fail("the cow was still charging after its blow");
                    else if (golem.getHealth() != afterCharge) h.fail("the cow hit again after stopping");
                    else {
                        HerdRules.setForTest(null);
                        h.succeed();
                    }
                });
            });
        });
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
