package net.camacraft.camafy.gametest.vs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipPathEvent;
import net.camacraft.camafy.compat.vs.ShipPaths;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * {@link ShipPaths} with a real Valkyrien Skies raft flown through four nodes: a loop goes on past the last node to the
 * first and round again, and a restart path puts the ship back at the first node at the end and runs again. Since
 * 0.1.138: a ship pushed off its pose (a weight off its centre, kept on past a node) settles back into it; a running
 * path goes on after the paths are written and read again as at a server's start; a restart's jump leaves an armour
 * stand standing on the raft and a player seated on it where they were.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ShipPathGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String BATCH = "camafy_vs_paths";
    private static final int TIMEOUT = 24000;

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aLoopRunsPastItsLastNodeBackToTheFirst(GameTestHelper helper) {
        Run run = Run.open(helper, 0, ShipPaths.Mode.LOOP, 8.0);
        if (run == null) return;
        helper.startSequence()
                .thenWaitUntil(run::ready)
                .thenExecute(run::go)
                .thenWaitUntil(() -> helper.assertTrue(run.events.size() >= 9, "only " + run.events + " nodes reached so far; " + run.state()))
                .thenExecute(() -> {
                    run.inOrder();
                    run.close();
                })
                .thenSucceed();
    }

    /** Nodes that wait a second, turn the ship (yaw 0, 90, 180, 270) and scale it: the loop still comes round, the closing leg too. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aLoopOfNodesThatWaitAndTurnComesRound(GameTestHelper helper) {
        Run run = Run.open(helper, 2, ShipPaths.Mode.LOOP, 8.0);
        if (run == null) return;
        run.posed = true;
        helper.startSequence()
                .thenWaitUntil(run::ready)
                .thenExecute(run::go)
                .thenWaitUntil(() -> helper.assertTrue(run.events.size() >= 9, "only " + run.events + " nodes reached so far; " + run.state()))
                .thenExecute(() -> {
                    run.inOrder();
                    run.close();
                })
                .thenSucceed();
    }

    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRestartPathPutsTheShipBackAtTheFirstNode(GameTestHelper helper) {
        Run run = Run.open(helper, 1, ShipPaths.Mode.RESTART, 8.0);
        if (run == null) return;
        long[] lastAt = {0};
        int[] jumps = {0};
        run.onNode = node -> {
            long now = run.level.getGameTime();
            if (node == 0 && run.events.size() > 1) {
                // the node after the last one: the ship was put back, so it is at the first node within a few ticks
                jumps[0]++;
                if (now - lastAt[0] > 12) helper.fail("the ship took " + (now - lastAt[0]) + " ticks to be back at the first node");
            }
            lastAt[0] = now;
        };
        helper.startSequence()
                .thenWaitUntil(run::ready)
                .thenExecute(run::go)
                .thenWaitUntil(() -> helper.assertTrue(jumps[0] >= 2, "restarted " + jumps[0] + " times so far: " + run.events + "; " + run.state()))
                .thenExecute(() -> {
                    run.inOrder();
                    run.close();
                })
                .thenSucceed();
    }

    /**
     * A weight off the raft's centre (a tenth of its own, a block and a half out) tilts it while it is on, through a node;
     * once it is off the raft settles back into the path's pose, upright, where before 0.1.138 the leg after the node
     * kept the tilt for good.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aShipPushedOffItsPoseSettlesBackIntoIt(GameTestHelper helper) {
        Run run = Run.open(helper, 3, ShipPaths.Mode.LOOP, 4.0);
        if (run == null) return;
        net.minecraft.resources.ResourceLocation key = Camafy.id("test_path_weight");
        boolean[] pushing = {false};
        double[] tilt = {0.0, Double.NaN};
        long[] node3At = {-1};
        run.onNode = node -> {
            if (node == 1 && !pushing[0] && tilt[0] == 0.0) pushing[0] = true;
            else if (node == 2 && pushing[0]) {
                // the weight stays on through node 2 and a little past it
                helper.runAfterDelay(10, () -> pushing[0] = false);
            } else if (node == 3 && !pushing[0] && tilt[0] > 0.0 && node3At[0] < 0) node3At[0] = run.level.getGameTime();
        };
        helper.onEachTick(() -> {
            if (!pushing[0]) return;
            Vec3 at = run.ref.position();
            double mass = run.ref.physicalMass();
            if (at == null || !(mass > 0.0)) return;
            net.camacraft.camafy.compat.vs.ShipForces.setContinuous(run.level, run.ship.getId(), key,
                    List.of(net.camacraft.camafy.compat.vs.PointForce.at(new Vec3(0, -0.1 * mass * 10.0, 0), at.add(1.5, 0, 0))), 2);
            tilt[0] = Math.max(tilt[0], run.tilt());
        });
        helper.startSequence()
                .thenWaitUntil(run::ready)
                .thenExecute(run::go)
                .thenWaitUntil(() -> helper.assertTrue(node3At[0] >= 0 && run.level.getGameTime() - node3At[0] >= 60,
                        "waiting for node 3 after the weight; " + run.events + "; most tilt " + tilt[0] + "; " + run.state()))
                .thenExecute(() -> {
                    tilt[1] = run.tilt();
                    ShipPaths.Path p = ShipPaths.get(run.name);
                    double baseTilt = p == null || p.base == null ? Double.NaN : tiltOf(p.base);
                    Camafy.LOGGER.info("[Camafy test] ship path weight: most tilt {} degrees with the weight on, {} degrees at node 3 + 3 s, base tilt {}",
                            tilt[0], tilt[1], baseTilt);
                    helper.assertTrue(tilt[0] > 1.0, "the weight didn't tilt the raft (" + tilt[0] + " degrees): no test");
                    helper.assertTrue(baseTilt < 0.5, "the path's base isn't upright: " + baseTilt + " degrees");
                    helper.assertTrue(tilt[1] < 1.0, "the raft kept a tilt of " + tilt[1] + " degrees after the weight came off (it had " + tilt[0] + ")");
                    run.close();
                })
                .thenSucceed();
    }

    /**
     * A running path written and read back as at a server's stop and start flies on, with no start, from where it was.
     * A batch of its own: the read-back makes every path anew, the other tests' too.
     */
    @GameTest(template = FLOOR, batch = BATCH + "_reload", timeoutTicks = TIMEOUT)
    public static void aRunningPathGoesOnAfterTheServerStarts(GameTestHelper helper) {
        Run run = Run.open(helper, 4, ShipPaths.Mode.LOOP, 8.0);
        if (run == null) return;
        int[] reloadedAt = {-1};
        helper.startSequence()
                .thenWaitUntil(run::ready)
                .thenExecute(run::go)
                .thenWaitUntil(() -> helper.assertTrue(run.events.contains(1), "node 1 not reached yet; " + run.state()))
                .thenExecute(() -> {
                    ShipPaths.Path before = ShipPaths.get(run.name);
                    ShipPaths.reloadForTests(run.level.getServer());
                    ShipPaths.Path after = ShipPaths.get(run.name);
                    helper.assertTrue(after != null && after != before, "the path wasn't read back");
                    helper.assertTrue(after.running, "the path read back isn't running");
                    helper.assertTrue(after.base != null, "the path read back has no base orientation");
                    reloadedAt[0] = run.events.size();
                })
                .thenWaitUntil(() -> helper.assertTrue(run.events.size() >= reloadedAt[0] + 3,
                        "after the reload only " + run.events + "; " + run.state()))
                .thenExecute(() -> {
                    run.inOrder();
                    run.close();
                })
                .thenSucceed();
    }

    /**
     * A restart's jump leaves a pig standing on the raft (slowed to a stand) and a player seated on it where they were: the
     * pig is carried along the legs, and at the jump it stays, as the seated player does, out of the seat, while the raft
     * goes back to the first node. The player has a connection of its own: what it is told as it leaves the seat mustn't
     * take it along with the raft either (a fake player is told nothing).
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aRestartLeavesWhoIsOnTheShipWhereTheyAre(GameTestHelper helper) {
        Run run = Run.open(helper, 5, ShipPaths.Mode.RESTART, 6.0);
        if (run == null) return;
        net.minecraft.world.entity.animal.Pig[] stand = {null};
        ServerPlayer rider = visitor(run.level, "CamafySeated");
        Vec3[] start = {null};
        Vec3[] atLast = {null, null, null}; // the stand, the rider, the ship when the last node was reached
        int[] jumpsBefore = {0};
        long[] jumpedAt = {-1};
        run.onNode = node -> {
            if (node == 3 && atLast[0] == null && stand[0] != null) {
                atLast[0] = stand[0].position();
                Vec3 seated = rider.position();
                atLast[1] = Ships.inShipyard(run.level, seated.x, seated.y, seated.z) ? run.ref.toWorld(seated) : seated;
                atLast[2] = run.ref.position();
            } else if (node == 0 && atLast[0] != null && jumpedAt[0] < 0) {
                jumpedAt[0] = run.level.getGameTime();
            }
        };
        helper.startSequence()
                .thenWaitUntil(run::ready)
                .thenExecute(() -> {
                    run.go();
                    jumpsBefore[0] = ShipPaths.jumpCounts()[0];
                    Vec3 c = run.ref.position();
                    stand[0] = net.minecraft.world.entity.EntityType.PIG.create(run.level);
                    helper.assertTrue(stand[0] != null, "no pig");
                    stand[0].moveTo(c.x, c.y + 0.6, c.z, 0.0F, 0.0F);
                    stand[0].addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 100000, 10, false, false));
                    stand[0].setPersistenceRequired();
                    run.level.addFreshEntity(stand[0]);
                    start[0] = stand[0].position();
                    // a VS seat on a corner of the raft, a player in it
                    Vec3 seatAt = c.add(1.0, 0.6, 1.0);
                    Vec3 inShip = run.ref.toShip(seatAt);
                    helper.assertTrue(inShip != null, "the raft isn't resolved");
                    org.valkyrienskies.mod.common.entity.ShipMountingEntity seat =
                            org.valkyrienskies.mod.common.ValkyrienSkiesMod.SHIP_MOUNTING_ENTITY_TYPE.create(run.level);
                    helper.assertTrue(seat != null, "no VS seat");
                    seat.moveTo(inShip.x, inShip.y, inShip.z, 0.0F, 0.0F);
                    run.level.addFreshEntity(seat);
                    rider.moveTo(seatAt.x, seatAt.y, seatAt.z, 0.0F, 0.0F);
                    helper.assertTrue(rider.startRiding(seat, true), "the player wouldn't sit in the VS seat");
                })
                .thenWaitUntil(() -> helper.assertTrue(jumpedAt[0] >= 0 && run.level.getGameTime() - jumpedAt[0] >= 4,
                        "waiting for the jump; " + run.events + "; " + run.state()))
                .thenExecute(() -> {
                    Vec3 s = stand[0].position();
                    Vec3 r = rider.position();
                    Vec3 ship = run.ref.position();
                    double carried = horizontal(atLast[0], start[0]);
                    double standMoved = horizontal(s, atLast[0]);
                    double riderMoved = horizontal(r, atLast[1]);
                    double shipMoved = horizontal(ship, atLast[2]);
                    int[] counts = ShipPaths.jumpCounts();
                    Camafy.LOGGER.info("[Camafy test] restart jump: pig carried {} blocks along the legs, moved {} at the jump; seated rider moved {} (seated {}); ship moved {}; jumps {}, released {}, unseated {}",
                            carried, standMoved, riderMoved, rider.isPassenger(), shipMoved, counts[0] - jumpsBefore[0], counts[1], counts[2]);
                    helper.assertTrue(counts[0] > jumpsBefore[0], "the path never jumped");
                    helper.assertTrue(shipMoved > 4.0, "the raft moved only " + shipMoved + " blocks at the jump");
                    helper.assertTrue(carried > 3.0, "the pig wasn't carried along the legs (" + carried + " blocks): no test");
                    helper.assertTrue(standMoved < 1.0, "the pig went " + standMoved + " blocks with the raft's jump");
                    helper.assertTrue(!rider.isPassenger(), "the player is still seated");
                    helper.assertTrue(riderMoved < 1.5, "the seated player went " + riderMoved + " blocks with the raft's jump");
                    stand[0].discard();
                    run.level.getServer().getPlayerList().remove(rider);
                    run.close();
                })
                .thenSucceed();
    }

    /** A survival player on a connection of its own that nobody answers on. */
    private static ServerPlayer visitor(ServerLevel level, String name) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection); // a live channel: Forge's login reads its pipeline
        level.getServer().getPlayerList().placeNewPlayer(connection, player);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static double horizontal(Vec3 a, Vec3 b) {
        if (a == null || b == null) return Double.NaN;
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double tiltOf(org.joml.Quaterniondc q) {
        org.joml.Vector3d up = q.transform(new org.joml.Vector3d(0, 1, 0));
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, up.y))));
    }

    /** A raft in the air, a four-node square path for it, and the nodes it reports. */
    private static final class Run {
        final GameTestHelper helper;
        final ServerLevel level;
        final ServerShip ship;
        final ShipRef ref;
        final FakePlayer watcher;
        final String name;
        final ShipPaths.Mode mode;
        final double speed;
        final List<Integer> events = new ArrayList<>();
        boolean posed;
        Consumer<Integer> onNode = n -> {};
        private final Consumer<ShipPathEvent> listener;

        private Run(GameTestHelper helper, ServerShip ship, FakePlayer watcher, String name, ShipPaths.Mode mode, double speed) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.ship = ship;
            this.ref = ShipRef.of(level, ship.getId());
            this.watcher = watcher;
            this.name = name;
            this.mode = mode;
            this.speed = speed;
            this.listener = e -> {
                if (!e.path().equals(name)) return;
                events.add(e.node());
                onNode.accept(e.node());
            };
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ShipPathEvent.class, listener);
        }

        static Run open(GameTestHelper helper, int index, ShipPaths.Mode mode, double speed) {
            if (!Ships.available()) {
                helper.succeed();
                return null;
            }
            ServerLevel level = helper.getLevel();
            int x = 3000 + 96 * index;
            int z = 3800;
            for (int cx = (x - 48) >> 4; cx <= (x + 64) >> 4; cx++) {
                for (int cz = (z - 48) >> 4; cz <= (z + 64) >> 4; cz++) level.setChunkForced(cx, cz, true);
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            FakePlayer watcher = FakePlayerFactory.get(level, new GameProfile(
                    UUID.nameUUIDFromBytes(("camafy-ship-path-" + index).getBytes(StandardCharsets.UTF_8)), "[Camafy ship path " + index + "]"));
            watcher.setPos(x + 6, y + 10.0, z + 6);
            List<ServerPlayer> players = playerList(level);
            if (!players.contains(watcher)) players.add(watcher);
            BlockPos at = new BlockPos(x, y + 12, z);
            Set<BlockPos> blocks = new LinkedHashSet<>();
            for (int dx = 0; dx < 3; dx++) {
                for (int dz = 0; dz < 3; dz++) {
                    BlockPos pos = at.offset(dx, 0, dz);
                    level.setBlock(pos, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                    blocks.add(pos.immutable());
                }
            }
            ServerShip ship = ShipAssembler.assembleToShip(level, blocks, 1.0);
            if (ship == null) {
                helper.fail("VS could not assemble the raft");
                return null;
            }
            ship.setStatic(true);
            return new Run(helper, ship, watcher, "test_path_" + mode.name().toLowerCase(Locale.ROOT) + "_" + index, mode, speed);
        }

        void ready() {
            helper.assertTrue(ref.isLoaded() && ref.position() != null && ref.rotation() != null, "VS has not loaded the raft yet");
            helper.assertTrue(ShipPaths.available(), "ship paths are not available on this runtime");
        }

        void go() {
            Vec3 p = ref.position();
            if (posed) {
                double[] scales = {1.0, 0.8, 1.0, 0.6};
                List<ShipPaths.Node> turned = new ArrayList<>();
                Vec3[] at = {p, p.add(6, 0, 0), p.add(6, 0, 6), p.add(0, 0, 6)};
                for (int i = 0; i < 4; i++) turned.add(new ShipPaths.Node(at[i].x, at[i].y, at[i].z, 90.0 * i, 0.0, 0.0, scales[i], 20));
                ShipPaths.define(level, ship.getId(), name, turned, mode, speed);
                ShipPaths.start(name);
                return;
            }
            List<ShipPaths.Node> nodes = List.of(
                    ShipPaths.Node.at(p, 0),
                    ShipPaths.Node.at(p.add(6, 0, 0), 0),
                    ShipPaths.Node.at(p.add(6, 0, 6), 0),
                    ShipPaths.Node.at(p.add(0, 0, 6), 0));
            ShipPaths.define(level, ship.getId(), name, nodes, mode, speed);
            ShipPaths.start(name);
        }

        /** How far (degrees) the raft's up leans from the world's. */
        double tilt() {
            org.joml.Quaterniond q = ref.rotation();
            return q == null ? Double.NaN : tiltOf(q);
        }

        /** Where the ship is and what its path says, for a failure. */
        String state() {
            ShipPaths.Path p = ShipPaths.get(name);
            Vec3 at = ref.position();
            return "ship at " + at + " loaded " + ref.isLoaded() + " static " + ref.isStatic() + " scale " + ref.scale() + " rot " + ref.rotation() + " flying " + ShipPaths.isFlying(ship.getId())
                    + (p == null ? " no path" : " path index " + p.index + " running " + p.running + " " + p.legState() + " pauseLeft " + p.pauseLeft + " from " + p.nodes);
        }

        /** The nodes were reached in order, 0 1 2 3 0 1 2 3 and so on. */
        void inOrder() {
            for (int i = 1; i < events.size(); i++) {
                if (events.get(i) != (events.get(i - 1) + 1) % 4) helper.fail("nodes reached out of order: " + events);
            }
        }

        void close() {
            ShipPaths.remove(name);
            MinecraftForge.EVENT_BUS.unregister(listener);
            playerList(level).remove(watcher);
        }
    }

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
