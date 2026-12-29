package net.camacraft.camafy.gametest.vs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipRedstone;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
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
 * Camafy's redstone bridge ({@link ShipRedstone}) with real Valkyrien Skies ships: a ship block counts for
 * redstone as if it stood in the world cell its centre is in, and a world block shows in the ship cell its
 * centre is in. Two cases first: a raft carrying a redstone block moved past a world lamp, a
 * piston and a door, each switching on as it passes and off as it leaves; and a raft carrying a lamp moved
 * beside a world redstone block. Then a world lever working a piston on a raft, two rafts, and a turned
 * raft. Ships are pinned (static) and moved by VS's own teleport, so every step lands exactly.
 *
 * <p>Each test builds its scene in its own patch of the flat test world (x 3000 and up), far from every
 * test plot, with a watcher player VS loads the ships for.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class RedstoneBridgeGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String BATCH = "camafy_vs_redstone";
    private static final int TIMEOUT = 1200;

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftCarryingARedstoneBlockWorksTheWorldAsItPasses(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 0);
        if (scene == null) return;
        BlockPos lamp = scene.base;
        BlockPos piston = scene.base.offset(4, 0, 0);
        BlockPos door = scene.base.offset(8, 0, 0);
        scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        scene.level.setBlock(piston, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.UP), 3);
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        scene.level.setBlock(door, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 3);
        scene.level.setBlock(door.above(), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> raft.put(lamp.south()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(lit(scene.level, lamp), "the world lamp beside the raft's redstone block is dark ("
                            + raft.where() + ")");
                    helper.assertFalse(extended(scene.level, piston), "the piston fired with the redstone block 4 blocks away");
                    helper.assertFalse(open(scene.level, door), "the door opened with the redstone block 8 blocks away");
                })
                .thenExecute(() -> report(scene, "lamp lit beside " + raft.where()))
                .thenExecute(() -> raft.put(piston.south()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(extended(scene.level, piston), "the piston didn't fire beside the redstone block (" + raft.where() + ")");
                    helper.assertFalse(lit(scene.level, lamp), "the lamp stayed lit after the raft moved on");
                })
                .thenExecute(() -> report(scene, "piston out, lamp dark beside " + raft.where()))
                .thenExecute(() -> raft.put(door.south()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(open(scene.level, door), "the door didn't open beside the redstone block (" + raft.where() + ")");
                    helper.assertFalse(extended(scene.level, piston), "the piston stayed out after the raft moved on");
                })
                .thenExecute(() -> raft.put(door.south(6)))
                .thenWaitUntil(() -> helper.assertFalse(open(scene.level, door), "the door stayed open after the raft left"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aLampOnARaftLightsBesideAWorldRedstoneBlock(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 1);
        if (scene == null) return;
        BlockPos source = scene.base;
        scene.level.setBlock(source, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_LAMP, 0);
        if (raft == null) return;

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> raft.put(source.south()))
                .thenWaitUntil(() -> helper.assertTrue(lit(scene.level, raft.shipBlock), "the raft's lamp beside the world's "
                        + "redstone block is dark (" + raft.where() + ")"))
                .thenExecute(() -> raft.put(source.south(5)))
                .thenWaitUntil(() -> helper.assertFalse(lit(scene.level, raft.shipBlock), "the raft's lamp stayed lit 5 blocks away"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aWorldLeverWorksAPistonOnARaft(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 2);
        if (scene == null) return;
        BlockPos lever = scene.base;
        scene.level.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR)
                .setValue(LeverBlock.FACING, Direction.NORTH), 3);
        Raft raft = scene.raft(Blocks.PISTON, 0);
        if (raft == null) return;
        long[] placedAt = {0};

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    raft.put(lever.east());
                    placedAt[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - placedAt[0] >= 10, "letting the raft settle"))
                .thenExecute(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the raft's piston fired with the lever off"))
                .thenExecute(() -> pull(scene.level, lever))
                .thenWaitUntil(() -> helper.assertTrue(extended(scene.level, raft.shipBlock), "the raft's piston didn't fire when "
                        + "the world lever beside it was switched on (" + raft.where() + ")"))
                .thenExecute(() -> raft.put(lever.east().south(6)))
                .thenWaitUntil(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the raft's piston stayed out after "
                        + "the raft moved away from the lever"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void twoRaftsPowerEachOther(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 3);
        if (scene == null) return;
        Raft source = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (source == null) return;
        Raft lamp = scene.raft(Blocks.REDSTONE_LAMP, 4);
        if (lamp == null) return;
        BlockPos meet = scene.base.above(2);

        helper.startSequence()
                .thenWaitUntil(() -> {
                    source.demandReady();
                    lamp.demandReady();
                })
                .thenExecute(() -> {
                    source.put(meet);
                    lamp.put(meet.south());
                })
                .thenWaitUntil(() -> helper.assertTrue(lit(scene.level, lamp.shipBlock), "the lamp raft beside the redstone-block "
                        + "raft is dark (source " + source.where() + ", lamp " + lamp.where() + ")"))
                .thenExecute(() -> source.put(meet.north(6)))
                .thenWaitUntil(() -> helper.assertFalse(lit(scene.level, lamp.shipBlock), "the lamp raft stayed lit after the "
                        + "other raft moved away"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aTurnedRaftCountsInTheCellItsCentreIsIn(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 4);
        if (scene == null) return;
        BlockPos lamp = scene.base;
        scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;
        Quaterniond turned = new Quaterniond().rotateY(Math.toRadians(35.0)).rotateX(Math.toRadians(20.0));

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> raft.put(lamp.south(), turned))
                .thenWaitUntil(() -> helper.assertTrue(lit(scene.level, lamp), "the lamp beside the turned raft's redstone block "
                        + "is dark (" + raft.where() + ")"))
                .thenExecute(() -> raft.put(lamp.south(4), turned))
                .thenWaitUntil(() -> helper.assertFalse(lit(scene.level, lamp), "the lamp stayed lit after the turned raft moved on"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftInWaterStillCounts(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 5);
        if (scene == null) return;
        BlockPos lamp = scene.base;
        BlockPos pool = lamp.south();
        scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        // a walled pool cell beside the lamp, so the water stays put
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (pool.relative(d).equals(lamp)) continue;
            scene.level.setBlock(pool.relative(d), Blocks.GLASS.defaultBlockState(), 3);
        }
        scene.level.setBlock(pool, Blocks.WATER.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> helper.assertFalse(lit(scene.level, lamp), "the lamp beside plain water is lit"))
                .thenExecute(() -> raft.put(pool))
                .thenWaitUntil(() -> helper.assertTrue(lit(scene.level, lamp), "the lamp beside the raft's redstone block, "
                        + "whose centre is in a water cell, is dark (" + raft.where() + ")"))
                // water is an open cell: the redstone block stands in it, it doesn't power the water itself
                .thenExecute(() -> helper.assertTrue(ShipRedstone.sameCellSignal(scene.level, pool) == 0, "the water cell the "
                        + "redstone block is in gets a same-cell signal of " + ShipRedstone.sameCellSignal(scene.level, pool)))
                .thenExecute(() -> report(scene, "lamp lit beside a redstone block in water: " + raft.where()))
                .thenExecute(() -> raft.put(pool.south(5)))
                .thenWaitUntil(() -> helper.assertFalse(lit(scene.level, lamp), "the lamp stayed lit after the raft left the water cell"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftOnACellBoundaryDoesNotFlicker(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 6);
        if (scene == null) return;
        BlockPos lamp = scene.base;
        BlockPos beside = lamp.south();
        scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;
        // the redstone block's centre 0.1 past the cell's far face (inside the 0.2 margin), then 0.35 past it
        Vector3d justPast = new Vector3d(beside.getX() + 0.5, beside.getY() + 0.5, beside.getZ() + 1.1);
        Vector3d wellPast = new Vector3d(beside.getX() + 0.5, beside.getY() + 0.5, beside.getZ() + 1.35);
        long[] since = {0};

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> raft.put(beside))
                .thenWaitUntil(() -> helper.assertTrue(lit(scene.level, lamp), "the lamp beside the redstone block is dark ("
                        + raft.where() + ")"))
                .thenExecute(() -> {
                    raft.putCentre(justPast, new Quaterniond(raft.ship.getTransform().getShipToWorldRotation()));
                    since[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - since[0] >= 10, "letting the raft settle"))
                .thenExecute(() -> helper.assertTrue(lit(scene.level, lamp), "the lamp went out with the redstone block's centre "
                        + "only 0.1 past the cell's face (" + raft.where() + ")"))
                .thenExecute(() -> report(scene, "still lit 0.1 past the face: " + raft.where()))
                .thenExecute(() -> raft.putCentre(wellPast, new Quaterniond(raft.ship.getTransform().getShipToWorldRotation())))
                .thenWaitUntil(() -> helper.assertFalse(lit(scene.level, lamp), "the lamp stayed lit with the redstone block's "
                        + "centre 0.35 past the cell's face (" + raft.where() + ")"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aBigRaftLightsEveryLampAlongItsSide(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 7);
        if (scene == null) return;
        int size = 16; // 256 redstone blocks: more updates than one tick's budget, so they spread over ticks
        List<BlockPos> lamps = new java.util.ArrayList<>();
        for (int i = 0; i < size; i++) {
            BlockPos lamp = scene.base.offset(i, 0, 0);
            scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
            lamps.add(lamp);
        }
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0, size);
        if (raft == null) return;

        helper.startSequence()
                .thenWaitUntil(() -> {
                    raft.demandReady();
                    helper.assertTrue(raft.count == size * size, "the big raft has " + raft.count + " of its " + size * size
                            + " redstone blocks loaded");
                })
                .thenExecute(() -> raft.put(scene.base.south()))
                .thenWaitUntil(() -> {
                    for (BlockPos lamp : lamps) {
                        helper.assertTrue(lit(scene.level, lamp), "the lamp at " + lamp + " beside the big raft is dark ("
                                + raft.where() + ")");
                    }
                })
                .thenExecute(() -> report(scene, "all " + size + " lamps lit beside the big raft: " + raft.where()))
                .thenExecute(() -> raft.put(scene.base.south(6)))
                .thenWaitUntil(() -> {
                    for (BlockPos lamp : lamps) {
                        helper.assertFalse(lit(scene.level, lamp), "the lamp at " + lamp + " stayed lit after the big raft left");
                    }
                })
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    /** A raft's redstone block resting right on world dust lights that dust and its line (0.1.22). */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRedstoneBlockRestingOnDustLightsTheLine(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 8);
        if (scene == null) return;
        BlockPos under = scene.base;
        BlockPos end = scene.base.east(3);
        BlockPos lamp = scene.base.east(4);
        scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        dust(scene.level, List.of(under, under.east(), under.east(2), end));
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    helper.assertTrue(power(scene.level, under) == 0, "the dust is powered before the raft came");
                    helper.assertFalse(lit(scene.level, lamp), "the lamp is lit before the raft came");
                })
                .thenExecute(() -> raft.put(under))
                .thenWaitUntil(() -> {
                    helper.assertTrue(power(scene.level, under) == 15, "the dust under the raft's redstone block has power "
                            + power(scene.level, under) + ", not 15 (" + raft.where() + ")");
                    helper.assertTrue(power(scene.level, end) == 12, "the end of the dust line has power " + power(scene.level, end)
                            + ", not 12");
                    helper.assertTrue(lit(scene.level, lamp), "the lamp at the end of the dust line is dark");
                    helper.assertTrue(ShipRedstone.sameCellSignal(scene.level, under) == 15, "the dust's cell gets a same-cell "
                            + "signal of " + ShipRedstone.sameCellSignal(scene.level, under));
                })
                .thenExecute(() -> report(scene, "dust 15, line end 12, lamp lit under " + raft.where()))
                .thenExecute(() -> raft.put(under.south(5)))
                .thenWaitUntil(() -> {
                    helper.assertTrue(power(scene.level, under) == 0, "the dust kept power " + power(scene.level, under)
                            + " after the raft left");
                    helper.assertTrue(power(scene.level, end) == 0, "the end of the line kept power " + power(scene.level, end));
                    helper.assertFalse(lit(scene.level, lamp), "the lamp stayed lit after the raft left the dust");
                })
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    /** A raft's redstone block in a powered rail's cell powers the rail, and leaving unpowers it (0.1.22). */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRedstoneBlockOnAPoweredRailPowersIt(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 9);
        if (scene == null) return;
        BlockPos rail = scene.base;
        scene.level.setBlock(rail, Blocks.POWERED_RAIL.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> helper.assertFalse(railPowered(scene.level, rail), "the rail is powered before the raft came"))
                .thenExecute(() -> raft.put(rail))
                .thenWaitUntil(() -> helper.assertTrue(railPowered(scene.level, rail), "the powered rail under the raft's redstone "
                        + "block isn't powered (" + raft.where() + ")"))
                .thenExecute(() -> report(scene, "rail powered under " + raft.where()))
                .thenExecute(() -> raft.put(rail.south(5)))
                .thenWaitUntil(() -> helper.assertFalse(railPowered(scene.level, rail), "the rail stayed powered after the raft left"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    /** A full solid block keeps a ship block out of its cell: a redstone block tunnelled into a lamp doesn't light it. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aFullBlockKeepsAShipBlockOutOfItsCell(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 10);
        if (scene == null) return;
        BlockPos lamp = scene.base;
        scene.level.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_BLOCK, 0);
        if (raft == null) return;
        long[] since = {0};

        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    raft.put(lamp);
                    since[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - since[0] >= 10, "letting the raft settle"))
                .thenExecute(() -> {
                    helper.assertFalse(lit(scene.level, lamp), "a lamp lit with a ship's redstone block inside its own cell");
                    helper.assertTrue(ShipRedstone.sameCellSignal(scene.level, lamp) == 0, "a full block's cell gets a same-cell "
                            + "signal of " + ShipRedstone.sameCellSignal(scene.level, lamp));
                })
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    // ---- the world working a ship (0.1.28: a button beside a piston ship) ----------------------------

    /** A world stone button on the floor beside a raft's piston: pressing it fires the piston, its release retracts it. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aWorldButtonWorksAPistonOnARaft(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 11);
        if (scene == null) return;
        BlockPos button = scene.base;
        floorButton(scene.level, button);
        Raft raft = scene.raft(Blocks.PISTON, 0);
        if (raft == null) return;
        buttonPressFiresTheRaftsPiston(helper, scene, raft, button, () -> raft.put(button.east()), "floor button beside");
    }

    /** A button on a world wall: the wall block it powers works a raft's piston touching the wall's other side. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aButtonOnAWorldWallWorksAPistonBehindIt(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 12);
        if (scene == null) return;
        BlockPos wall = scene.base;
        scene.level.setBlock(wall, Blocks.STONE.defaultBlockState(), 3);
        BlockPos button = wall.west();
        scene.level.setBlock(button, Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.WALL)
                .setValue(ButtonBlock.FACING, Direction.WEST), 3);
        Raft raft = scene.raft(Blocks.PISTON, 0);
        if (raft == null) return;
        buttonPressFiresTheRaftsPiston(helper, scene, raft, button, () -> raft.put(wall.east()), "wall button, piston behind the wall at");
    }

    /**
     * As it happens in play: a free (unpinned) piston ship set down on the ground beside a world button, left to come to
     * rest under Valkyrien Skies' physics, then the button pressed.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aFreeShipRestingBesideAButtonHearsIt(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 13);
        if (scene == null) return;
        BlockPos button = scene.base;
        floorButton(scene.level, button);
        Raft raft = scene.raft(Blocks.PISTON, 0);
        if (raft == null) return;
        long[] since = {0};
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    // just above its resting place, then let go: it settles on the ground under physics
                    raft.putCentre(new Vector3d(button.getX() + 1.5, button.getY() + 0.55, button.getZ() + 0.5),
                            new Quaterniond(raft.ship.getTransform().getShipToWorldRotation()));
                    raft.ship.setStatic(false);
                    since[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - since[0] >= 60, "letting the ship come to rest"))
                .thenExecute(() -> report(scene, "free piston ship at rest: " + raft.where()))
                .thenExecute(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the resting ship's piston fired before the button"))
                .thenExecute(() -> press(scene.level, button))
                .thenWaitUntil(() -> helper.assertTrue(extended(scene.level, raft.shipBlock), "the resting ship's piston didn't fire when "
                        + "the world button beside it was pressed (" + raft.where() + ")"))
                .thenExecute(() -> report(scene, "piston out on the free ship: " + raft.where()))
                .thenExecute(() -> raft.ship.setStatic(true)) // (left free it falls out of the world once its ground unloads)
                .thenWaitUntil(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the free ship's piston stayed out after the "
                        + "button let go"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    /** A raft's piston brought beside a world redstone block fires as it arrives, and retracts when the raft leaves. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRaftBroughtBesideAPoweredBlockFiresItsPiston(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 14);
        if (scene == null) return;
        BlockPos source = scene.base;
        scene.level.setBlock(source, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        Raft raft = scene.raft(Blocks.PISTON, 0);
        if (raft == null) return;
        long[] since = {0};
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    raft.put(source.east(5));
                    since[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - since[0] >= 10, "letting the raft settle"))
                .thenExecute(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the piston fired 5 blocks from the redstone block"))
                .thenExecute(() -> raft.put(source.east()))
                .thenWaitUntil(() -> helper.assertTrue(extended(scene.level, raft.shipBlock), "the raft's piston didn't fire when brought "
                        + "beside the world's redstone block (" + raft.where() + ")"))
                .thenExecute(() -> raft.put(source.east(6)))
                .thenWaitUntil(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the piston stayed out after the raft left"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    /** A world lever beside a raft's lamp switches it on and off. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aWorldLeverSwitchesALampOnARaft(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 15);
        if (scene == null) return;
        BlockPos lever = scene.base;
        scene.level.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR)
                .setValue(LeverBlock.FACING, Direction.NORTH), 3);
        Raft raft = scene.raft(Blocks.REDSTONE_LAMP, 0);
        if (raft == null) return;
        long[] since = {0};
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    raft.put(lever.east());
                    since[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - since[0] >= 10, "letting the raft settle"))
                .thenExecute(() -> helper.assertFalse(lit(scene.level, raft.shipBlock), "the raft's lamp is lit with the lever off"))
                .thenExecute(() -> pull(scene.level, lever))
                .thenWaitUntil(() -> helper.assertTrue(lit(scene.level, raft.shipBlock), "the raft's lamp didn't light when the world "
                        + "lever beside it was switched on (" + raft.where() + ")"))
                .thenExecute(() -> pull(scene.level, lever))
                .thenWaitUntil(() -> helper.assertFalse(lit(scene.level, raft.shipBlock), "the raft's lamp stayed lit after the lever "
                        + "was switched off"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    /** A raft turned 20 degrees: the world button in the cell its piston's side faces into still works it. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aTurnedRaftsPistonHearsAWorldButton(GameTestHelper helper) {
        Scene scene = Scene.open(helper, 16);
        if (scene == null) return;
        BlockPos button = scene.base;
        floorButton(scene.level, button);
        Raft raft = scene.raft(Blocks.PISTON, 0);
        if (raft == null) return;
        Quaterniond turned = new Quaterniond().rotateY(Math.toRadians(20.0));
        buttonPressFiresTheRaftsPiston(helper, scene, raft, button, () -> raft.put(button.east(), turned), "a raft turned 20 degrees beside");
    }

    /** Puts the raft beside the button, presses it: the raft's piston fires, then retracts when the button lets go. */
    private static void buttonPressFiresTheRaftsPiston(GameTestHelper helper, Scene scene, Raft raft, BlockPos button, Runnable place,
                                                      String what) {
        long[] since = {0};
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    place.run();
                    since[0] = scene.level.getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(scene.level.getGameTime() - since[0] >= 10, "letting the raft settle"))
                .thenExecute(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the raft's piston fired before the button"))
                .thenExecute(() -> press(scene.level, button))
                .thenWaitUntil(() -> helper.assertTrue(extended(scene.level, raft.shipBlock), "the raft's piston didn't fire when the "
                        + what + " it was pressed (" + raft.where() + ")"))
                .thenExecute(() -> report(scene, "piston out: " + what + " " + raft.where()))
                .thenWaitUntil(() -> helper.assertFalse(extended(scene.level, raft.shipBlock), "the raft's piston stayed out after the "
                        + "button let go (" + what + ")"))
                .thenExecute(() -> report(scene, "done"))
                .thenExecute(scene::close)
                .thenSucceed();
    }

    private static void floorButton(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR)
                .setValue(ButtonBlock.FACING, Direction.NORTH), 3);
    }

    private static void press(ServerLevel level, BlockPos button) {
        BlockState state = level.getBlockState(button);
        if (state.getBlock() instanceof ButtonBlock block) block.press(state, level, button);
    }

    // ---- helpers ---------------------------------------------------------------------------------

    /** Lays redstone dust on {@code cells}, then lets each piece connect to its neighbours as a placed one would. */
    private static void dust(ServerLevel level, List<BlockPos> cells) {
        for (BlockPos pos : cells) level.setBlock(pos, Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
        for (BlockPos pos : cells) level.setBlock(pos, Block.updateFromNeighbourShapes(level.getBlockState(pos), level, pos), 3);
    }

    private static int power(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(RedStoneWireBlock.POWER) ? state.getValue(RedStoneWireBlock.POWER) : -1;
    }

    private static boolean railPowered(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(PoweredRailBlock.POWERED) && state.getValue(PoweredRailBlock.POWERED);
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private static void report(Scene scene, String what) {
        LOGGER.info("[camafy redstone bridge test] {}: {} (game time {}, followed {})", scene.base, what,
                scene.level.getGameTime(), ShipRedstone.followed(scene.level));
    }

    private static boolean lit(ServerLevel level, @Nullable BlockPos pos) {
        if (pos == null) return false;
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(RedstoneLampBlock.LIT) && state.getValue(RedstoneLampBlock.LIT);
    }

    private static boolean extended(ServerLevel level, @Nullable BlockPos pos) {
        if (pos == null) return false;
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(PistonBaseBlock.EXTENDED) && state.getValue(PistonBaseBlock.EXTENDED);
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(DoorBlock.OPEN) && state.getValue(DoorBlock.OPEN);
    }

    private static void pull(ServerLevel level, BlockPos lever) {
        BlockState state = level.getBlockState(lever);
        if (state.getBlock() instanceof LeverBlock block) block.pull(state, level, lever);
    }

    /** One test's patch of the world: its base cell on the ground, the watcher, its rafts. */
    private static final class Scene {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos base;
        final FakePlayer watcher;

        private Scene(GameTestHelper helper, BlockPos base, FakePlayer watcher) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.base = base;
            this.watcher = watcher;
        }

        @Nullable
        static Scene open(GameTestHelper helper, int index) {
            if (!Ships.available()) {
                LOGGER.warn("[camafy redstone bridge test] no Valkyrien Skies on this runtime: nothing to bridge");
                helper.succeed();
                return null;
            }
            ServerLevel level = helper.getLevel();
            int x = 3000 + 96 * index;
            int z = 3000;
            for (int cx = (x - 16) >> 4; cx <= (x + 32) >> 4; cx++) {
                for (int cz = (z - 16) >> 4; cz <= (z + 32) >> 4; cz++) level.setChunkForced(cx, cz, true);
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos base = new BlockPos(x, y, z);
            FakePlayer watcher = FakePlayerFactory.get(level, new GameProfile(
                    UUID.nameUUIDFromBytes(("camafy-redstone-bridge-" + index).getBytes(StandardCharsets.UTF_8)), "[Camafy redstone " + index + "]"));
            watcher.setPos(x + 4.5, y + 10.0, z + 6.5);
            List<ServerPlayer> players = playerList(level);
            if (!players.contains(watcher)) players.add(watcher);
            return new Scene(helper, base, watcher);
        }

        /** A one-block raft of {@code block}, built in the air beside the scene, pinned. */
        @Nullable
        Raft raft(Block block, int xOffset) {
            return raft(block, xOffset, 1);
        }

        /** A flat {@code size} x {@code size} raft of {@code block}, built in the air beside the scene, pinned. */
        @Nullable
        Raft raft(Block block, int xOffset, int size) {
            BlockPos at = base.offset(xOffset, 6, 14);
            Set<BlockPos> blocks = new LinkedHashSet<>();
            for (int dx = 0; dx < size; dx++) {
                for (int dz = 0; dz < size; dz++) {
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

        void close() {
            playerList(level).remove(watcher);
        }
    }

    /** A pinned one-block ship, moved by VS's teleport so its block's centre lands on a cell's centre. */
    private static final class Raft {
        final Scene scene;
        final ServerShip ship;
        final ShipRef ref;
        final Block block;
        /** The raft's block with the lowest x, then z (its north-west corner): what {@link #put} places. */
        @Nullable
        BlockPos shipBlock;
        /** How many of the raft's blocks VS had loaded when it became ready. */
        int count;

        Raft(Scene scene, ServerShip ship, Block block) {
            this.scene = scene;
            this.ship = ship;
            this.ref = ShipRef.of(scene.level, ship.getId());
            this.block = block;
        }

        /** Game-test condition: VS has loaded the raft with its block, and the bridge follows it. */
        void demandReady() {
            scene.helper.assertTrue(ref.isLoaded(), "VS hasn't loaded raft " + ship.getId() + " yet");
            if (shipBlock == null) {
                BlockPos[] corner = {null};
                int[] found = {0};
                ref.forEachBlock(state -> state.is(block), (pos, state) -> {
                    found[0]++;
                    BlockPos c = corner[0];
                    if (c == null || pos.getX() < c.getX() || pos.getX() == c.getX() && pos.getZ() < c.getZ()) corner[0] = pos.immutable();
                });
                shipBlock = corner[0];
                count = found[0];
            }
            scene.helper.assertTrue(shipBlock != null, "raft " + ship.getId() + " has no " + block + " yet");
            scene.helper.assertTrue(ShipRedstone.followed(scene.level) > 0, "the redstone bridge follows nothing yet");
        }

        void put(BlockPos cell) {
            put(cell, new Quaterniond(ship.getTransform().getShipToWorldRotation()));
        }

        /** Moves the raft so its block's centre is at {@code cell}'s centre, turned by {@code rotation}. */
        void put(BlockPos cell, Quaterniond rotation) {
            putCentre(new Vector3d(cell.getX() + 0.5, cell.getY() + 0.5, cell.getZ() + 0.5), rotation);
        }

        /** Moves the raft so its block's centre is at {@code centre} in the world, turned by {@code rotation}. */
        void putCentre(Vector3d centre, Quaterniond rotation) {
            if (shipBlock == null) throw new IllegalStateException("the raft isn't ready");
            ShipTransform transform = ship.getTransform();
            Vector3d offset = new Vector3d(shipBlock.getX() + 0.5, shipBlock.getY() + 0.5, shipBlock.getZ() + 0.5)
                    .sub(transform.getPositionInShip());
            rotation.transform(offset);
            teleport(ship, new Vector3d(centre).sub(offset), rotation);
        }

        String where() {
            if (shipBlock == null) return "not ready";
            Vec3 centre = ref.toWorld(Vec3.atCenterOf(shipBlock));
            return "raft " + ship.getId() + "'s " + block.getName().getString() + " centre at " + centre;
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
