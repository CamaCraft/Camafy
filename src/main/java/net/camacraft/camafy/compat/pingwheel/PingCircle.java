package net.camacraft.camafy.compat.pingwheel;

import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.social.Friends;
import net.camacraft.camafy.social.Parties;
import net.camacraft.camafy.social.Vanish;
import net.camacraft.camafy.team.Team;
import net.camacraft.camafy.team.TeamKind;
import net.camacraft.camafy.team.Teams;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Patch {@code ping_wheel_circle} (0.1.139): a ping in Ping Wheel's default channel reaches only the pinger's circle,
 * not everyone on the server. On a server of a hundred players Ping Wheel's own rule (everyone without a team, voice
 * group or channel shares the default channel) has every ping shown to every player.
 *
 * <p>The circle, per receiver ({@link #shares}): the pinger themselves always; never a receiver who ignores the pinger
 * ({@link Friends#isBlocked}) or who may not see them (a vanished pinger, {@link Vanish#canSee}); while either of the two
 * is in a match ({@link MatchPolicies#inMatch}) only the pinger's match team ({@link Teams#of}, a {@link TeamKind#MATCH_TEAM}
 * or the match's spectators), so a match's pings never reach a friend on the other side or outside it; otherwise the
 * pinger's party ({@link Parties#sameParty}), faction ({@link Teams#of(ServerPlayer, TeamKind)} with
 * {@link TeamKind#FACTION}) and friends ({@link Friends#areFriends}). Which of these count is
 * {@code [pingWheel] circle} in camafy-common.toml ({@link PingCircleConfig}).
 *
 * <p>Camafy delivers such a ping itself, through the path {@link Pings} already has for a host's audience (Ping Wheel's
 * own packet, its rate limit, a place checked against the pinger). A named channel ({@code /pingwheel channel <name>},
 * which both sides choose) stays Ping Wheel's own, and so does everything while Ping Wheel's server is set to
 * {@code DISABLED}. A ping of a player a host has a say over is the host's ({@code MatchPolicies.markAudience}).
 * Switch: the patch, or {@code -Dcamafy.pingWheelCircle=false} (read at each ping).
 */
public final class PingCircle {
    public static final String PATCH = "ping_wheel_circle";

    /** Who counts as the pinger's circle outside a match ({@link #MATCH_TEAM} in one). */
    public enum Relation {
        PARTY, FACTION, FRIENDS, MATCH_TEAM;

        /** The name in the config file ({@code party}, {@code faction}, {@code friends}, {@code match_team}). */
        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Relation byId(String id) {
            if (id == null) return null;
            for (Relation r : values()) if (r.id().equalsIgnoreCase(id.trim())) return r;
            return null;
        }
    }

    /** What the rule asks of a pinger and one receiver; {@link #FACTS} answers from Camafy's facades. */
    public interface Facts {
        /** {@code receiver} ignores {@code sender}. */
        boolean blocks(ServerPlayer receiver, ServerPlayer sender);

        /** {@code receiver} may be shown {@code sender} (not a vanished sender they can't see). */
        boolean sees(ServerPlayer receiver, ServerPlayer sender);

        boolean inMatch(ServerPlayer player);

        /** Both on one team of a running match (its players, or its spectators among themselves). */
        boolean sameMatchTeam(ServerPlayer a, ServerPlayer b);

        boolean sameParty(ServerPlayer a, ServerPlayer b);

        boolean sameFaction(ServerPlayer a, ServerPlayer b);

        boolean friends(ServerPlayer a, ServerPlayer b);
    }

    public static final Facts FACTS = new Facts() {
        @Override
        public boolean blocks(ServerPlayer receiver, ServerPlayer sender) {
            return Friends.isBlocked(receiver.getUUID(), sender.getUUID());
        }

        @Override
        public boolean sees(ServerPlayer receiver, ServerPlayer sender) {
            return Vanish.canSee(receiver, sender.getUUID());
        }

        @Override
        public boolean inMatch(ServerPlayer player) {
            return MatchPolicies.inMatch(player);
        }

        @Override
        public boolean sameMatchTeam(ServerPlayer a, ServerPlayer b) {
            Team ta = Teams.of(a);
            return ta != null && (ta.kind() == TeamKind.MATCH_TEAM || ta.kind() == TeamKind.MATCH_SPECTATORS) && ta.equals(Teams.of(b));
        }

        @Override
        public boolean sameParty(ServerPlayer a, ServerPlayer b) {
            return Parties.sameParty(a.getUUID(), b.getUUID());
        }

        @Override
        public boolean sameFaction(ServerPlayer a, ServerPlayer b) {
            Team fa = Teams.of(a, TeamKind.FACTION);
            return fa != null && fa.equals(Teams.of(b, TeamKind.FACTION));
        }

        @Override
        public boolean friends(ServerPlayer a, ServerPlayer b) {
            return Friends.areFriends(a.getUUID(), b.getUUID());
        }
    };

    private static long circled, shared, kept;

    private PingCircle() {}

    /** Whether the patch is on (and not switched off for this run). Read at each ping. */
    public static boolean on() {
        return Patches.isOn(PATCH) && !"false".equals(System.getProperty("camafy.pingWheelCircle"));
    }

    /** The relations {@code [pingWheel] circle} names, unknown names left out. */
    public static Set<Relation> relations(Collection<String> names) {
        EnumSet<Relation> out = EnumSet.noneOf(Relation.class);
        if (names != null) for (String n : names) {
            Relation r = Relation.byId(n);
            if (r != null) out.add(r);
        }
        return out;
    }

    /** Whether {@code receiver} is in {@code sender}'s circle under {@code on} (see the class comment). */
    public static boolean shares(Set<Relation> on, ServerPlayer sender, ServerPlayer receiver, Facts f) {
        if (sender == receiver || sender.getUUID().equals(receiver.getUUID())) return true;
        if (f.blocks(receiver, sender) || !f.sees(receiver, sender)) return false;
        if (f.inMatch(sender) || f.inMatch(receiver)) return on.contains(Relation.MATCH_TEAM) && f.sameMatchTeam(sender, receiver);
        return (on.contains(Relation.PARTY) && f.sameParty(sender, receiver))
                || (on.contains(Relation.FACTION) && f.sameFaction(sender, receiver))
                || (on.contains(Relation.FRIENDS) && f.friends(sender, receiver));
    }

    /**
     * The players of {@code candidates} in {@code sender}'s circle that {@code listens} accepts (Ping Wheel's default
     * channel), the sender left out (the caller always sends them their own ping).
     */
    public static List<ServerPlayer> audience(ServerPlayer sender, Collection<ServerPlayer> candidates, Predicate<ServerPlayer> listens,
                                              Set<Relation> on, Facts f) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : candidates) {
            if (p == null || p == sender || p.hasDisconnected() || !listens.test(p)) continue;
            if (shares(on, sender, p, f)) out.add(p);
            else kept++;
        }
        circled++;
        shared += out.size();
        return out;
    }

    /** Pings this run delivered to a circle, the receivers they reached beside the pinger, and the players left out. */
    public static long circled() { return circled; }
    public static long shared() { return shared; }
    public static long leftOut() { return kept; }
}
