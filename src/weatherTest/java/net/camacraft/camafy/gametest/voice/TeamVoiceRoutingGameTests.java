package net.camacraft.camafy.gametest.voice;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.voicechat.TeamVoice;
import net.camacraft.camafy.compat.voicechat.VoiceRouting;
import net.camacraft.camafy.compat.voicechat.VoiceRouting.Decision;
import net.camacraft.camafy.compat.voicechat.VoiceRouting.How;
import net.camacraft.camafy.compat.voicechat.VoiceRouting.Member;
import net.camacraft.camafy.compat.voicechat.VoiceRouting.Outcome;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.team.Team;
import net.camacraft.camafy.team.TeamKind;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Team voice's routing ({@code compat.voicechat.VoiceRouting}) with players at set places, as the owner decided it
 * (COMMS_PLAN.md, 2026-10-30): a faction is heard within 128 blocks (127 in, 129 out, another dimension out, nobody
 * else near the speaker), a match team anywhere (100,000 blocks off and in the Nether), proximity voice is left to Simple
 * Voice Chat, eliminated players are heard only by each other (positional at Simple Voice Chat's talk and whisper
 * distances, and by every eliminated player on the team key) while the living stay Simple Voice Chat's, team voice
 * with no team or nobody in reach reaches nobody, and a player standing on a Valkyrien Skies ship (at shipyard
 * coordinates near x -28,000,000) counts where the ship is. Simple Voice Chat isn't on the dev runtime: the plugin that
 * applies these decisions is covered by the harness scenario {@code voice_team}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class TeamVoiceRoutingGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String OVER = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final VoiceRouting.Settings SETTINGS = new VoiceRouting.Settings(128, 48, 24, true);
    private static final ResourceLocation PROVIDER = new ResourceLocation(Camafy.MODID, "voice_test");

    private static int next;

    private static Member at(String dim, double x, double y, double z, String team, TeamKind kind) {
        return new Member(new UUID(0x7EA0, next++), dim, x, y, z, team == null ? null : PROVIDER + "#" + team, kind);
    }

    private static void expect(GameTestHelper helper, Decision d, Outcome outcome, How how, List<Member> heard, String what) {
        if (d.outcome() != outcome) helper.fail(what + ": " + d.outcome() + " (" + d.reason() + "), expected " + outcome);
        if (outcome != Outcome.ROUTE) return;
        if (d.how() != how) helper.fail(what + ": sent " + d.how() + ", expected " + how);
        Set<UUID> want = new LinkedHashSet<>();
        for (Member m : heard) want.add(m.id());
        if (!want.equals(new LinkedHashSet<>(d.receivers()))) {
            helper.fail(what + ": heard by " + d.receivers().size() + " (" + d.receivers() + "), expected " + want.size() + " (" + want + ")");
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_voice")
    public static void aFactionIsHeardWithin128BlocksAndNobodyElse(GameTestHelper helper) {
        Member speaker = at(OVER, 0, 64, 0, "f1", TeamKind.FACTION);
        Member at127 = at(OVER, 127, 64, 0, "f1", TeamKind.FACTION);
        Member at129 = at(OVER, 0, 64, -129, "f1", TeamKind.FACTION);
        Member up = at(OVER, 100, 140, 0, "f1", TeamKind.FACTION); // 125.6 blocks, partly straight up
        Member diagonal = at(OVER, 90, 64, 90.5, "f1", TeamKind.FACTION); // 127.6 in, 90/90.5: just inside
        Member nether = at(NETHER, 10, 64, 0, "f1", TeamKind.FACTION);
        Member stranger = at(OVER, 2, 64, 0, null, null);
        Member otherFaction = at(OVER, 0, 64, 3, "f2", TeamKind.FACTION);
        List<Member> all = List.of(speaker, at127, at129, up, diagonal, nether, stranger, otherFaction);
        expect(helper, VoiceRouting.route(speaker, true, false, all, SETTINGS), Outcome.ROUTE, How.STATIC,
                List.of(at127, up, diagonal), "faction team voice");
        // whispering changes nothing for team voice
        expect(helper, VoiceRouting.route(speaker, true, true, all, SETTINGS), Outcome.ROUTE, How.STATIC,
                List.of(at127, up, diagonal), "faction team voice, whispered");
        // a faction range set to 200 takes the one at 129 in, never the Nether
        expect(helper, VoiceRouting.route(speaker, true, false, all, new VoiceRouting.Settings(200, 48, 24, true)), Outcome.ROUTE, How.STATIC,
                List.of(at127, at129, up, diagonal), "faction team voice at 200");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_voice")
    public static void proximityStaysSimpleVoiceChatsAndTeamVoiceWithoutATeamReachesNobody(GameTestHelper helper) {
        Member speaker = at(OVER, 0, 64, 0, "f1", TeamKind.FACTION);
        Member mate = at(OVER, 5, 64, 0, "f1", TeamKind.FACTION);
        Member stranger = at(OVER, 3, 64, 0, null, null);
        Member loner = at(OVER, 4, 64, 0, null, null);
        Member far = at(OVER, 500, 64, 0, "f3", TeamKind.FACTION);
        List<Member> all = List.of(speaker, mate, stranger, loner, far);
        expect(helper, VoiceRouting.route(speaker, false, false, all, SETTINGS), Outcome.SVC, How.STATIC, List.of(), "proximity");
        expect(helper, VoiceRouting.route(speaker, false, true, all, SETTINGS), Outcome.SVC, How.STATIC, List.of(), "whisper");
        expect(helper, VoiceRouting.route(loner, true, false, all, SETTINGS), Outcome.DROP, How.STATIC, List.of(), "team voice without a team");
        Member alone = at(OVER, 0, 64, 0, "f3", TeamKind.FACTION);
        expect(helper, VoiceRouting.route(alone, true, false, List.of(alone, far, stranger), SETTINGS), Outcome.DROP, How.STATIC, List.of(),
                "team voice with the only mate 500 blocks off");
        expect(helper, VoiceRouting.route(null, true, false, all, SETTINGS), Outcome.DROP, How.STATIC, List.of(), "team voice of an unknown speaker");
        expect(helper, VoiceRouting.route(null, false, false, all, SETTINGS), Outcome.SVC, How.STATIC, List.of(), "proximity of an unknown speaker");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_voice")
    public static void aMatchTeamIsHeardAnywhereOnTheServer(GameTestHelper helper) {
        Member speaker = at(OVER, 0, 64, 0, "game/red", TeamKind.MATCH_TEAM);
        Member farMate = at(OVER, 100_000, 64, -100_000, "game/red", TeamKind.MATCH_TEAM);
        Member netherMate = at(NETHER, 5, 64, 5, "game/red", TeamKind.MATCH_TEAM);
        Member opponent = at(OVER, 1, 64, 0, "game/blue", TeamKind.MATCH_TEAM);
        Member factionMateNotPlaying = at(OVER, 2, 64, 0, "f1", TeamKind.FACTION);
        Member partyMate = at(OVER, 9_000, 64, 0, "party/7", TeamKind.PARTY);
        Member party = at(NETHER, 0, 64, 0, "party/7", TeamKind.PARTY);
        List<Member> all = List.of(speaker, farMate, netherMate, opponent, factionMateNotPlaying, partyMate, party);
        expect(helper, VoiceRouting.route(speaker, true, false, all, SETTINGS), Outcome.ROUTE, How.STATIC,
                List.of(farMate, netherMate), "match team voice");
        expect(helper, VoiceRouting.route(party, true, false, all, SETTINGS), Outcome.ROUTE, How.STATIC,
                List.of(partyMate), "party voice");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_voice")
    public static void eliminatedPlayersAreHeardOnlyByEachOther(GameTestHelper helper) {
        Member dead = at(OVER, 0, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member deadNear = at(OVER, 10, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member deadAt30 = at(OVER, 0, 64, 30, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member deadAt60 = at(OVER, 60, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member deadNether = at(NETHER, 0, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member livingBeside = at(OVER, 1, 64, 0, "game/red", TeamKind.MATCH_TEAM);
        Member otherGamesDead = at(OVER, 2, 64, 0, "other/spectators", TeamKind.MATCH_SPECTATORS);
        List<Member> all = List.of(dead, deadNear, deadAt30, deadAt60, deadNether, livingBeside, otherGamesDead);
        Decision talk = VoiceRouting.route(dead, false, false, all, SETTINGS);
        expect(helper, talk, Outcome.ROUTE, How.POSITIONAL, List.of(deadNear, deadAt30), "an eliminated player's proximity voice");
        if (talk.distance() != 48f) helper.fail("eliminated proximity voice reaches " + talk.distance() + ", expected Simple Voice Chat's 48");
        Decision whisper = VoiceRouting.route(dead, false, true, all, SETTINGS);
        expect(helper, whisper, Outcome.ROUTE, How.POSITIONAL, List.of(deadNear), "an eliminated player's whisper");
        if (whisper.distance() != 24f) helper.fail("eliminated whisper reaches " + whisper.distance() + ", expected 24");
        expect(helper, VoiceRouting.route(dead, true, false, all, SETTINGS), Outcome.ROUTE, How.STATIC,
                List.of(deadNear, deadAt30, deadAt60, deadNether), "an eliminated player's team voice");
        // the living stay Simple Voice Chat's: eliminated players near them hear them
        expect(helper, VoiceRouting.route(livingBeside, false, false, all, SETTINGS), Outcome.SVC, How.STATIC, List.of(), "the living's proximity");
        // nobody eliminated near: nobody at all, never the living beside them
        Member lonelyDead = at(OVER, 5_000, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member livingNearLonely = at(OVER, 5_001, 64, 0, "game/red", TeamKind.MATCH_TEAM);
        expect(helper, VoiceRouting.route(lonelyDead, false, false, List.of(lonelyDead, livingNearLonely, deadNear), SETTINGS),
                Outcome.DROP, How.STATIC, List.of(), "an eliminated player alone among the living");
        // Game Start lists a match team's eliminated players among its members: they keep hearing their team's voice
        Member redSpeaker = at(OVER, 0, 64, 0, "game/red", TeamKind.MATCH_TEAM);
        Member redMate = at(OVER, 500, 64, 0, "game/red", TeamKind.MATCH_TEAM);
        Member deadRedMate = at(OVER, 3, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member deadBlue = at(OVER, 4, 64, 0, "game/spectators", TeamKind.MATCH_SPECTATORS);
        Member blue = at(OVER, 2, 64, 0, "game/blue", TeamKind.MATCH_TEAM);
        List<Member> match = List.of(redSpeaker, redMate, deadRedMate, deadBlue, blue);
        java.util.Map<String, Set<UUID>> listed = java.util.Map.of(
                PROVIDER + "#game/red", Set.of(redSpeaker.id(), redMate.id(), deadRedMate.id()),
                PROVIDER + "#game/spectators", Set.of(deadRedMate.id(), deadBlue.id()));
        expect(helper, VoiceRouting.route(redSpeaker, true, false, match, SETTINGS, listed::get), Outcome.ROUTE, How.STATIC,
                List.of(redMate, deadRedMate), "a match team's voice with its eliminated member listed");
        // and the eliminated red player's own voice still reaches only the eliminated
        expect(helper, VoiceRouting.route(deadRedMate, true, false, match, SETTINGS, listed::get), Outcome.ROUTE, How.STATIC,
                List.of(deadBlue), "the eliminated red player's team voice");
        expect(helper, VoiceRouting.route(deadRedMate, false, false, match, SETTINGS, listed::get), Outcome.ROUTE, How.POSITIONAL,
                List.of(deadBlue), "the eliminated red player's proximity voice");
        // with eliminatedApart off they talk as everyone does
        VoiceRouting.Settings together = new VoiceRouting.Settings(128, 48, 24, false);
        expect(helper, VoiceRouting.route(dead, false, false, all, together), Outcome.SVC, How.STATIC, List.of(), "eliminatedApart off");
        helper.succeed();
    }

    /** A player standing on a VS raft (shipyard coordinates) is measured from where the raft is in the world. */
    @GameTest(template = FLOOR, batch = "camafy_voice_ship", timeoutTicks = 200)
    public static void aPlayerOnAShipCountsWhereTheShipIs(GameTestHelper helper) {
        if (!Ships.available()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        int x = 5200, z = 5200;
        for (int cx = (x - 16) >> 4; cx <= (x + 32) >> 4; cx++) {
            for (int cz = (z - 16) >> 4; cz <= (z + 32) >> 4; cz++) level.setChunkForced(cx, cz, true);
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 6;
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
        helper.runAfterDelay(10, () -> {
            ShipRef ref = Ships.byId(level, ship.getId());
            if (ref == null) {
                helper.fail("the raft has no ShipRef");
                return;
            }
            // stand a fake player on the raft's middle block, in shipyard space (VS's own transform: the centre of mass)
            org.joml.Vector3dc inShip = ship.getTransform().getPositionInShip();
            Vec3 shipyardDeck = new Vec3(inShip.x(), inShip.y() + 1.0, inShip.z());
            FakePlayer rider = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("camafy-voice-rider".getBytes(StandardCharsets.UTF_8)), "[voice rider]"));
            // as a player seated on a ship has it: VS moves a setPos or setPosRaw into the shipyard back out to the world,
            // except for what rides something on the ship, so the position field is set directly
            try {
                java.lang.reflect.Field position = net.minecraftforge.fml.util.ObfuscationReflectionHelper.findField(
                        net.minecraft.world.entity.Entity.class, "f_19825_");
                position.set(rider, shipyardDeck);
            } catch (RuntimeException | IllegalAccessException e) {
                helper.fail("can't place the rider in the shipyard: " + e);
                return;
            }
            Team faction = new Team(PROVIDER, "f9", TeamKind.FACTION, Component.literal("F9"), 0x33AA33);
            Member seen = TeamVoice.memberOf(rider, faction);
            if (Math.abs(rider.getX()) < 1_000_000) {
                helper.fail("the rider isn't at shipyard coordinates (x " + rider.getX() + ", the deck's shipyard x " + shipyardDeck.x + ")");
                return;
            }
            Vec3 world = Vec3.atCenterOf(new BlockPos(x + 1, y, z + 1));
            double off = Math.sqrt(Math.pow(seen.x() - world.x, 2) + Math.pow(seen.z() - world.z, 2));
            if (off > 3) helper.fail("the rider counts " + off + " blocks from the raft (at " + seen.x() + ", " + seen.z() + ")");
            // a faction mate 120 blocks from the raft in the world hears the rider, and the rider them
            Member mate = new Member(new UUID(0x7EA1, 1), OVER, world.x + 120, world.y, world.z, PROVIDER + "#f9", TeamKind.FACTION);
            Member mateAt140 = new Member(new UUID(0x7EA1, 2), OVER, world.x - 140, world.y, world.z, PROVIDER + "#f9", TeamKind.FACTION);
            List<Member> all = new ArrayList<>(List.of(seen, mate, mateAt140));
            expect(helper, VoiceRouting.route(seen, true, false, all, SETTINGS), Outcome.ROUTE, How.STATIC, List.of(mate), "the rider's team voice");
            expect(helper, VoiceRouting.route(mate, true, false, all, SETTINGS), Outcome.ROUTE, How.STATIC, List.of(seen), "to the rider");
            Camafy.LOGGER.info("[camafy voice test] rider at shipyard x {} counts at world ({}, {}, {}), {} blocks from the raft",
                    (long) rider.getX(), (int) seen.x(), (int) seen.y(), (int) seen.z(), String.format("%.2f", off));
            helper.succeed();
        });
    }
}
