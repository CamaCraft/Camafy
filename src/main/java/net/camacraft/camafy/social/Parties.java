package net.camacraft.camafy.social;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Players' parties (0.1.125), as {@link Friends} is for friends: one mod keeps them ({@link PartyProvider}: CamaCraft
 * Social, network-wide on the shared storage, following its leader from server to server) and every other mod asks
 * here (Game Start: a party pulled into a game with its leader, kept on one team). With no provider registered
 * {@link #available()} is false and nobody is in a party: a mod with parties of its own keeps using them then.
 * <pre>{@code
 * if (Parties.available()) {
 *     Parties.Party p = Parties.partyOf(player.getUUID());
 *     if (p != null && p.leader().equals(player.getUUID())) pullIn(p.members());
 * }
 * Parties.listen(id -> refresh(id));   // a player's party changed (server thread)
 * }</pre>
 * Parties are short-lived: nothing of them is handed over between mods. Answers never wait; a provider that throws is
 * skipped, logged once. Server thread.
 */
public final class Parties {
    /**
     * A party as it is now: a stable id for its life (the leader can change), the leader, the members (the leader
     * first, then in the order they joined) and the names last known for them (same order).
     */
    public record Party(String id, UUID leader, List<UUID> members, List<String> names) {
        public Party {
            members = members == null ? List.of() : List.copyOf(members);
            names = names == null ? List.of() : List.copyOf(names);
        }

        public boolean has(UUID player) {
            return player != null && members.contains(player);
        }

        public boolean isLeader(UUID player) {
            return leader != null && leader.equals(player);
        }

        /** The name last known for a member, or "". */
        public String nameOf(UUID player) {
            int i = members.indexOf(player);
            return i >= 0 && i < names.size() ? names.get(i) : "";
        }
    }

    private record Entry(ResourceLocation id, PartyProvider provider) {}

    private static volatile Entry provider;
    private static final List<Consumer<UUID>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean warned;

    private Parties() {}

    /** Registers the parties (one per server: a later registration replaces an earlier one). At mod construction. */
    public static void register(ResourceLocation id, PartyProvider p) {
        if (id == null || p == null) return;
        Entry before = provider;
        provider = new Entry(id, p);
        if (before != null && !before.id.equals(id)) Camafy.LOGGER.warn("[Camafy] parties: {} replaces {} as the parties", id, before.id);
    }

    /** Whether a mod keeps the parties on this server. */
    public static boolean available() {
        return provider != null;
    }

    /** The provider's id ({@code camasocial:parties}), or null. */
    @Nullable
    public static ResourceLocation providerId() {
        Entry e = provider;
        return e == null ? null : e.id;
    }

    /** The party {@code player} is in, or null (none, or no provider). */
    @Nullable
    public static Party partyOf(UUID player) {
        Entry e = provider;
        if (e == null || player == null) return null;
        try {
            Party p = e.provider.partyOf(player);
            return p != null && p.has(player) ? p : null;
        } catch (RuntimeException ex) {
            fail(e, ex);
            return null;
        }
    }

    /** The members of {@code player}'s party ({@code player} among them), or an empty list. */
    public static List<UUID> membersOf(UUID player) {
        Party p = partyOf(player);
        return p == null ? List.of() : p.members();
    }

    /** The leader of {@code player}'s party, or null. */
    @Nullable
    public static UUID leaderOf(UUID player) {
        Party p = partyOf(player);
        return p == null ? null : p.leader();
    }

    /** Whether {@code a} and {@code b} are in one party. */
    public static boolean sameParty(UUID a, UUID b) {
        Party p = partyOf(a);
        return p != null && p.has(b);
    }

    /**
     * A party pull would take {@code member} away from a match, a queue or a lobby they are in (0.1.134): instead of
     * moving them, the provider asks them, with choices to click (CamaCraft Social: "Bob (your party's leader)
     * {@code what}. [Leave this game and follow] [Stay here] [Leave the party]", lapsing after a while as a stay). When
     * the member chooses to follow, the provider takes them out of their match the host's own way
     * ({@code MatchPolicies.leaveMatch}) and, once they are out, runs {@code onFollow} on the server thread: the caller's
     * pull of that one member. {@code what} says where the leader went, after the leader's name ("joined Bed Wars",
     * "went to test1"). Returns whether the member was asked; false without a provider, or for a member the provider
     * won't ask (then the caller leaves the member where they are, as before). Never for a player a rule holds (a
     * jail): ask {@code MatchPolicies.mayUse} first. Server thread.
     * <pre>{@code
     * if (MatchPolicies.inMatch(m) || MatchPolicies.inQueue(m)) {
     *     Parties.offerFollow(m, leader, "joined " + gameName, () -> pull(m));   // asked; pulled only on Follow
     *     continue;
     * }
     * }</pre>
     */
    public static boolean offerFollow(net.minecraft.server.level.ServerPlayer member, UUID leader, String what, Runnable onFollow) {
        Entry e = provider;
        if (e == null || member == null || leader == null || onFollow == null) return false;
        try {
            return e.provider.offerFollow(member, leader, what == null ? "" : what, onFollow);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return false;
        }
    }

    /** Hears that a player's party changed: joined, left, a new leader, disbanded (on the server thread). */
    public static void listen(Consumer<UUID> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    /** For the provider: {@code player}'s party changed, here or on another server. Any thread. */
    public static void changed(UUID player) {
        if (player == null || LISTENERS.isEmpty()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        Runnable tell = () -> {
            for (Consumer<UUID> l : LISTENERS) {
                try {
                    l.accept(player);
                } catch (RuntimeException ex) {
                    Camafy.LOGGER.warn("[Camafy] parties: a listener failed: {}", ex.toString());
                }
            }
        };
        if (server != null && !server.isSameThread()) server.execute(tell);
        else tell.run();
    }

    private static void fail(Entry e, RuntimeException ex) {
        if (warned) return;
        warned = true;
        Camafy.LOGGER.warn("[Camafy] parties: {} failed and is skipped (logged once): {}", e.id, ex.toString());
    }
}
