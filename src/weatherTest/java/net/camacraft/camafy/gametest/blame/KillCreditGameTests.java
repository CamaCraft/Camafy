package net.camacraft.camafy.gametest.blame;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.combat.blame.KillCredit;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.minigame.MatchPolicy;
import net.camacraft.camafy.protection.LoginProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/**
 * Kill credit ({@link KillCredit}, patch {@code kill_credit}): a hazard a survival player makes kills, and the kill is
 * theirs, with the hazard's death message. The culprits are survival server players placed as a joining player is
 * (the game's mock players are creative, and creative players take no hazard damage), their login protection ended at
 * once (it lasts until a player is in control, which a mock player never reports); a mock player isn't ticked by a
 * connection, so a player victim is moved on by {@code doTick} each tick. Mobs are victims with {@code victims: all}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class KillCreditGameTests {
    private static final String FLOOR = "weather_floor"; // its stone is at relative y 1 in the helper's coordinates
    /** A joining player can't be hurt for 60 ticks. */
    private static final int AFTER_JOIN = 65;

    static ServerPlayer survivor(GameTestHelper h, String name, BlockPos rel, float pitch) {
        ServerLevel level = h.getLevel();
        ServerPlayer p = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name)) {
            @Override
            public boolean isSpectator() {
                return false;
            }

            @Override
            public boolean isCreative() {
                return false;
            }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection); // a live channel: Forge's login reads its pipeline
        level.getServer().getPlayerList().placeNewPlayer(connection, p);
        p.setGameMode(GameType.SURVIVAL);
        Vec3 at = h.absoluteVec(Vec3.atBottomCenterOf(rel));
        p.teleportTo(level, at.x, at.y, at.z, 0f, pitch);
        // Camafy's login protection (0.1.129) keeps a joining player from harm until they are in control, which a mock
        // player never reports: a victim that never acts would stand in the lava unhurt until the test times out
        LoginProtection.end(p, "the test");
        return p;
    }

    /** The decision trace on, and everything this test changed put back two ticks before its timeout, pass or fail. */
    static void start(GameTestHelper h, int timeout, Runnable restore) {
        System.setProperty("camafy.killCreditTrace", "true");
        h.runAtTickTime(timeout - 2, restore);
    }

    static void leave(ServerPlayer... players) {
        for (ServerPlayer p : players) {
            if (p.getServer() != null && p.getServer().getPlayerList().getPlayer(p.getUUID()) == p) p.getServer().getPlayerList().remove(p);
        }
    }

    /** A pig on one heart that stays put (no AI: it neither walks nor falls). */
    static Pig pig(GameTestHelper h, BlockPos rel) {
        Pig pig = h.spawn(EntityType.PIG, rel);
        pig.setNoAi(true);
        pig.setHealth(1f);
        return pig;
    }

    /** A pig on one heart that moves and falls, penned by glass on its four sides at {@code rel}. */
    static Pig pennedPig(GameTestHelper h, BlockPos rel, Direction open) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (d != open) h.setBlock(rel.relative(d), Blocks.GLASS);
        }
        Pig pig = h.spawn(EntityType.PIG, rel);
        pig.setHealth(1f);
        return pig;
    }

    /** {@code player} empties a lava bucket the way a click does, looking where it looks. */
    static void pourLava(ServerPlayer player) {
        ItemStack bucket = new ItemStack(Items.LAVA_BUCKET);
        player.setItemInHand(InteractionHand.MAIN_HAND, bucket);
        player.gameMode.useItem(player, player.serverLevel(), bucket, InteractionHand.MAIN_HAND);
    }

    /** {@code player} places {@code item} against {@code against}'s {@code face}, as a click on that face does. */
    static void place(GameTestHelper h, ServerPlayer player, ItemStack item, BlockPos against, Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        BlockPos abs = h.absolutePos(against);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(abs).relative(face, 0.5), face, abs, false);
        item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }

    static boolean credited(Entity victim, Entity culprit, String message) {
        KillCredit.Credit c = KillCredit.lastCredited();
        return c != null && c.victim().equals(victim.getUUID()) && c.culprit().equals(culprit.getUUID()) && c.message().equals(message);
    }

    static boolean creditedTo(Entity victim) {
        KillCredit.Credit c = KillCredit.lastCredited();
        return c != null && c.victim().equals(victim.getUUID());
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_player_lava", timeoutTicks = 300)
    public static void aPlayersLavaKillsAPlayerAndTheKillIsTheirs(GameTestHelper h) {
        if (!KillCredit.active()) {
            h.fail("kill credit isn't on (patch kill_credit)");
            return;
        }
        boolean pvp = h.getLevel().getServer().isPvpAllowed();
        h.getLevel().getServer().setPvpAllowed(true); // a kill PvP would refuse is refused credit too
        ServerPlayer victim = survivor(h, "Victim", new BlockPos(1, 2, 1), 0f);
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(1, 4, 1), 90f);
        victim.setHealth(1f);
        start(h, 300, () -> {
            leave(victim, trapper);
            h.getLevel().getServer().setPvpAllowed(pvp);
        });
        h.onEachTick(() -> {
            if (victim.isAlive()) victim.doTick();
        });
        h.runAtTickTime(AFTER_JOIN, () -> pourLava(trapper));
        h.succeedWhen(() -> {
            if (victim.isAlive()) h.fail("the victim is still alive");
            if (!credited(victim, trapper, "lava")) h.fail("not credited: " + KillCredit.lastCredited());
            String text = KillCredit.lastCredited().text();
            if (!text.equals("Victim was burned to a crisp by lava placed by Trapper")) h.fail("death message: " + text);
            int kills = trapper.getStats().getValue(Stats.CUSTOM.get(Stats.PLAYER_KILLS));
            if (kills != 1) h.fail("the trapper's player kills: " + kills);
            h.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
            leave(victim, trapper);
            h.getLevel().getServer().setPvpAllowed(pvp);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_mob_default", timeoutTicks = 300)
    public static void aMobKilledByAPlayersLavaIsNotCreditedByDefault(GameTestHelper h) {
        KillCredit.setAllVictims(false);
        Pig pig = pig(h, new BlockPos(1, 2, 1));
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(1, 4, 1), 90f);
        start(h, 300, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(5, () -> pourLava(trapper));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (creditedTo(pig)) h.fail("a mob was credited with victims: players");
            if (pig.getKillCredit() != null) h.fail("the pig's kill credit: " + pig.getKillCredit());
            h.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_anvil", timeoutTicks = 300)
    public static void aDroppedAnvilKillIsTheDroppers(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        Pig pig = pig(h, new BlockPos(1, 2, 1));
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(2, 2, 2), 0f);
        h.setBlock(new BlockPos(1, 5, 2), Blocks.STONE);
        start(h, 300, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(5, () -> place(h, trapper, new ItemStack(Items.ANVIL), new BlockPos(1, 5, 2), Direction.NORTH));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (!credited(pig, trapper, "falling_anvil")) h.fail("not credited: " + KillCredit.lastCredited());
            String text = KillCredit.lastCredited().text();
            if (!text.equals("Pig was squashed by a falling anvil dropped by Trapper")) h.fail("death message: " + text);
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_stalactite", timeoutTicks = 300)
    public static void aStalactiteDroppedByBreakingItsCeilingIsTheBreakers(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        Pig pig = pig(h, new BlockPos(1, 2, 1));
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(2, 2, 2), 0f);
        h.setBlock(new BlockPos(1, 7, 1), Blocks.STONE);
        BlockState tip = Blocks.POINTED_DRIPSTONE.defaultBlockState()
                .setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN)
                .setValue(PointedDripstoneBlock.THICKNESS, DripstoneThickness.TIP);
        h.setBlock(new BlockPos(1, 6, 1), tip);
        start(h, 300, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(5, () -> trapper.gameMode.destroyBlock(h.absolutePos(new BlockPos(1, 7, 1))));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (!credited(pig, trapper, "falling_stalactite")) h.fail("not credited: " + KillCredit.lastCredited());
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_undermined", timeoutTicks = 300)
    public static void breakingTheBlockUnderSomeoneCreditsTheirFall(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        h.setBlock(new BlockPos(1, 8, 1), Blocks.STONE);
        Pig pig = pennedPig(h, new BlockPos(1, 9, 1), null);
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(3, 9, 3), 0f);
        start(h, 300, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(30, () -> trapper.gameMode.destroyBlock(h.absolutePos(new BlockPos(1, 8, 1))));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (!credited(pig, trapper, "undermined_fall")) h.fail("not credited: " + KillCredit.lastCredited());
            String text = KillCredit.lastCredited().text();
            if (!text.equals("Pig fell to their death after Trapper broke the ground beneath them")) h.fail("death message: " + text);
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_tnt", timeoutTicks = 300)
    public static void tntAPlayerPlacedIsTheirsWhenRedstoneSetsItOff(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        Pig pig = pig(h, new BlockPos(1, 2, 1));
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(1, 2, -8), 0f); // out of the blast
        start(h, 300, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(5, () -> place(h, trapper, new ItemStack(Items.TNT), new BlockPos(1, 1, 2), Direction.UP));
        h.runAtTickTime(8, () -> h.setBlock(new BlockPos(1, 2, 3), Blocks.REDSTONE_BLOCK));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (!credited(pig, trapper, "tnt")) h.fail("not credited: " + KillCredit.lastCredited());
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_cactus", timeoutTicks = 300)
    public static void aCactusTrapIsItsPlanters(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        h.setBlock(new BlockPos(1, 0, 2), Blocks.STONE); // the floor has air under it: the sand would fall
        h.setBlock(new BlockPos(1, 1, 2), Blocks.SAND);
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(3, 2, -2), 0f);
        java.util.concurrent.atomic.AtomicReference<Pig> held = new java.util.concurrent.atomic.AtomicReference<>();
        start(h, 300, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        // the cactus first (a pig standing in its place would stop the placing), then the pig in a pen the cactus closes
        h.runAtTickTime(3, () -> place(h, trapper, new ItemStack(Items.CACTUS), new BlockPos(1, 1, 2), Direction.UP));
        h.runAtTickTime(5, () -> held.set(pennedPig(h, new BlockPos(1, 2, 1), Direction.SOUTH)));
        h.onEachTick(() -> {
            Pig pig = held.get();
            if (pig != null && pig.isAlive()) pig.setDeltaMovement(0, pig.getDeltaMovement().y, 0.15); // walks into the spines
        });
        h.succeedWhen(() -> {
            Pig pig = held.get();
            if (!h.getLevel().getBlockState(h.absolutePos(new BlockPos(1, 2, 2))).is(Blocks.CACTUS)) h.fail("the cactus wasn't placed");
            if (pig == null || pig.isAlive()) h.fail("the pig is still alive");
            if (!credited(pig, trapper, "cactus")) h.fail("not credited: " + KillCredit.lastCredited());
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_window", timeoutTicks = 200)
    public static void aBlameRunsOutAfterItsWindow(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        Pig pig = pig(h, new BlockPos(1, 2, 1));
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(2, 2, 2), 0f);
        start(h, 200, () -> {
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(2, () -> KillCredit.blame(h.getLevel(), h.absolutePos(new BlockPos(1, 2, 1)), trapper, KillCredit.LAVA, 5));
        h.runAtTickTime(30, () -> h.setBlock(new BlockPos(1, 2, 1), Blocks.LAVA));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (creditedTo(pig)) h.fail("credited after the window: " + KillCredit.lastCredited());
            h.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_policy", timeoutTicks = 300)
    public static void aKillTheCulpritCouldNotMakeByHandIsNotCredited(GameTestHelper h) {
        KillCredit.setAllVictims(true);
        ResourceLocation id = new ResourceLocation(Camafy.MODID, "test_no_harm");
        Pig pig = pig(h, new BlockPos(1, 2, 1));
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(1, 4, 1), 90f);
        MatchPolicies.register(id, new MatchPolicy() {
            @Override
            public boolean canHarm(Entity attacker, Entity victim) {
                return attacker != trapper;
            }
        });
        start(h, 300, () -> {
            MatchPolicies.unregister(id);
            leave(trapper);
            KillCredit.setAllVictims(false);
        });
        h.runAtTickTime(5, () -> pourLava(trapper));
        h.succeedWhen(() -> {
            if (pig.isAlive()) h.fail("the pig is still alive");
            if (creditedTo(pig)) h.fail("credited though the match refuses the hit: " + KillCredit.lastCredited());
            MatchPolicies.unregister(id);
            h.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
            KillCredit.setAllVictims(false);
            leave(trapper);
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_blame_self", timeoutTicks = 300)
    public static void aPlayerKilledByTheirOwnLavaIsNotCredited(GameTestHelper h) {
        ServerPlayer trapper = survivor(h, "Trapper", new BlockPos(1, 2, 1), 90f);
        trapper.setHealth(1f);
        start(h, 300, () -> leave(trapper));
        h.onEachTick(() -> {
            if (trapper.isAlive()) trapper.doTick();
        });
        h.runAtTickTime(AFTER_JOIN, () -> pourLava(trapper));
        h.succeedWhen(() -> {
            if (trapper.isAlive()) h.fail("the trapper is still alive");
            if (creditedTo(trapper)) h.fail("a self-kill was credited: " + KillCredit.lastCredited());
            if (trapper.getStats().getValue(Stats.CUSTOM.get(Stats.PLAYER_KILLS)) != 0) h.fail("the trapper got a player kill");
            h.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
            leave(trapper);
        });
    }
}
