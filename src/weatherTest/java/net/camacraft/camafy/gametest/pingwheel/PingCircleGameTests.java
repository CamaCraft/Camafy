package net.camacraft.camafy.gametest.pingwheel;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.pingwheel.PingCircle;
import net.camacraft.camafy.compat.pingwheel.PingCircle.Relation;
import net.camacraft.camafy.team.Team;
import net.camacraft.camafy.team.TeamKind;
import net.camacraft.camafy.team.TeamProvider;
import net.camacraft.camafy.team.Teams;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Patch {@code ping_wheel_circle} (0.1.139) without Ping Wheel: who {@link PingCircle} puts in a pinger's circle. The
 * rule against stub facts (every branch: self, a stranger, party, faction, friends, each relation switched off, a
 * blocker, a vanished pinger, a match on either side), the audience out of a list of candidates with one listening on
 * another channel, the config's names, and Camafy's own facades ({@link PingCircle#FACTS}) with a faction and a match
 * team from test team providers.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class PingCircleGameTests {
    private static final Set<Relation> ALL = EnumSet.allOf(Relation.class);

    private static FakePlayer fake(ServerLevel level, String name) {
        return FakePlayerFactory.get(level, new GameProfile(
                UUID.nameUUIDFromBytes(("camafy-ping-" + name).getBytes(StandardCharsets.UTF_8)), "ping_" + name));
    }

    /** Facts from tables of names: pairs are unordered. */
    private static final class Stub implements PingCircle.Facts {
        final Set<String> party = new HashSet<>(), faction = new HashSet<>(), friends = new HashSet<>(), matchTeam = new HashSet<>();
        final Set<String> blocks = new HashSet<>(), hidden = new HashSet<>(), inMatch = new HashSet<>();

        static String pair(ServerPlayer a, ServerPlayer b) {
            String x = a.getGameProfile().getName(), y = b.getGameProfile().getName();
            return x.compareTo(y) < 0 ? x + "|" + y : y + "|" + x;
        }

        static String n(ServerPlayer p) {
            return p.getGameProfile().getName();
        }

        @Override public boolean blocks(ServerPlayer receiver, ServerPlayer sender) { return blocks.contains(n(receiver) + ">" + n(sender)); }
        @Override public boolean sees(ServerPlayer receiver, ServerPlayer sender) { return !hidden.contains(n(sender)); }
        @Override public boolean inMatch(ServerPlayer player) { return inMatch.contains(n(player)); }
        @Override public boolean sameMatchTeam(ServerPlayer a, ServerPlayer b) { return matchTeam.contains(pair(a, b)); }
        @Override public boolean sameParty(ServerPlayer a, ServerPlayer b) { return party.contains(pair(a, b)); }
        @Override public boolean sameFaction(ServerPlayer a, ServerPlayer b) { return faction.contains(pair(a, b)); }
        @Override public boolean friends(ServerPlayer a, ServerPlayer b) { return friends.contains(pair(a, b)); }
    }

    @GameTest(template = "weather_floor", batch = "camafy_ping_circle")
    public static void aPingReachesThePingersCircleAndNobodyElse(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        FakePlayer me = fake(level, "me"), stranger = fake(level, "stranger"), mate = fake(level, "mate"),
                ally = fake(level, "ally"), pal = fake(level, "pal"), elsewhere = fake(level, "elsewhere");
        Stub s = new Stub();
        s.party.add(Stub.pair(me, mate));
        s.faction.add(Stub.pair(me, ally));
        s.friends.add(Stub.pair(me, pal));
        s.friends.add(Stub.pair(me, elsewhere));
        List<String> wrong = new ArrayList<>();
        check(wrong, "self", PingCircle.shares(Set.of(), me, me, s), true);
        check(wrong, "stranger", PingCircle.shares(ALL, me, stranger, s), false);
        check(wrong, "party", PingCircle.shares(ALL, me, mate, s), true);
        check(wrong, "faction", PingCircle.shares(ALL, me, ally, s), true);
        check(wrong, "friend", PingCircle.shares(ALL, me, pal, s), true);
        check(wrong, "party off", PingCircle.shares(EnumSet.of(Relation.FACTION, Relation.FRIENDS), me, mate, s), false);
        check(wrong, "faction off", PingCircle.shares(EnumSet.of(Relation.PARTY, Relation.FRIENDS), me, ally, s), false);
        check(wrong, "friends off", PingCircle.shares(EnumSet.of(Relation.PARTY, Relation.FACTION), me, pal, s), false);
        // a friend who ignores the pinger, a vanished pinger
        s.blocks.add("ping_pal>ping_me");
        check(wrong, "a friend who ignores the pinger", PingCircle.shares(ALL, me, pal, s), false);
        s.blocks.clear();
        s.hidden.add("ping_me");
        check(wrong, "a vanished pinger to a friend", PingCircle.shares(ALL, me, pal, s), false);
        check(wrong, "a vanished pinger to themselves", PingCircle.shares(ALL, me, me, s), true);
        s.hidden.clear();
        // a match: only its team counts, on either side
        s.inMatch.add("ping_me");
        check(wrong, "in a match, a friend outside it", PingCircle.shares(ALL, me, pal, s), false);
        s.inMatch.add("ping_pal");
        check(wrong, "in a match, a friend on the other team", PingCircle.shares(ALL, me, pal, s), false);
        s.matchTeam.add(Stub.pair(me, pal));
        check(wrong, "in a match, a team mate", PingCircle.shares(ALL, me, pal, s), true);
        check(wrong, "in a match, a team mate with match_team off", PingCircle.shares(EnumSet.of(Relation.FRIENDS), me, pal, s), false);
        s.inMatch.clear();
        s.inMatch.add("ping_pal");
        s.matchTeam.clear();
        check(wrong, "the pinger outside, the friend in a match", PingCircle.shares(ALL, me, pal, s), false);
        s.inMatch.clear();
        // the audience: the sender left out, the one on another channel left out
        List<ServerPlayer> audience = PingCircle.audience(me, List.of(me, stranger, mate, ally, pal, elsewhere),
                p -> p != elsewhere, ALL, s);
        List<String> names = new ArrayList<>();
        for (ServerPlayer p : audience) names.add(Stub.n(p));
        if (!names.equals(List.of("ping_mate", "ping_ally", "ping_pal"))) wrong.add("audience " + names);
        // the config's names
        Set<Relation> parsed = PingCircle.relations(List.of("party", "bogus", " FRIENDS ", "match_team"));
        if (!parsed.equals(EnumSet.of(Relation.PARTY, Relation.FRIENDS, Relation.MATCH_TEAM))) wrong.add("parsed " + parsed);
        Camafy.LOGGER.info("[ping circle gametest] audience {}, parsed {}, wrong {}", names, parsed, wrong);
        if (!wrong.isEmpty()) h.fail(String.join("; ", wrong));
        else h.succeed();
    }

    @GameTest(template = "weather_floor", batch = "camafy_ping_circle")
    public static void camafysFacadesAnswerTheCircle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        FakePlayer me = fake(level, "f_me"), ally = fake(level, "f_ally"), rival = fake(level, "f_rival"), stranger = fake(level, "f_stranger");
        Team red = team("ping_factions", "red", TeamKind.FACTION), blue = team("ping_factions", "blue", TeamKind.FACTION);
        Team match = team("ping_matches", "a", TeamKind.MATCH_TEAM);
        Map<UUID, Team> factions = new HashMap<>(), matches = new HashMap<>();
        factions.put(me.getUUID(), red);
        factions.put(ally.getUUID(), red);
        factions.put(rival.getUUID(), blue);
        ResourceLocation fId = new ResourceLocation(Camafy.MODID, "ping_factions"), mId = new ResourceLocation(Camafy.MODID, "ping_matches");
        List<String> wrong = new ArrayList<>();
        try {
            Teams.register(fId, Teams.PRIORITY_FACTION, provider(factions));
            Teams.register(mId, Teams.PRIORITY_MATCH, provider(matches));
            PingCircle.Facts f = PingCircle.FACTS;
            check(wrong, "facades: faction mate", PingCircle.shares(ALL, me, ally, f), true);
            check(wrong, "facades: other faction", PingCircle.shares(ALL, me, rival, f), false);
            check(wrong, "facades: no faction", PingCircle.shares(ALL, me, stranger, f), false);
            check(wrong, "facades: faction off", PingCircle.shares(EnumSet.of(Relation.PARTY, Relation.FRIENDS), me, ally, f), false);
            // a match team over the faction: Teams.of answers the match team, the faction is still the player's faction
            matches.put(me.getUUID(), match);
            matches.put(rival.getUUID(), match);
            check(wrong, "facades: same match team", f.sameMatchTeam(me, rival), true);
            check(wrong, "facades: match team against a faction mate", f.sameMatchTeam(me, ally), false);
            check(wrong, "facades: the faction under a match team", f.sameFaction(me, ally), true);
            // no friend list or parties in this run, nobody vanished, nobody in a match
            check(wrong, "facades: friends without a friend list", f.friends(me, stranger), false);
            check(wrong, "facades: party without parties", f.sameParty(me, stranger), false);
            check(wrong, "facades: sees", f.sees(stranger, me), true);
            check(wrong, "facades: blocks", f.blocks(stranger, me), false);
            check(wrong, "facades: in a match without a host", f.inMatch(me), false);
        } finally {
            Teams.unregister(fId);
            Teams.unregister(mId);
        }
        Camafy.LOGGER.info("[ping circle gametest] facades wrong {}", wrong);
        if (!wrong.isEmpty()) h.fail(String.join("; ", wrong));
        else h.succeed();
    }

    private static void check(List<String> wrong, String what, boolean got, boolean want) {
        if (got != want) wrong.add(what + ": " + got + " (wanted " + want + ")");
    }

    private static Team team(String provider, String id, TeamKind kind) {
        return new Team(new ResourceLocation(Camafy.MODID, provider), id, kind, Component.literal(id), 0x55FF55);
    }

    private static TeamProvider provider(Map<UUID, Team> table) {
        return new TeamProvider() {
            @Override
            public @Nullable Team teamOf(ServerPlayer player) {
                return table.get(player.getUUID());
            }

            @Override
            public Collection<ServerPlayer> onlineMembers(MinecraftServer server, Team team) {
                return List.of();
            }
        };
    }
}
