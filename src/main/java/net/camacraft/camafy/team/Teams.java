package net.camacraft.camafy.team;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The registered {@link TeamProvider}s, combined. A player may belong to several teams at once (a faction, and a match
 * team while a match runs); the one that counts right now is the answer of the highest priority provider that has one
 * ({@link #of}). With no provider installed nobody has a team. A provider that throws is skipped and logged once.
 * Server thread only. Since 0.1.65.
 */
public final class Teams {
    /** Priority of a running match's teams and spectators: they beat everything while the match lasts. */
    public static final int PRIORITY_MATCH = 100;
    /** Priority of factions. */
    public static final int PRIORITY_FACTION = 10;
    /** Priority of lobby parties: below factions (a player in both talks with the faction outside a match). */
    public static final int PRIORITY_PARTY = 5;

    private record Entry(ResourceLocation id, int priority, TeamProvider provider) {}

    private static final List<Entry> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final List<Consumer<ServerPlayer>> LISTENERS = new CopyOnWriteArrayList<>();

    private Teams() {}

    /** Registers (or replaces, for the same id) a provider; higher priority wins in {@link #of}. */
    public static void register(ResourceLocation id, int priority, TeamProvider provider) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(provider, "provider");
        PROVIDERS.removeIf(e -> e.id.equals(id));
        PROVIDERS.add(new Entry(id, priority, provider));
        PROVIDERS.sort(Comparator.comparingInt((Entry e) -> e.priority).reversed());
    }

    public static void unregister(ResourceLocation id) {
        PROVIDERS.removeIf(e -> e.id.equals(id));
    }

    /** Whether any provider is installed. */
    public static boolean any() {
        return !PROVIDERS.isEmpty();
    }

    /**
     * The team that counts for {@code player} right now (a match team over a faction), or null. A provider that
     * {@linkplain TeamProvider#masks masks} the player ends the search with its own answer, none included (a player in a
     * free-for-all match has no team there, whatever their faction).
     */
    @Nullable
    public static Team of(ServerPlayer player) {
        if (player == null) return null;
        for (Entry e : PROVIDERS) {
            Team t = ask(e, player);
            if (t != null) return t;
            if (masks(e, player)) return null;
        }
        return null;
    }

    /** Whether a provider holds {@code player} in a state that hides lower priorities ({@link TeamProvider#masks}). */
    public static boolean masked(ServerPlayer player) {
        if (player == null) return false;
        for (Entry e : PROVIDERS) {
            if (ask(e, player) != null) return false;
            if (masks(e, player)) return true;
        }
        return false;
    }

    /** {@code player}'s team of one kind (their faction while they play a match, say), or null. */
    @Nullable
    public static Team of(ServerPlayer player, TeamKind kind) {
        if (player == null) return null;
        for (Entry e : PROVIDERS) {
            Team t = ask(e, player);
            if (t != null && t.kind() == kind) return t;
        }
        return null;
    }

    /** Every team {@code player} is in, the one that counts first. */
    public static List<Team> all(ServerPlayer player) {
        List<Team> out = new ArrayList<>(2);
        if (player == null) return out;
        for (Entry e : PROVIDERS) {
            Team t = ask(e, player);
            if (t != null) out.add(t);
        }
        return out;
    }

    /** Whether both players' teams that count right now are the same team. */
    public static boolean sameTeam(ServerPlayer a, ServerPlayer b) {
        Team ta = of(a);
        return ta != null && ta.equals(of(b));
    }

    /** The online players of {@code team}, as its provider lists them; empty when its provider is gone. */
    public static Collection<ServerPlayer> onlineMembers(MinecraftServer server, Team team) {
        if (server == null || team == null) return List.of();
        for (Entry e : PROVIDERS) {
            if (!e.id.equals(team.provider())) continue;
            try {
                Collection<ServerPlayer> members = e.provider.onlineMembers(server, team);
                return members == null ? List.of() : members;
            } catch (Throwable t) {
                fail(e.id, "onlineMembers", t);
                return List.of();
            }
        }
        return List.of();
    }

    /** Called by a provider whenever {@code player}'s membership may have changed (joined, left, kicked, match start/end). */
    public static void changed(ServerPlayer player) {
        if (player == null) return;
        for (Consumer<ServerPlayer> l : LISTENERS) {
            try {
                l.accept(player);
            } catch (Throwable t) {
                LogOnce.error(Camafy.LOGGER, "camafy-teams-listener-" + l.getClass().getName(),
                        "[Camafy] a team change listener ({}) threw; it is skipped for this change", l.getClass().getName(), t);
            }
        }
    }

    /** {@link #changed(ServerPlayer)} for a player who may be offline (nothing happens then). */
    public static void changed(MinecraftServer server, UUID player) {
        if (server == null || player == null) return;
        ServerPlayer p = server.getPlayerList().getPlayer(player);
        if (p != null) changed(p);
    }

    /** Called with a player whenever a provider reports their membership changed. */
    public static void listen(Consumer<ServerPlayer> listener) {
        LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    @Nullable
    private static Team ask(Entry e, ServerPlayer player) {
        try {
            return e.provider.teamOf(player);
        } catch (Throwable t) {
            fail(e.id, "teamOf", t);
            return null;
        }
    }

    private static boolean masks(Entry e, ServerPlayer player) {
        try {
            return e.provider.masks(player);
        } catch (Throwable t) {
            fail(e.id, "masks", t);
            return false;
        }
    }

    private static void fail(ResourceLocation id, String what, Throwable t) {
        LogOnce.error(Camafy.LOGGER, "camafy-team-provider-" + id + "-" + what,
                "[Camafy] team provider {} threw in {}; it is skipped (logged once)", id, what, t);
    }
}
