package net.camacraft.camafy.gametest.chat;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.chat.ChatChannel;
import net.camacraft.camafy.chat.ChatRoute;
import net.camacraft.camafy.chat.ChatRouter;
import net.camacraft.camafy.chat.ChatRequest;
import net.camacraft.camafy.chat.LocalChat;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.team.Team;
import net.camacraft.camafy.team.TeamKind;
import net.camacraft.camafy.team.TeamProvider;
import net.camacraft.camafy.team.Teams;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.api.ships.properties.ChunkClaim;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Camafy 0.1.65's team API and local chat's recipient choice, with fake players at set places: {@link Teams} combining
 * providers by priority (a mask hides lower ones from {@code of} only), talk and shout by distance in the world and per
 * dimension, faction and team channels anywhere, a match's spectators among themselves, a router taking a message over
 * and keeping a listener away, the prefixes, and a player on a Valkyrien Skies raft counted where the raft is. Every
 * test registers its own providers and routers and removes them, in its own batch (they're global).
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ChatGameTests {
    private static final String FLOOR = "weather_floor";
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private static FakePlayer fake(ServerLevel level, String name, double x, double y, double z) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(
                UUID.nameUUIDFromBytes(("camafy-chat-" + name).getBytes(StandardCharsets.UTF_8)), "chat_" + name));
        p.setPos(x, y, z);
        return p;
    }

    /** A provider from a table: player name -> team, and who masks. */
    private static TeamProvider table(Map<String, Team> teams, Set<String> masked, Function<Team, Collection<ServerPlayer>> members) {
        return new TeamProvider() {
            @Override
            public @Nullable Team teamOf(ServerPlayer player) {
                return teams.get(player.getGameProfile().getName());
            }

            @Override
            public Collection<ServerPlayer> onlineMembers(MinecraftServer server, Team team) {
                return members.apply(team);
            }

            @Override
            public boolean masks(ServerPlayer player) {
                return masked.contains(player.getGameProfile().getName());
            }
        };
    }

    private static Team team(String provider, String id, TeamKind kind) {
        return new Team(new ResourceLocation(Camafy.MODID, provider), id, kind, Component.literal(id), 0x55FF55);
    }

    private static Set<String> names(Collection<ServerPlayer> players) {
        Set<String> out = new LinkedHashSet<>();
        for (ServerPlayer p : players) out.add(p.getGameProfile().getName());
        return out;
    }

    private static void expect(GameTestHelper helper, String what, Set<String> got, String... want) {
        Set<String> w = new LinkedHashSet<>(List.of(want));
        if (!got.equals(w)) helper.fail(what + ": got " + got + ", want " + w);
    }

    // ---- Teams ------------------------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_chat_teams")
    public static void teamsCombineByPriorityAndAMaskHidesLowerOnes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer a = fake(level, "a", 0, 100, 0), b = fake(level, "b", 0, 100, 0), c = fake(level, "c", 0, 100, 0);
        Team match = team("test_match", "g/red", TeamKind.MATCH_TEAM);
        Team faction = team("test_faction", "faction/x", TeamKind.FACTION);
        ResourceLocation mId = new ResourceLocation(Camafy.MODID, "test_match"), fId = new ResourceLocation(Camafy.MODID, "test_faction");
        ResourceLocation broken = new ResourceLocation(Camafy.MODID, "test_broken");
        Map<String, Team> matchTable = new HashMap<>(Map.of("chat_a", match));
        Map<String, Team> factionTable = new HashMap<>(Map.of("chat_a", faction, "chat_b", faction, "chat_c", faction));
        try {
            Teams.register(fId, Teams.PRIORITY_FACTION, table(factionTable, Set.of(), t -> List.of(a, b, c)));
            Teams.register(mId, Teams.PRIORITY_MATCH, table(matchTable, Set.of("chat_b"), t -> List.of(a)));
            Teams.register(broken, 1000, new TeamProvider() {
                @Override
                public Team teamOf(ServerPlayer player) {
                    throw new IllegalStateException("a broken provider (expected in this test)");
                }

                @Override
                public Collection<ServerPlayer> onlineMembers(MinecraftServer server, Team team) {
                    return List.of();
                }
            });
            if (!match.equals(Teams.of(a))) helper.fail("a's team should be the match's, got " + Teams.of(a));
            if (Teams.of(b) != null) helper.fail("b is masked by the match (FFA): no team, got " + Teams.of(b));
            if (!Teams.masked(b) || Teams.masked(a) || Teams.masked(c)) helper.fail("masked: a " + Teams.masked(a) + " b " + Teams.masked(b) + " c " + Teams.masked(c));
            if (!faction.equals(Teams.of(b, TeamKind.FACTION))) helper.fail("b's faction still listed by kind");
            if (!faction.equals(Teams.of(c))) helper.fail("c's team should be the faction, got " + Teams.of(c));
            if (!List.of(match, faction).equals(Teams.all(a))) helper.fail("a's teams in order: " + Teams.all(a));
            if (Teams.sameTeam(a, c)) helper.fail("a (match) and c (faction) aren't on the same team now");
            if (!names(Teams.onlineMembers(level.getServer(), faction)).equals(Set.of("chat_a", "chat_b", "chat_c"))) helper.fail("faction members");
            Teams.unregister(mId);
            if (!faction.equals(Teams.of(a))) helper.fail("with the match gone a's team is the faction, got " + Teams.of(a));
            int[] calls = {0};
            Teams.listen(p -> {
                if (p == a) calls[0]++;
            });
            Teams.changed(a);
            if (calls[0] != 1) helper.fail("a change listener was called " + calls[0] + " times");
        } finally {
            Teams.unregister(mId);
            Teams.unregister(fId);
            Teams.unregister(broken);
        }
        helper.succeed();
    }

    // ---- prefixes ---------------------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_chat_prefix")
    public static void prefixesPickOneMessagesChannel(GameTestHelper helper) {
        Object[][] cases = {
                {"!hello all", ChatChannel.SHOUT, "hello all"},
                {"! spaced", ChatChannel.SHOUT, "spaced"},
                {"#to the faction", ChatChannel.FACTION, "to the faction"},
                {"@team", ChatChannel.TEAM, "team"},
                {".here only", ChatChannel.TALK, "here only"},
                {"!!!", null, "!!!"},
                {"...what", null, "...what"},
                {"!", null, "!"},
                {"plain", null, "plain"},
                {"xaero-waypoint:Base:B:1:2:3:6:false:0:Internal-overworld-waypoints", null, "xaero-waypoint:Base:B:1:2:3:6:false:0:Internal-overworld-waypoints"},
        };
        for (Object[] c : cases) {
            LocalChat.Parsed p = LocalChat.parse((String) c[0]);
            if (p.channel() != c[1] || !p.text().equals(c[2])) helper.fail("'" + c[0] + "' parsed as " + p);
        }
        helper.succeed();
    }

    // ---- talk and shout by distance ----------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_chat_range")
    public static void talkAndShoutReachByDistanceInOneWorld(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LocalChat.resetCooldowns();
        double x = 9000, y = 100, z = 9000;
        FakePlayer sender = fake(level, "sender", x, y, z);
        List<ServerPlayer> all = new ArrayList<>();
        all.add(sender);
        for (int d : new int[]{10, 63, 65, 150, 191, 193, 5000}) all.add(fake(level, "at" + d, x + d, y, z));
        all.add(fake(level, "up63", x, y + 63, z)); // straight up counts as well
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        if (nether != null) all.add(fake(nether, "nether", x, y, z)); // the same coordinates in another world: never
        expect(helper, "talk", names(LocalChat.select(sender, ChatChannel.TALK, false, all).recipients()),
                "chat_sender", "chat_at10", "chat_at63", "chat_up63");
        LocalChat.Selection shout = LocalChat.select(sender, ChatChannel.SHOUT, true, all);
        expect(helper, "shout", names(shout.recipients()), "chat_sender", "chat_at10", "chat_at63", "chat_at65", "chat_at150",
                "chat_at191", "chat_up63");
        if (shout.tag() == null || !shout.tag().getString().equals("[Shout]")) helper.fail("shout tag " + shout.tag());
        helper.succeed();
    }

    // ---- faction, team, spectators, routers -------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_chat_teams_channels")
    public static void factionTeamAndSpectatorChannels(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        double x = 12000, y = 100, z = 9000;
        FakePlayer a = fake(level, "fa", x, y, z), far = fake(level, "ffar", x + 5000, y, z), near = fake(level, "fnear", x + 5, y, z);
        FakePlayer dead = fake(level, "fdead", x + 3, y, z), spec = fake(level, "fspec", x + 4000, y, z);
        List<ServerPlayer> all = List.of(a, far, near, dead, spec);
        Team faction = team("test_faction2", "faction/y", TeamKind.FACTION);
        Team red = team("test_match2", "g/red", TeamKind.MATCH_TEAM);
        Team spectators = team("test_match2", "g/spectators", TeamKind.MATCH_SPECTATORS);
        ResourceLocation fId = new ResourceLocation(Camafy.MODID, "test_faction2"), mId = new ResourceLocation(Camafy.MODID, "test_match2");
        ResourceLocation rId = new ResourceLocation(Camafy.MODID, "test_router");
        try {
            Teams.register(fId, Teams.PRIORITY_FACTION, table(Map.of("chat_fa", faction, "chat_ffar", faction), Set.of(),
                    t -> List.of(a, far)));
            LocalChat.Selection f = LocalChat.select(a, ChatChannel.FACTION, true, all);
            expect(helper, "faction", names(f.recipients()), "chat_fa", "chat_ffar");
            LocalChat.Selection noTeam = LocalChat.select(a, ChatChannel.TEAM, true, all);
            if (noTeam.refusal() == null || !noTeam.recipients().isEmpty()) helper.fail("team chat with no team must be refused, not sent");
            LocalChat.Selection noFaction = LocalChat.select(near, ChatChannel.FACTION, false, all);
            if (noFaction.refusal() == null || !noFaction.resetToTalk()) helper.fail("a picked faction channel with no faction: refused and back to talk");

            Teams.register(mId, Teams.PRIORITY_MATCH, table(Map.of("chat_fa", red, "chat_near_unused", red, "chat_fdead", spectators,
                    "chat_fspec", spectators), Set.of(), t -> t.equals(red) ? List.of(a, dead) : List.of(dead, spec)));
            expect(helper, "match team", names(LocalChat.select(a, ChatChannel.TEAM, true, all).recipients()), "chat_fa", "chat_fdead");
            // an eliminated player talks only to the spectators, whatever channel they ask for
            LocalChat.Selection fromDead = LocalChat.select(dead, ChatChannel.TALK, false, all);
            if (fromDead.channel() != ChatChannel.SPECTATORS) helper.fail("the dead's channel " + fromDead.channel());
            expect(helper, "the dead talk", names(fromDead.recipients()), "chat_fdead", "chat_fspec");
            expect(helper, "the dead shout", names(LocalChat.select(dead, ChatChannel.SHOUT, true, all).recipients()), "chat_fdead", "chat_fspec");
            // and hear the living nearby
            expect(helper, "the living talk", names(LocalChat.select(a, ChatChannel.TALK, false, all).recipients()),
                    "chat_fa", "chat_fnear", "chat_fdead");

            // a router keeps "near" from hearing a's talk (an isolated match)
            LocalChat.registerRouter(rId, 0, new ChatRouter() {
                @Override
                public @Nullable ChatRoute route(ChatRequest request) {
                    return null;
                }

                @Override
                public boolean mayHear(ServerPlayer sender, ServerPlayer listener) {
                    return listener != near;
                }
            });
            expect(helper, "talk past the router", names(LocalChat.select(a, ChatChannel.TALK, false, all).recipients()),
                    "chat_fa", "chat_fdead");
        } finally {
            Teams.unregister(fId);
            Teams.unregister(mId);
            LocalChat.unregisterRouter(rId);
        }
        helper.succeed();
    }

    // ---- a failure on the way drops the message ----------------------------------------------------------------------

    /**
     * 0.1.143: a message Camafy's routing fails on (here: a router's route whose recipient list throws as it is read) is
     * dropped and the sender told, never handed back to vanilla's broadcast to everyone: {@code onPlayerChat} answers
     * true (vanilla sends nothing), nothing is recorded as delivered, and the failure is recorded as refused.
     */
    @GameTest(template = FLOOR, batch = "camafy_chat_failure")
    public static void aFailureOnTheWayDropsTheMessage(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        if (!LocalChat.routingActive()) {
            LOGGER.info("[camafy test] chat routing is off in this run: nothing to drop");
            helper.succeed();
            return;
        }
        FakePlayer sender = fake(level, "fails", 15000, 100, 9000);
        ResourceLocation rId = new ResourceLocation(Camafy.MODID, "test_failing_router");
        String text = "leak-check-" + System.nanoTime();
        try {
            LocalChat.registerRouter(rId, 1000, request -> ChatRoute.to(new java.util.AbstractList<>() {
                @Override
                public ServerPlayer get(int index) {
                    throw new IllegalStateException("a broken route");
                }

                @Override
                public int size() {
                    return 1;
                }
            }, null, "broken"));
            net.minecraft.network.chat.PlayerChatMessage message = net.minecraft.network.chat.PlayerChatMessage.system(text);
            boolean handled = LocalChat.onPlayerChat(level.getServer().getPlayerList(), message, sender,
                    net.minecraft.network.chat.ChatType.bind(net.minecraft.network.chat.ChatType.CHAT, sender));
            if (!handled) helper.fail("a failed message was handed back to vanilla's broadcast (everyone would read it)");
            for (LocalChat.Delivered d : LocalChat.recent()) {
                if (!d.text().equals(text)) continue;
                if (d.kind().equals("chat") || !d.recipients().isEmpty()) helper.fail("the failed message was delivered: " + d);
            }
        } finally {
            LocalChat.unregisterRouter(rId);
        }
        helper.succeed();
    }

    // ---- a player on a ship -----------------------------------------------------------------------------------------

    /**
     * A player standing at shipyard coordinates on a static raft (as VS has a seated player) counts where the raft is in
     * the world: a listener 20 blocks from the raft hears them talk (28 million blocks from the shipyard position), one
     * 200 blocks from the raft doesn't, and the raft's player hears the near one back.
     */
    @GameTest(template = FLOOR, batch = "camafy_chat_ship", timeoutTicks = 600)
    public static void aPlayerOnAShipIsHeardWhereTheShipIs(GameTestHelper helper) {
        if (!Ships.available()) {
            LOGGER.warn("[camafy chat test] no Valkyrien Skies on this runtime: no ship to stand on");
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        int x = 15000, y = 120, z = 9000;
        for (int cx = (x - 32) >> 4; cx <= (x + 64) >> 4; cx++) {
            for (int cz = (z - 32) >> 4; cz <= (z + 32) >> 4; cz++) level.setChunkForced(cx, cz, true);
        }
        Set<BlockPos> blocks = new LinkedHashSet<>();
        for (int dx = 0; dx < 3; dx++) {
            for (int dz = 0; dz < 3; dz++) {
                BlockPos pos = new BlockPos(x + dx, y, z + dz);
                level.setBlock(pos, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                blocks.add(pos);
            }
        }
        ServerShip ship = ShipAssembler.assembleToShip(level, blocks, 1.0);
        if (ship == null) {
            helper.fail("VS couldn't assemble the raft");
            return;
        }
        ship.setStatic(true);
        ChunkClaim claim = ship.getChunkClaim();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) level.setChunkForced(claim.getXMiddle() + dx, claim.getZMiddle() + dz, true);
        }
        ShipRef ref = ShipRef.of(level, ship.getId());
        helper.succeedWhen(() -> {
            helper.assertTrue(ref != null && ref.isLoaded(), "VS hasn't loaded the raft yet");
            BlockPos[] corner = {null};
            ref.forEachBlock(s -> s.is(Blocks.OAK_PLANKS), (pos, s) -> {
                if (corner[0] == null) corner[0] = pos.immutable();
            });
            helper.assertTrue(corner[0] != null, "the raft has no planks yet");
            Vec3 shipyard = new Vec3(corner[0].getX() + 0.5, corner[0].getY() + 1.0, corner[0].getZ() + 0.5);
            Vec3 world = ref.toWorld(shipyard);
            helper.assertTrue(world != null && world.distanceTo(new Vec3(x + 0.5, y + 1, z + 0.5)) < 4, "the raft isn't where it was built: " + world);
            // at shipyard coordinates, as a player on a Create seat on the raft is: VS moves a player set there through
            // setPos/setPosRaw back to the world (and its own helm seat places its rider in the world), so the position
            // field is written directly
            FakePlayer onShip = fake(level, "onship", world.x, world.y, world.z);
            try {
                ObfuscationReflectionHelper.findField(Entity.class, "f_19825_").set(onShip, shipyard);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            FakePlayer byRaft = fake(level, "byraft", world.x + 20, world.y, world.z);
            FakePlayer farOff = fake(level, "faroff", world.x + 200, world.y, world.z);
            helper.assertTrue(Ships.inShipyard(level, onShip.getX(), onShip.getY(), onShip.getZ()),
                    "the player isn't at shipyard coordinates: " + onShip.position());
            Set<String> got = names(LocalChat.select(onShip, ChatChannel.TALK, false, List.of(onShip, byRaft, farOff)).recipients());
            if (!got.equals(Set.of("chat_onship", "chat_byraft"))) helper.fail("talk from the raft reached " + got);
            Set<String> back = names(LocalChat.select(byRaft, ChatChannel.TALK, false, List.of(onShip, byRaft, farOff)).recipients());
            if (!back.equals(Set.of("chat_onship", "chat_byraft"))) helper.fail("talk to the raft reached " + back);
        });
    }
}
