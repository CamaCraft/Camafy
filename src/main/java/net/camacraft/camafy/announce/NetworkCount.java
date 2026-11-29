package net.camacraft.camafy.announce;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.camacraft.camafy.servers.ServerNetwork;
import net.camacraft.camafy.social.Vanish;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;

import java.util.List;
import java.util.Map;

/**
 * How many players are online here and on the whole network, for the announcements' {@code {online}} and
 * {@code {network_online}} (0.1.134). Every server of a network tells the others its own count once a second through
 * CamaCraft Networking's announcements ({@code ServerNetwork.publish}, topic {@value #TOPIC}, one item
 * {@code {"n": count}}: it rides in the server's status to the hub, which passes it to every server within about a second
 * of a change); the network's count is this server's own plus what each other server that is online last said. Players
 * {@link Vanish vanished} are counted nowhere, fake players never. Not linked to a network (or the others not heard yet),
 * the network's count is this server's own. Read without waiting; server thread.
 */
public final class NetworkCount {
    public static final String TOPIC = "camafy:online";
    private static final int MAX_PER_SERVER = 100_000;
    private static boolean published;

    private NetworkCount() {}

    /** The players here others may see: real players, not vanished. */
    public static int visibleOnline(MinecraftServer server) {
        if (server == null) return 0;
        int n = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p instanceof FakePlayer || Vanish.isVanished(p.getUUID())) continue;
            n++;
        }
        return n;
    }

    /** This server's count plus every other online server's last word: the players on the whole network. */
    public static int networkOnline(MinecraftServer server) {
        long total = visibleOnline(server);
        if (ServerNetwork.available()) {
            String here = ServerNetwork.thisServer();
            for (Map.Entry<String, List<JsonObject>> e : ServerNetwork.remote(TOPIC).entrySet()) {
                if (e.getKey().equals(here)) continue;
                total += countOf(e.getValue());
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /** A server's word on its count: its first item's {@code "n"}, held between 0 and 100,000 (anything odd counts 0). */
    static int countOf(List<JsonObject> items) {
        if (items == null || items.isEmpty()) return 0;
        JsonElement n = items.get(0).get("n");
        if (n == null || !n.isJsonPrimitive() || !n.getAsJsonPrimitive().isNumber()) return 0;
        double v = n.getAsDouble();
        if (!Double.isFinite(v)) return 0;
        return (int) Math.max(0, Math.min(MAX_PER_SERVER, v));
    }

    /** Once a second: tells the network this server's count (the provider sends it only when it changed). */
    static void tick(MinecraftServer server) {
        if (!ServerNetwork.available()) return;
        if (!AnnounceConfig.enabled()) {
            if (published) {
                ServerNetwork.publish(TOPIC, List.of());
                published = false;
            }
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("n", visibleOnline(server));
        ServerNetwork.publish(TOPIC, List.of(o));
        published = true;
    }

    static void stopped() {
        published = false;
    }
}
