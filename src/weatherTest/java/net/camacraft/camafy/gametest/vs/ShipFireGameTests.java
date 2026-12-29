package net.camacraft.camafy.gametest.vs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipFire;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.camacraft.camafy.liquid.coating.Coating;
import net.camacraft.camafy.liquid.coating.Coatings;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.api.ships.properties.ChunkClaim;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ships and fire, the rules of 0.1.33 ({@link ShipFire}), with real Valkyrien
 * Skies rafts pinned and moved by VS's own teleport: a raft doesn't catch at a touch but after about a second (at
 * once in lava), the fire spreads over it from where it touched, what stands on the burning part burns, a fire's
 * time can be taken away ({@link ShipFire#reduceFireTicks}), a raft in a fuel's coat catches at once and burns
 * longer (stone too: its coat burns), a wet one is slow to catch, and a raft in water gets wet by itself.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ShipFireGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String BATCH = "camafy_vs_fire";
    private static final int TIMEOUT = 6000; // (a ship gets to its place in real time, and this server may run 200 ticks a second)
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** A fuel for the tests: its coat burns like gasoline's. */
    private static final LiquidProperties FUEL = Liquids.register(LiquidProperties.builder(new ResourceLocation(Camafy.MODID, "test_fuel"))
            .coat(LiquidProperties.Coat.flammable(600, 60)).build());

    /** A row of nine planks with its west end against a fire: not alight for half a second, alight within a second and a half, and then the fire runs down the row. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftCatchesAfterASecondAndTheFireSpreadsFromWhereItTouched(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 0);
        if (rig == null) return;
        Raft raft = rig.raft(Blocks.OAK_PLANKS, 9, 1);
        if (raft == null) return;
        long[] at = new long[2];
        float[] shareAtCatch = new float[1];
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    rig.fire(rig.base);
                    raft.against(rig.base);
                    at[0] = rig.level.getGameTime();
                })
                .thenExecuteFor(12, () -> helper.assertTrue(!ShipFire.burning(rig.level, raft.id()),
                        "the raft was alight " + (rig.level.getGameTime() - at[0]) + " ticks after it touched the fire"))
                .thenWaitUntil(() -> helper.assertTrue(ShipFire.burning(rig.level, raft.id()), "the raft against the fire isn't alight (contact "
                        + ShipFire.contactTicks(rig.level, raft.id()) + " ticks, " + raft.where() + ")"))
                .thenExecute(() -> {
                    at[1] = rig.level.getGameTime();
                    shareAtCatch[0] = ShipFire.burningShare(rig.level, raft.id());
                    long took = at[1] - at[0];
                    helper.assertTrue(took >= 15 && took <= 32, "planks caught after " + took + " ticks in the fire, not about 20");
                    helper.assertTrue(shareAtCatch[0] > 0.0F && shareAtCatch[0] < 0.4F, "just alight, " + shareAtCatch[0] + " of the row burns: it should start at the end in the fire");
                    helper.assertTrue(ShipFire.burningParts(rig.level, raft.id()).length == 5, "one burning part where it touched");
                })
                .thenWaitUntil(() -> helper.assertTrue(ShipFire.burningShare(rig.level, raft.id()) >= 0.99F, "the fire hasn't reached the far end ("
                        + ShipFire.burningShare(rig.level, raft.id()) + " of the row burns)"))
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[1];
                    LOGGER.info("[camafy ship fire test] nine planks: caught after {} ticks, {} of the row then, all of it {} ticks later",
                            at[1] - at[0], shareAtCatch[0], took);
                    helper.assertTrue(took >= 120 && took <= 280, "the fire took " + took + " ticks to run eight blocks of planks, not about 190");
                    ShipFire.extinguish(rig.level, raft.id());
                    rig.close();
                })
                .thenSucceed();
    }

    /** In lava planks catch within half a second. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void lavaCatchesARaftQuicker(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 1);
        if (rig == null) return;
        Raft raft = rig.raft(Blocks.OAK_PLANKS, 3, 1);
        if (raft == null) return;
        long[] at = new long[1];
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    // a lava cell in a stone basin, the raft's end dipped into it from the east
                    for (BlockPos p : BlockPos.betweenClosed(rig.base.offset(-1, 0, -1), rig.base.offset(0, 0, 1))) rig.level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
                    rig.level.setBlock(rig.base, Blocks.LAVA.defaultBlockState(), 3);
                    raft.against(rig.base);
                    at[0] = rig.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(ShipFire.burning(rig.level, raft.id()), "the raft in the lava isn't alight (" + raft.where() + ")"))
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[0];
                    LOGGER.info("[camafy ship fire test] planks in lava: caught after {} ticks, {} fire ticks", took, ShipFire.fireTicks(rig.level, raft.id()));
                    helper.assertTrue(took <= 11, "planks in lava caught after " + took + " ticks");
                    helper.assertTrue(ShipFire.fireTicks(rig.level, raft.id()) > 250, "lava's fire lasts 15 seconds");
                    ShipFire.extinguish(rig.level, raft.id());
                    rig.level.setBlock(rig.base, Blocks.AIR.defaultBlockState(), 3);
                    rig.close();
                })
                .thenSucceed();
    }

    /** A pig on the corner where a deck was lit burns and is hurt at once; one on the far corner only when the fire has spread to it. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void whatStandsOnTheBurningPartBurns(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 2);
        if (rig == null) return;
        Raft raft = rig.raft(Blocks.OAK_PLANKS, 5, 5);
        if (raft == null) return;
        Pig[] pigs = new Pig[2];
        long[] at = new long[1];
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    pigs[0] = rig.pigOn(raft, raft.corner);
                    pigs[1] = rig.pigOn(raft, raft.corner.offset(4, 0, 4));
                    ShipFire.ignite(rig.level, raft.id(), 600, raft.corner);
                    at[0] = rig.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(pigs[0].isOnFire() && pigs[0].getHealth() < pigs[0].getMaxHealth(),
                        "the pig on the burning corner isn't alight and hurt (fire " + pigs[0].getRemainingFireTicks() + ", health " + pigs[0].getHealth() + ")"))
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[0];
                    helper.assertTrue(took <= 12, "the pig on the burning corner took " + took + " ticks to catch");
                    helper.assertTrue(!pigs[1].isOnFire(), "the pig on the far corner burned at once: the fire hadn't reached it");
                })
                .thenWaitUntil(() -> helper.assertTrue(pigs[1].isOnFire(), "the pig on the far corner never caught ("
                        + ShipFire.burningShare(rig.level, raft.id()) + " of the deck burns)"))
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[0];
                    LOGGER.info("[camafy ship fire test] pigs on a 5x5 deck lit at a corner: the far corner's caught after {} ticks", took);
                    helper.assertTrue(took >= 70 && took <= 220, "the far pig caught after " + took + " ticks, not about 130");
                    ShipFire.extinguish(rig.level, raft.id());
                    pigs[0].discard();
                    pigs[1].discard();
                    rig.close();
                })
                .thenSucceed();
    }

    /** A fire's time can be taken away, bit by bit and all of it, and set. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aFiresTimeCanBeTakenAway(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 3);
        if (rig == null) return;
        Raft raft = rig.raft(Blocks.OAK_PLANKS, 3, 3);
        if (raft == null) return;
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    helper.assertTrue(ShipFire.reduceFireTicks(rig.level, raft.id(), 50) == 0, "taking time from a ship that isn't burning did something");
                    ShipFire.ignite(rig.level, raft.id(), 400);
                    int left = ShipFire.reduceFireTicks(rig.level, raft.id(), 100);
                    helper.assertTrue(left == 300 && ShipFire.fireTicks(rig.level, raft.id()) == 300, "400 less 100 left " + left);
                    helper.assertTrue(ShipFire.burningShare(rig.level, raft.id()) == 0.0F || ShipFire.burning(rig.level, raft.id()), "still burning");
                    ShipFire.setFireTicks(rig.level, raft.id(), 40);
                    helper.assertTrue(ShipFire.fireTicks(rig.level, raft.id()) == 40, "set to 40: " + ShipFire.fireTicks(rig.level, raft.id()));
                    left = ShipFire.reduceFireTicks(rig.level, raft.id(), 1000);
                    helper.assertTrue(left == 0 && !ShipFire.burning(rig.level, raft.id()), "all its time taken, it still burns");
                    rig.close();
                })
                .thenSucceed();
    }

    /** In a fuel's coat a plank raft catches at the first look and burns longer, a stone raft burns too, and without the coat stone never does. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftInAFuelsCoatCatchesAtOnceAndBurnsLonger(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 4);
        if (rig == null) return;
        Raft planks = rig.raft(Blocks.OAK_PLANKS, 3, 1);
        Raft stone = rig.raft(Blocks.STONE, 3, 1, 6);
        Raft bare = rig.raft(Blocks.STONE, 3, 1, 12);
        if (planks == null || stone == null || bare == null) return;
        long[] at = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    planks.demandReady();
                    stone.demandReady();
                    bare.demandReady();
                })
                .thenExecute(() -> {
                    Coatings.coatShip(rig.level, planks.id(), FUEL, 600);
                    Coatings.coatShip(rig.level, stone.id(), FUEL, 600);
                    helper.assertTrue(Coatings.ofShip(rig.level, planks.id()).map(Coating::flammable).orElse(false), "the raft has no fuel coat");
                    rig.fire(rig.base);
                    rig.fire(rig.base.offset(0, 0, 6));
                    rig.fire(rig.base.offset(0, 0, 12));
                    planks.against(rig.base);
                    stone.against(rig.base.offset(0, 0, 6));
                    bare.against(rig.base.offset(0, 0, 12));
                    at[0] = rig.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(ShipFire.burning(rig.level, planks.id()) && ShipFire.burning(rig.level, stone.id()),
                        "a raft in a fuel's coat against the fire isn't alight (planks " + ShipFire.burning(rig.level, planks.id()) + ", stone "
                                + ShipFire.burning(rig.level, stone.id()) + ")"))
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[0];
                    int ticks = ShipFire.fireTicks(rig.level, planks.id());
                    LOGGER.info("[camafy ship fire test] fuel-coated rafts: alight after {} ticks, planks {} fire ticks, stone {}", took, ticks,
                            ShipFire.fireTicks(rig.level, stone.id()));
                    helper.assertTrue(took <= 7, "a fuel-coated raft took " + took + " ticks to catch");
                    helper.assertTrue(ticks >= 380, "a fuel-coated raft burns for " + ticks + " ticks, no longer than a plain one's 160");
                    helper.assertTrue(Coatings.ofShip(rig.level, planks.id()).isEmpty(), "the coat is still on the burning raft: it should be what burns");
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(!ShipFire.burning(rig.level, bare.id()), "a stone raft with no coat caught fire");
                    for (Raft r : new Raft[]{planks, stone, bare}) ShipFire.extinguish(rig.level, r.id());
                    rig.close();
                })
                .thenSucceed();
    }

    /**
     * A raft in a fuel's coat catches from a torch two blocks off (the coat's reach, as an entity's: 0.5 + 60 / 40),
     * at its end nearest the torch, at the first look; four blocks off it doesn't, nor does a dry raft two off.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aFuelCoatedRaftCatchesFromATorchTwoBlocksOff(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 7);
        if (rig == null) return;
        Raft near = rig.raft(Blocks.OAK_PLANKS, 3, 1);
        Raft far = rig.raft(Blocks.OAK_PLANKS, 3, 1, 6);
        Raft dry = rig.raft(Blocks.OAK_PLANKS, 3, 1, 12);
        if (near == null || far == null || dry == null) return;
        long[] at = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    near.demandReady();
                    far.demandReady();
                    dry.demandReady();
                })
                .thenExecute(() -> {
                    Coatings.coatShip(rig.level, near.id(), FUEL, 600);
                    Coatings.coatShip(rig.level, far.id(), FUEL, 600);
                    for (int i = 0; i < 3; i++) rig.torch(rig.base.offset(0, 0, 6 * i));
                    near.off(rig.base, 2);
                    far.off(rig.base.offset(0, 0, 6), 4);
                    dry.off(rig.base.offset(0, 0, 12), 2);
                    at[0] = rig.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(ShipFire.burning(rig.level, near.id()), "the fuel-coated raft two blocks from a torch isn't alight ("
                        + Coatings.ofShip(rig.level, near.id()).orElse(null) + ", " + near.where() + ")"))
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[0];
                    double[] parts = ShipFire.burningParts(rig.level, near.id());
                    LOGGER.info("[camafy ship fire test] fuel-coated raft two blocks from a torch: alight after {} ticks, {} fire ticks, burning part {}",
                            took, ShipFire.fireTicks(rig.level, near.id()), java.util.Arrays.toString(parts));
                    helper.assertTrue(took <= 7, "the fuel-coated raft two blocks from a torch took " + took + " ticks to catch");
                    helper.assertTrue(parts.length == 5 && (int) parts[0] == near.corner.getX(),
                            "the fire didn't start at the raft's end nearest the torch: " + java.util.Arrays.toString(parts) + ", that end " + near.corner);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(!ShipFire.burning(rig.level, far.id()), "a fuel-coated raft four blocks from a torch caught");
                    helper.assertTrue(!ShipFire.burning(rig.level, dry.id()), "a dry raft two blocks from a torch caught");
                    helper.assertTrue(Coatings.ofShip(rig.level, far.id()).map(Coating::flammable).orElse(false), "the far raft lost its coat");
                    for (Raft r : new Raft[]{near, far, dry}) ShipFire.extinguish(rig.level, r.id());
                    Coatings.clearShip(rig.level, far.id());
                    for (int i = 0; i < 3; i++) rig.level.setBlock(rig.base.offset(0, 0, 6 * i), Blocks.AIR.defaultBlockState(), 3);
                    rig.close();
                })
                .thenSucceed();
    }

    /** A ship that was just set somewhere else can be back where it was for a moment, while the physics is behind: its time in the fire starts again. */
    private static void fromTheFirstTouch(Rig rig, Raft raft, long[] at) {
        if (!ShipFire.burning(rig.level, raft.id()) && ShipFire.contactTicks(rig.level, raft.id()) == 0) at[0] = rig.level.getGameTime();
    }

    /** A wet raft takes three times as long to catch. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aWetRaftIsSlowToCatch(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 5);
        if (rig == null) return;
        Raft raft = rig.raft(Blocks.OAK_PLANKS, 3, 1);
        if (raft == null) return;
        long[] at = new long[1];
        // no coat of water lasts the many ticks a raft takes here: it gets there in real time, and the test server ticks far faster
        Runnable wet = () -> Coatings.coatShip(rig.level, raft.id(), Liquids.WATER, 2000);
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    wet.run();
                    rig.fire(rig.base);
                    raft.against(rig.base);
                })
                .thenWaitUntil(() -> {
                    wet.run();
                    Vec3 end = raft.ref.toWorld(Vec3.atCenterOf(raft.corner));
                    helper.assertTrue(end != null && Math.abs(end.x - (rig.base.getX() + 1.2)) < 0.05, "the raft isn't at the fire yet");
                })
                .thenExecute(() -> at[0] = rig.level.getGameTime())
                .thenExecuteFor(45, () -> {
                    wet.run();
                    fromTheFirstTouch(rig, raft, at);
                    helper.assertTrue(!ShipFire.burning(rig.level, raft.id()), "the wet raft was alight " + (rig.level.getGameTime() - at[0]) + " ticks after it touched the fire");
                })
                .thenWaitUntil(() -> {
                    wet.run();
                    fromTheFirstTouch(rig, raft, at);
                    helper.assertTrue(ShipFire.burning(rig.level, raft.id()), "the wet raft never caught");
                })
                .thenExecute(() -> {
                    long took = rig.level.getGameTime() - at[0];
                    LOGGER.info("[camafy ship fire test] wet planks: caught after {} ticks", took);
                    helper.assertTrue(took >= 55 && took <= 75, "wet planks caught after " + took + " ticks, not about 60");
                    ShipFire.extinguish(rig.level, raft.id());
                    rig.close();
                })
                .thenSucceed();
    }

    /** A raft set in a pool of water is wet within three seconds, by itself. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftInWaterGetsWet(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 6);
        if (rig == null) return;
        Raft raft = rig.raft(Blocks.OAK_PLANKS, 3, 3);
        if (raft == null) return;
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    helper.assertTrue(Coatings.ofShip(rig.level, raft.id()).isEmpty(), "a raft in the air has a coat");
                    // a 3x3 pool one deep in a stone rim, the raft set into it
                    for (BlockPos p : BlockPos.betweenClosed(rig.base.offset(-1, 0, -1), rig.base.offset(3, 0, 3))) rig.level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
                    for (BlockPos p : BlockPos.betweenClosed(rig.base, rig.base.offset(2, 0, 2))) rig.level.setBlock(p, Blocks.WATER.defaultBlockState(), 3);
                    raft.put(new Vector3d(rig.base.getX() + 0.5, rig.base.getY() + 0.5, rig.base.getZ() + 0.5));
                })
                .thenWaitUntil(() -> helper.assertTrue(Coatings.ofShip(rig.level, raft.id()).map(Coating::wet).orElse(false),
                        "the raft in the pool isn't wet (" + Coatings.ofShip(rig.level, raft.id()).orElse(null) + ", " + raft.where() + ")"))
                .thenExecute(() -> {
                    for (BlockPos p : BlockPos.betweenClosed(rig.base, rig.base.offset(2, 0, 2))) rig.level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    rig.close();
                })
                .thenSucceed();
    }

    // ---- the rig ------------------------------------------------------------------------------------

    /** One test's patch of the world: its base cell (the first air over the ground), a watcher so VS loads its rafts. */
    private static final class Rig {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos base;
        final FakePlayer watcher;

        private Rig(GameTestHelper helper, BlockPos base, FakePlayer watcher) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.base = base;
            this.watcher = watcher;
        }

        @Nullable
        static Rig open(GameTestHelper helper, int index) {
            if (!Ships.available()) {
                LOGGER.warn("[camafy ship fire test] no Valkyrien Skies on this runtime: nothing to burn");
                helper.succeed();
                return null;
            }
            ServerLevel level = helper.getLevel();
            level.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(false, level.getServer()); // the rafts stay whole
            int x = 3000 + 96 * index;
            int z = 3400;
            for (int cx = (x - 16) >> 4; cx <= (x + 32) >> 4; cx++) {
                for (int cz = (z - 16) >> 4; cz <= (z + 32) >> 4; cz++) level.setChunkForced(cx, cz, true);
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            FakePlayer watcher = FakePlayerFactory.get(level, new GameProfile(
                    UUID.nameUUIDFromBytes(("camafy-ship-fire-" + index).getBytes(StandardCharsets.UTF_8)), "[Camafy ship fire " + index + "]"));
            watcher.setPos(x + 4.5, y + 10.0, z + 6.5);
            List<ServerPlayer> players = playerList(level);
            if (!players.contains(watcher)) players.add(watcher);
            return new Rig(helper, new BlockPos(x, y, z), watcher);
        }

        /** A fire that stays: netherrack under {@code cell} and fire in it. */
        void fire(BlockPos cell) {
            level.setBlock(cell.below(), Blocks.NETHERRACK.defaultBlockState(), 3);
            level.setBlock(cell, Blocks.FIRE.defaultBlockState(), 3);
        }

        /** A torch on stone in {@code cell}. */
        void torch(BlockPos cell) {
            level.setBlock(cell.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(cell, Blocks.TORCH.defaultBlockState(), 3);
        }

        @Nullable
        Raft raft(Block block, int length, int width) {
            return raft(block, length, width, 0);
        }

        /** A flat raft {@code length} along x by {@code width} along z, built in the air beside the rig, pinned. */
        @Nullable
        Raft raft(Block block, int length, int width, int zOffset) {
            BlockPos at = base.offset(2, 8, 16 + zOffset);
            Set<BlockPos> blocks = new LinkedHashSet<>();
            for (int dx = 0; dx < length; dx++) {
                for (int dz = 0; dz < width; dz++) {
                    BlockPos pos = at.offset(dx, 0, dz);
                    level.setBlock(pos, block.defaultBlockState(), 3);
                    blocks.add(pos.immutable());
                }
            }
            ServerShip ship = ShipAssembler.assembleToShip(level, blocks, 1.0);
            if (ship == null) {
                helper.fail("VS couldn't assemble a raft of " + block);
                return null;
            }
            ship.setStatic(true);
            ChunkClaim claim = ship.getChunkClaim();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) level.setChunkForced(claim.getXMiddle() + dx, claim.getZMiddle() + dz, true);
            }
            return new Raft(this, ship, block);
        }

        /** A pig that can't move or die, standing on one of the raft's blocks. */
        Pig pigOn(Raft raft, BlockPos shipBlock) {
            Vec3 top = raft.ref.toWorld(new Vec3(shipBlock.getX() + 0.5, shipBlock.getY() + 1.0, shipBlock.getZ() + 0.5));
            Pig pig = EntityType.PIG.create(level);
            pig.setNoAi(true);
            pig.setPersistenceRequired();
            pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
            pig.setHealth(1000.0F);
            pig.moveTo(top.x, top.y, top.z, 0.0F, 0.0F);
            level.addFreshEntity(pig);
            return pig;
        }

        void close() {
            playerList(level).remove(watcher);
            level.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(true, level.getServer());
        }
    }

    /** A pinned flat raft, moved by VS's teleport. */
    private static final class Raft {
        final Rig rig;
        final ServerShip ship;
        final ShipRef ref;
        final Block block;
        /** The raft's block with the lowest x, then z (shipyard). */
        @Nullable
        BlockPos corner;

        Raft(Rig rig, ServerShip ship, Block block) {
            this.rig = rig;
            this.ship = ship;
            this.ref = ShipRef.of(rig.level, ship.getId());
            this.block = block;
        }

        long id() {
            return ship.getId();
        }

        /** Game-test condition: VS has loaded the raft with its blocks. */
        void demandReady() {
            rig.helper.assertTrue(ref.isLoaded(), "VS hasn't loaded raft " + ship.getId() + " yet");
            if (corner == null) {
                BlockPos[] found = {null};
                ref.forEachBlock(state -> state.is(block), (pos, state) -> {
                    BlockPos c = found[0];
                    if (c == null || pos.getX() < c.getX() || pos.getX() == c.getX() && pos.getZ() < c.getZ()) found[0] = pos.immutable();
                });
                corner = found[0];
            }
            rig.helper.assertTrue(corner != null, "raft " + ship.getId() + " has no " + block + " yet");
        }

        /** Moves the raft so its corner block's centre is at {@code centre} in the world. */
        void put(Vector3d centre) {
            if (corner == null) throw new IllegalStateException("the raft isn't ready");
            ShipTransform transform = ship.getTransform();
            Vector3d offset = new Vector3d(corner.getX() + 0.5, corner.getY() + 0.5, corner.getZ() + 0.5).sub(transform.getPositionInShip());
            Quaterniond rotation = new Quaterniond(transform.getShipToWorldRotation());
            rotation.transform(offset);
            teleport(ship, new Vector3d(centre).sub(offset), rotation);
        }

        /**
         * Sets the raft east of {@code cell} with its west end 0.3 blocks into it: the end block's corners are in the
         * cell (it touches what is there) and its centre isn't (it doesn't cover the cell: a fire there isn't smothered).
         */
        void against(BlockPos cell) {
            put(new Vector3d(cell.getX() + 1.2, cell.getY() + 0.5, cell.getZ() + 0.5));
        }

        /** Sets the raft east of {@code cell}, level with it, {@code gap} empty blocks between the cell and its west end. */
        void off(BlockPos cell, int gap) {
            put(new Vector3d(cell.getX() + 1 + gap + 0.5, cell.getY() + 0.5, cell.getZ() + 0.5));
        }

        String where() {
            if (corner == null) return "not ready";
            return "raft " + ship.getId() + "'s corner block centre at " + ref.toWorld(Vec3.atCenterOf(corner));
        }
    }

    /** VS's own ship teleport (by reflection: its teleport data lives in VS's internal classes, with Kotlin default arguments). */
    private static void teleport(ServerShip ship, Vector3d position, Quaterniond rotation) {
        try {
            Class<?> dataClass = Class.forName("org.valkyrienskies.core.impl.game.ShipTeleportDataImpl");
            Class<?> marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker");
            java.lang.reflect.Constructor<?> ctor = dataClass.getConstructor(org.joml.Vector3dc.class, org.joml.Quaterniondc.class,
                    org.joml.Vector3dc.class, org.joml.Vector3dc.class, String.class, Double.class, org.joml.Vector3dc.class, int.class, marker);
            Object data = ctor.newInstance(position, rotation, new Vector3d(), new Vector3d(), ship.getChunkClaimDimension(), 1.0, null,
                    1 << 6, null);
            Object world = org.valkyrienskies.mod.api.ValkyrienSkies.api().getServerShipWorld(
                    net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer());
            for (java.lang.reflect.Method m : world.getClass().getMethods()) {
                if (m.getName().equals("teleportShip") && m.getParameterCount() == 2) {
                    m.invoke(world, ship, data);
                    return;
                }
            }
            throw new IllegalStateException("VS's ship world has no teleportShip");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("can't move the raft: " + e, e);
        }
    }

    /** The server's own player list (what VS reads), not the read-only view {@code getPlayers()} hands out. */
    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> playerList(ServerLevel level) {
        try {
            return (List<ServerPlayer>) ObfuscationReflectionHelper.findField(PlayerList.class, "f_11196_")
                    .get(level.getServer().getPlayerList());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("can't reach the server's player list", e);
        }
    }
}
