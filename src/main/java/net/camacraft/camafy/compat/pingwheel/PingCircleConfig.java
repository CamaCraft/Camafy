package net.camacraft.camafy.compat.pingwheel;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;
import java.util.Set;

/**
 * {@code [pingWheel]} in camafy-common.toml (patch {@code ping_wheel_circle}, 0.1.139): who sees a ping in Ping Wheel's
 * default channel. Read at each ping, so a value changed in the file holds from the next ping on.
 */
public final class PingCircleConfig {
    static final List<String> DEFAULT = List.of("party", "faction", "friends", "match_team");
    static ForgeConfigSpec.ConfigValue<List<? extends String>> CIRCLE;
    private static List<? extends String> lastNames;
    private static Set<PingCircle.Relation> lastSet = PingCircle.relations(DEFAULT);

    private PingCircleConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Ping Wheel (patch ping_wheel_circle): a ping in Ping Wheel's default channel is shown to the pinger's circle",
                        "only, not to everyone on the server. The pinger always sees their own ping; nobody sees the ping of a player",
                        "they ignore, or of a vanished player they can't see. A named channel (/pingwheel channel <name>, chosen on",
                        "both sides) stays Ping Wheel's own, and nothing changes while Ping Wheel's server is set to DISABLED.")
                .push("pingWheel");
        CIRCLE = b.comment(
                        "Who is in the circle: party (the same party), faction (the same faction), friends (on the friend list),",
                        "match_team (the same team of a running match: while either player is in a match, only this counts, so a",
                        "match's pings stay with its team). An empty list: each player sees only their own pings.")
                .defineListAllowEmpty("circle", DEFAULT, o -> o instanceof String s && PingCircle.Relation.byId(s) != null);
        b.pop();
    }

    /** The relations that count now (parsed again only when the list in the file changed). */
    public static Set<PingCircle.Relation> relations() {
        List<? extends String> names = ConfigUtil.getOr(CIRCLE, DEFAULT);
        if (names != lastNames) {
            lastSet = PingCircle.relations(names == null ? DEFAULT : List.copyOf(names));
            lastNames = names;
        }
        return lastSet;
    }
}
