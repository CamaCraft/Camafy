package net.camacraft.camafy.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Badges on players' profiles (0.1.140), as {@link Friends} is for friends: one mod keeps them ({@link BadgeProvider}:
 * CamaCraft Social, network-wide on the shared storage, with the definitions in its {@code camasocial-badges.json} and the
 * rules that award them) and every other mod asks here: Game Start's profile shows them, a game file gives one. With no
 * provider registered {@link #available()} is false, nobody holds anything and a give does nothing.
 * <pre>{@code
 * if (Badges.available()) {
 *     Badges.Holdings h = Badges.cached(player.getUUID());          // online here: never waits
 *     Badges.of(uuid).thenAccept(held -> show(held));                  // anyone, offline too
 *     Badges.give(uuid, "deep_delver", "game undercroft");             // a game's own badge
 * }
 * Badges.listen(id -> refresh(id));       // a player's badges or showcase changed, here or on another server
 * Badges.registerView((viewer, whose, name) -> openProfileOnTheBadgesTab(viewer, whose, name));
 * }</pre>
 * A provider that throws is skipped, logged once. Library code: nothing happens until a mod registers a provider.
 *
 * @since 0.1.140
 */
public final class Badges {

    /**
     * One badge as a server owner defined it. {@code icon} is an item id ({@code "minecraft:dragon_head"}), or an object a
     * Camafy screen takes as a picture ({@code {"texture": ...}} or {@code {"url": ...}}): read only. {@code symbol} is the
     * one character shown beside a name in text, {@code color} its colour (0xRRGGBB). {@code how} says how it is earned,
     * for a player who doesn't hold it ("" for a hidden one). {@code rarity} is a word for the profile (common to legendary).
     */
    public record Badge(String id, String name, String description, String how, String symbol, int color, String rarity,
                        JsonElement icon, boolean hidden, boolean announce) {
        public Badge {
            id = id == null ? "" : id;
            name = name == null || name.isEmpty() ? id : name;
            description = description == null ? "" : description;
            how = how == null ? "" : how;
            symbol = symbol == null || symbol.isEmpty() ? "✦" : symbol;
            rarity = rarity == null || rarity.isEmpty() ? "common" : rarity;
            icon = icon == null ? new JsonPrimitive("minecraft:paper") : icon;
        }

        /** The icon as an item id, or null when it is a picture. */
        @Nullable
        public String iconItem() {
            return icon.isJsonPrimitive() ? icon.getAsString() : null;
        }
    }

    /** A badge a player holds: since when (epoch milliseconds) and who or what gave it. */
    public record Held(String id, long at, String by) {}

    /** What a player holds, oldest first, and the badge they show beside their name (null: none). */
    public record Holdings(UUID player, List<Held> held, @Nullable String showcase) {
        public Holdings {
            held = held == null ? List.of() : List.copyOf(held);
        }

        public static Holdings none(UUID player) {
            return new Holdings(player, List.of(), null);
        }

        public boolean has(String id) {
            return get(id) != null;
        }

        @Nullable
        public Held get(String id) {
            if (id == null) return null;
            for (Held h : held) if (h.id().equals(id)) return h;
            return null;
        }
    }

    /** How many players hold each badge, and how many have ever joined (0 when not known). */
    public record Stats(long players, Map<String, Long> holders) {
        public Stats {
            holders = holders == null ? Map.of() : Map.copyOf(holders);
        }

        public static final Stats NONE = new Stats(0, Map.of());

        public long holders(String id) {
            Long n = holders.get(id);
            return n == null ? 0 : Math.max(0, n);
        }

        /** The share of players who hold it (0 to 1), or -1 when the number of players isn't known. */
        public double share(String id) {
            if (players <= 0) return -1;
            return Math.min(1.0, holders(id) / (double) players);
        }
    }

    /** What a give, take or showcase did: {@code changed} is false when there was nothing to do (already held, say). */
    public record Result(boolean ok, boolean changed, String message) {
        public static Result failed(String message) {
            return new Result(false, false, message);
        }
    }

    /** How a counter changes: by {@code n}, to {@code n}, or to at least {@code n} (a level reached). */
    public enum Count { ADD, SET, AT_LEAST }

    /** Opens a player's badges for a viewer (Game Start: its profile on the Badges tab). */
    @FunctionalInterface
    public interface Viewer {
        /** False when it can't show them to this viewer (screens off, a client that can't show them). */
        boolean open(ServerPlayer viewer, UUID whose, String name);
    }

    private record Entry(ResourceLocation id, BadgeProvider provider) {}

    private static volatile Entry provider;
    private static volatile Viewer viewer;
    private static final List<Consumer<UUID>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean warned;

    private Badges() {}

    /** Registers the badge keeper (one per server: a later registration replaces an earlier one). At mod construction. */
    public static void register(ResourceLocation id, BadgeProvider p) {
        if (id == null || p == null) return;
        Entry before = provider;
        provider = new Entry(id, p);
        if (before != null && !before.id.equals(id)) Camafy.LOGGER.warn("[Camafy] badges: {} replaces {} as the badge keeper", id, before.id);
    }

    /** Whether a mod keeps badges on this server. */
    public static boolean available() {
        return provider != null;
    }

    @Nullable
    public static ResourceLocation providerId() {
        Entry e = provider;
        return e == null ? null : e.id;
    }

    /** Every badge this server knows, in the order a profile shows them. */
    public static List<Badge> badges() {
        Entry e = provider;
        if (e == null) return List.of();
        try {
            List<Badge> b = e.provider.badges();
            return b == null ? List.of() : b;
        } catch (RuntimeException ex) {
            fail(e, ex);
            return List.of();
        }
    }

    @Nullable
    public static Badge badge(String id) {
        if (id == null) return null;
        for (Badge b : badges()) if (b.id().equals(id)) return b;
        return null;
    }

    /** What a player holds (an offline player's too). Never completes exceptionally; nothing without a provider. */
    public static CompletableFuture<Holdings> of(UUID player) {
        Entry e = provider;
        if (e == null || player == null) return CompletableFuture.completedFuture(Holdings.none(player));
        try {
            CompletableFuture<Holdings> f = e.provider.of(player);
            return f == null ? CompletableFuture.completedFuture(Holdings.none(player)) : f.exceptionally(t -> Holdings.none(player));
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(Holdings.none(player));
        }
    }

    /** What a player online here holds, as last read: never waits; null when it isn't held here. */
    @Nullable
    public static Holdings cached(UUID player) {
        Entry e = provider;
        if (e == null || player == null) return null;
        try {
            return e.provider.cached(player);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return null;
        }
    }

    /** Gives a badge; {@code by} says who or what (a staff name, "game undercroft"). Never completes exceptionally. */
    public static CompletableFuture<Result> give(UUID player, String badge, String by) {
        Entry e = provider;
        if (e == null) return CompletableFuture.completedFuture(Result.failed("no mod keeps badges on this server"));
        if (player == null || badge == null) return CompletableFuture.completedFuture(Result.failed("no player or no badge"));
        try {
            CompletableFuture<Result> f = e.provider.give(player, badge, by == null ? "" : by);
            return f == null ? CompletableFuture.completedFuture(Result.failed("no answer")) : f.exceptionally(t -> Result.failed(String.valueOf(t)));
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(Result.failed(ex.toString()));
        }
    }

    /** Takes a badge back. Never completes exceptionally. */
    public static CompletableFuture<Result> take(UUID player, String badge, String by) {
        Entry e = provider;
        if (e == null) return CompletableFuture.completedFuture(Result.failed("no mod keeps badges on this server"));
        if (player == null || badge == null) return CompletableFuture.completedFuture(Result.failed("no player or no badge"));
        try {
            CompletableFuture<Result> f = e.provider.take(player, badge, by == null ? "" : by);
            return f == null ? CompletableFuture.completedFuture(Result.failed("no answer")) : f.exceptionally(t -> Result.failed(String.valueOf(t)));
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(Result.failed(ex.toString()));
        }
    }

    /** Sets the badge shown beside a player's name (null: none). Never completes exceptionally. */
    public static CompletableFuture<Result> showcase(UUID player, @Nullable String badge) {
        Entry e = provider;
        if (e == null) return CompletableFuture.completedFuture(Result.failed("no mod keeps badges on this server"));
        if (player == null) return CompletableFuture.completedFuture(Result.failed("no player"));
        try {
            CompletableFuture<Result> f = e.provider.showcase(player, badge);
            return f == null ? CompletableFuture.completedFuture(Result.failed("no answer")) : f.exceptionally(t -> Result.failed(String.valueOf(t)));
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(Result.failed(ex.toString()));
        }
    }

    /**
     * Changes one of a player's counters ({@code purchases}, {@code votes}, {@code minigame_level}); badges whose rule
     * counts it come with it. Game Start raises {@code minigame_level} to the level a player reaches in any minigame
     * ({@link Count#AT_LEAST}). Never completes exceptionally.
     */
    public static CompletableFuture<Result> count(UUID player, String counter, Count how, long n, String by) {
        Entry e = provider;
        if (e == null) return CompletableFuture.completedFuture(Result.failed("no mod keeps badges on this server"));
        if (player == null || counter == null || how == null) return CompletableFuture.completedFuture(Result.failed("no player or no counter"));
        try {
            CompletableFuture<Result> f = e.provider.count(player, counter, how, n, by == null ? "" : by);
            return f == null ? CompletableFuture.completedFuture(Result.failed("no answer")) : f.exceptionally(t -> Result.failed(String.valueOf(t)));
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(Result.failed(ex.toString()));
        }
    }

    /** A player's counter: 0 when never counted, -1 when it can't be read or nothing keeps badges. */
    public static CompletableFuture<Long> counter(UUID player, String counter) {
        Entry e = provider;
        if (e == null || player == null || counter == null) return CompletableFuture.completedFuture(-1L);
        try {
            CompletableFuture<Long> f = e.provider.counter(player, counter);
            return f == null ? CompletableFuture.completedFuture(-1L) : f.exceptionally(t -> -1L);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(-1L);
        }
    }

    /** How many hold each badge and how many have ever joined (may be a moment old). Never completes exceptionally. */
    public static CompletableFuture<Stats> stats() {
        Entry e = provider;
        if (e == null) return CompletableFuture.completedFuture(Stats.NONE);
        try {
            CompletableFuture<Stats> f = e.provider.stats();
            return f == null ? CompletableFuture.completedFuture(Stats.NONE) : f.exceptionally(t -> Stats.NONE);
        } catch (RuntimeException ex) {
            fail(e, ex);
            return CompletableFuture.completedFuture(Stats.NONE);
        }
    }

    // ------------------------------------------------------------------ the view

    /** Registers what shows a player's badges (one per server; Game Start's profile). At mod construction. */
    public static void registerView(Viewer v) {
        viewer = v;
    }

    public static boolean hasView() {
        return viewer != null;
    }

    /** Shows {@code whose} badges to {@code viewer}; false when no view is registered or it can't show them. Server thread. */
    public static boolean openView(ServerPlayer viewer, UUID whose, String name) {
        Viewer v = Badges.viewer;
        if (v == null || viewer == null || whose == null) return false;
        try {
            return v.open(viewer, whose, name == null ? "" : name);
        } catch (RuntimeException ex) {
            Camafy.LOGGER.warn("[Camafy] badges: the badge view failed: {}", ex.toString());
            return false;
        }
    }

    // ------------------------------------------------------------------ changes

    /** Hears that a player's badges or showcase changed, here or on another server (on the server thread). */
    public static void listen(Consumer<UUID> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    /** For the provider: {@code player}'s badges or showcase changed. Any thread. */
    public static void changed(UUID player) {
        if (player == null || LISTENERS.isEmpty()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        Runnable tell = () -> {
            for (Consumer<UUID> l : LISTENERS) {
                try {
                    l.accept(player);
                } catch (RuntimeException ex) {
                    Camafy.LOGGER.warn("[Camafy] badges: a listener failed: {}", ex.toString());
                }
            }
        };
        if (server != null && !server.isSameThread()) server.execute(tell);
        else tell.run();
    }

    private static void fail(Entry e, RuntimeException ex) {
        if (warned) return;
        warned = true;
        Camafy.LOGGER.warn("[Camafy] badges: {} failed and is skipped (logged once): {}", e.id, ex.toString());
    }
}
