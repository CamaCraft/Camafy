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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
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
 * first and round again, and a restart path puts the ship back at the first node at the end and runs again.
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
