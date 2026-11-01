package net.camacraft.camafy.compat.voicechat;

import net.camacraft.camafy.team.TeamKind;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Who hears one microphone packet, decided from plain data (no Simple Voice Chat classes, no server): the one place the
 * owner's team voice rules live, so gametests can drive it with players at set places. Since 0.1.65.
 *
 * <p>The rules (the owner's decisions, {@code COMMS_PLAN.md}, 2026-10-30):
 * <ul>
 *   <li>A packet that isn't team voice is left to Simple Voice Chat's own proximity voice ({@link Outcome#SVC}): talk 48,
 *       whisper 24, for everyone; radios and sculk hear it as before.</li>
 *   <li>Team voice reaches only the speaker's team (the team that counts, {@code Teams.of}) and nobody else, not even
 *       players beside the speaker: a faction within {@link Settings#factionRange} blocks in the same dimension, measured
 *       between world positions (a player on a ship is taken through the ship's transform before they get here); a match
 *       team or lobby party anywhere on the server. It goes as a static (non-positional) sound, as Simple Voice Chat's
 *       own groups do. Team voice with no team, or nobody in reach, reaches nobody ({@link Outcome#DROP}): never the
 *       people nearby.</li>
 *   <li>A match's eliminated players ({@link TeamKind#MATCH_SPECTATORS}) are heard only by each other: their proximity
 *       voice goes to eliminated players within Simple Voice Chat's distance in the same dimension (positional), their
 *       team voice to every eliminated player of the match. They keep hearing everyone's proximity voice (nothing here
 *       stops it), and every player hears both proximity voice and their team, always.</li>
 * </ul>
 */
public final class VoiceRouting {
    private VoiceRouting() {}

    /**
     * One online player as the router sees them.
     *
     * @param dimension the level's id; players in different dimensions never hear each other's faction or proximity voice
     * @param x         world position (shipyard positions already taken through the ship's transform)
     * @param teamKey   {@code Team.key()} of the team that counts for them right now, or null
     * @param kind      that team's kind, or null
     */
    public record Member(UUID id, String dimension, double x, double y, double z, @Nullable String teamKey, @Nullable TeamKind kind) {
        public boolean eliminated() {
            return kind == TeamKind.MATCH_SPECTATORS;
        }

        boolean sameTeam(Member o) {
            return teamKey != null && teamKey.equals(o.teamKey);
        }

        boolean within(Member o, double range) {
            if (!dimension.equals(o.dimension)) return false;
            double dx = x - o.x, dy = y - o.y, dz = z - o.z;
            return dx * dx + dy * dy + dz * dz <= range * range;
        }
    }

    /**
     * @param factionRange     how far a faction's team voice reaches (blocks, world distance, same dimension)
     * @param talkDistance     Simple Voice Chat's voice distance (eliminated players' proximity voice)
     * @param whisperDistance  Simple Voice Chat's whisper distance
     * @param eliminatedApart  eliminated players are heard only by each other
     */
    public record Settings(double factionRange, double talkDistance, double whisperDistance, boolean eliminatedApart) {}

    public enum Outcome {
        /** Simple Voice Chat routes it as always (proximity). */
        SVC,
        /** Nobody hears it (the packet is cancelled). */
        DROP,
        /** Exactly {@link Decision#receivers} hear it, the way {@link Decision#how} says (the packet is cancelled and sent by hand). */
        ROUTE
    }

    public enum How {
        /** Non-positional, full volume wherever the receiver is (Simple Voice Chat's group sound). */
        STATIC,
        /** From the speaker's body, fading out at {@link Decision#distance} (Simple Voice Chat's proximity sound). */
        POSITIONAL
    }

    /** What happens to one packet; {@code reason} names the rule that decided it (for logs and the harness). */
    public record Decision(Outcome outcome, How how, float distance, List<UUID> receivers, String reason) {
        static Decision svc(String reason) {
            return new Decision(Outcome.SVC, How.STATIC, 0, List.of(), reason);
        }

        static Decision drop(String reason) {
            return new Decision(Outcome.DROP, How.STATIC, 0, List.of(), reason);
        }
    }

    /** {@link #route(Member, boolean, boolean, Collection, Settings, Function)} with listeners by team key alone. */
    public static Decision route(@Nullable Member speaker, boolean team, boolean whispering, Collection<Member> everyone, Settings s) {
        return route(speaker, team, whispering, everyone, s, null);
    }

    /**
     * Routes one packet.
     *
     * @param speaker    the speaker, or null when they aren't known yet (just joined)
     * @param team       whether the packet is team voice (the client's team key or the speaker's {@code /teamvoice})
     * @param whispering the packet's whisper flag
     * @param everyone   every online player (the speaker may be among them; they never hear themselves)
     * @param listeners  for a team key, the players its provider lists as its members ({@code Teams.onlineMembers}), who
     *                   hear its team voice besides those whose team that counts is the same: Game Start lists a match
     *                   team's eliminated players, whose own team is the spectators, so they keep hearing their team
     *                   while only the eliminated hear them. Null or an empty answer: the team key alone.
     */
    public static Decision route(@Nullable Member speaker, boolean team, boolean whispering, Collection<Member> everyone, Settings s,
                                 @Nullable Function<String, Set<UUID>> listeners) {
        if (speaker == null) return team ? Decision.drop("speaker unknown") : Decision.svc("speaker unknown");
        if (speaker.eliminated() && s.eliminatedApart()) {
            List<UUID> out = new ArrayList<>();
            if (team) {
                Set<UUID> listed = listed(listeners, speaker.teamKey());
                for (Member m : everyone) {
                    if (!m.id().equals(speaker.id()) && (speaker.sameTeam(m) || listed.contains(m.id()))) out.add(m.id());
                }
                return out.isEmpty() ? Decision.drop("eliminated team: nobody else eliminated")
                        : new Decision(Outcome.ROUTE, How.STATIC, 0, List.copyOf(out), "eliminated team");
            }
            float distance = (float) (whispering ? s.whisperDistance() : s.talkDistance());
            for (Member m : everyone) {
                if (!m.id().equals(speaker.id()) && speaker.sameTeam(m) && speaker.within(m, distance)) out.add(m.id());
            }
            return out.isEmpty() ? Decision.drop("eliminated proximity: no eliminated player near")
                    : new Decision(Outcome.ROUTE, How.POSITIONAL, distance, List.copyOf(out), "eliminated proximity");
        }
        if (!team) return Decision.svc("proximity");
        if (speaker.teamKey() == null || speaker.kind() == null) return Decision.drop("team voice without a team");
        boolean faction = speaker.kind() == TeamKind.FACTION;
        Set<UUID> listed = listed(listeners, speaker.teamKey());
        List<UUID> out = new ArrayList<>();
        for (Member m : everyone) {
            if (m.id().equals(speaker.id()) || !(speaker.sameTeam(m) || listed.contains(m.id()))) continue;
            if (faction && !speaker.within(m, s.factionRange())) continue;
            out.add(m.id());
        }
        String rule = faction ? "faction within " + (int) s.factionRange() : speaker.kind().name().toLowerCase(java.util.Locale.ROOT) + " anywhere";
        return out.isEmpty() ? Decision.drop(rule + ": nobody in reach") : new Decision(Outcome.ROUTE, How.STATIC, 0, List.copyOf(out), rule);
    }

    private static Set<UUID> listed(@Nullable Function<String, Set<UUID>> listeners, String teamKey) {
        if (listeners == null || teamKey == null) return Set.of();
        Set<UUID> ids = listeners.apply(teamKey);
        return ids == null ? Set.of() : ids;
    }
}
