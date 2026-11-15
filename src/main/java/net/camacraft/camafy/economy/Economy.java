package net.camacraft.camafy.economy;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.storage.Storage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The economy hook (0.1.96): the one place mods read and change the pack's currency. An economy mod implements
 * {@link EconomyProvider} and calls {@link #register} (its constructor or common setup); every other mod asks here,
 * never the economy mod. While none is registered, Camafy's stand-in ({@link StandInEconomy}, {@code [economy] standIn})
 * keeps balances in small files, so a mod that pays or charges works before the economy mod exists; it stands down the
 * moment one registers.
 *
 * <pre>{@code
 * Economy.withdraw(player.getUUID(), 250, EconomyReason.of("gamestart", "gamestart:unlock", "bedwars perk feather_fall"))
 *         .thenAccept(r -> server.execute(() -> { if (r.ok()) grant(); else tell(r); }));
 * }</pre>
 *
 * <p>Every call returns a future that always completes with an {@link EconomyResult} (an exception or a null answer of
 * the provider becomes {@link EconomyResult.Status#FAILED}); it may complete on any thread, so go back to the server
 * thread ({@code server.execute}) before touching the world. Amounts are {@code long}s in the currency's smallest unit;
 * the checks every provider can count on (amounts above zero, a reason with a mod and a key, two accounts for a
 * transfer) are made here. For what is shown and must not wait (a placeholder, a screen's line) {@link #cached} is the
 * last balance a read or a change saw; Camafy reads online players' balances again now and then
 * ({@code cacheRefreshSeconds}), at their login, and after each change.
 *
 * <p>Switch: {@code [economy] enabled} in camafy-common.toml, or {@code -Dcamafy.economy=false}: every call then answers
 * {@link EconomyResult.Status#NO_PROVIDER}.
 *
 * @since 0.1.96
 */
public final class Economy {

    private static volatile EconomyProvider registered;
    private static final Map<UUID, Long> CACHE = new ConcurrentHashMap<>();
    private static final List<BiConsumer<UUID, Long>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile long lastFailureLog;
    private static int ticks;

    private Economy() {}

    // ------------------------------------------------------------------ providers

    /**
     * Makes {@code provider} the pack's economy. The stand-in stands down; its balances stay on disk for an import
     * ({@link StandInEconomy#balances()}). A second economy mod replaces the first, with a line in the log.
     */
    public static synchronized void register(EconomyProvider provider) {
        if (provider == null) return;
        EconomyProvider before = registered;
        registered = provider;
        CACHE.clear();
        if (before != null && before != provider) {
            Camafy.LOGGER.warn("[Camafy] The economy {} replaces the economy {}: only one economy mod can be in charge", provider.id(), before.id());
        } else {
            Camafy.LOGGER.info("[Camafy] The economy is {} ({}); Camafy's stand-in stands down", provider.id(), provider.currencyPlural());
        }
    }

    /** Takes {@code provider} back (the stand-in takes over again, where it is on). False when it was not the economy. */
    public static synchronized boolean unregister(EconomyProvider provider) {
        if (provider == null || registered != provider) return false;
        registered = null;
        CACHE.clear();
        Camafy.LOGGER.info("[Camafy] The economy {} was taken back", provider.id());
        return true;
    }

    /** The economy mod that registered, or null (the stand-in's balances are then the ones in use, where it is on). */
    @Nullable
    public static EconomyProvider registered() {
        return registered;
    }

    /** The economy in use: the registered one, else the stand-in where it is on; null when there is none or the package is off. */
    @Nullable
    public static EconomyProvider provider() {
        if (!EconomyConfig.enabled()) return null;
        EconomyProvider p = registered;
        if (p != null) return p;
        return EconomyConfig.standIn() ? StandInEconomy.INSTANCE : null;
    }

    /** Whether there is an economy to ask. */
    public static boolean available() {
        return provider() != null;
    }

    /** Whether the economy in use is Camafy's stand-in. */
    public static boolean standInActive() {
        return provider() == StandInEconomy.INSTANCE;
    }

    // ------------------------------------------------------------------ the currency

    public static String currencySingular() {
        EconomyProvider p = provider();
        return p == null ? EconomyConfig.currencySingular() : p.currencySingular();
    }

    public static String currencyPlural() {
        EconomyProvider p = provider();
        return p == null ? EconomyConfig.currencyPlural() : p.currencyPlural();
    }

    /** The currency's name for this amount (one or several). */
    public static String currency(long amount) {
        return Math.abs(amount) == 1 ? currencySingular() : currencyPlural();
    }

    /** An amount as the economy writes it ({@code 1,250 coins}). */
    public static String format(long amount) {
        EconomyProvider p = provider();
        if (p == null) return StandInEconomy.INSTANCE.format(amount);
        try {
            String s = p.format(amount);
            return s == null ? String.valueOf(amount) : s;
        } catch (RuntimeException e) {
            return String.valueOf(amount);
        }
    }

    // ------------------------------------------------------------------ reads and changes

    /** The player's balance. Refreshes the cache. */
    public static CompletableFuture<EconomyResult> balance(UUID player) {
        if (player == null) return CompletableFuture.completedFuture(EconomyResult.invalid("no player"));
        return call("balance", player, p -> p.balance(player));
    }

    /** Pays the player. */
    public static CompletableFuture<EconomyResult> deposit(UUID player, long amount, EconomyReason reason) {
        String bad = check(player, amount, reason, false);
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        return changed("deposit", player, null, amount, reason, call("deposit", player, p -> p.deposit(player, amount, reason)));
    }

    /** Charges the player; refused ({@link EconomyResult.Status#INSUFFICIENT_FUNDS}) when the balance can't cover it. */
    public static CompletableFuture<EconomyResult> withdraw(UUID player, long amount, EconomyReason reason) {
        String bad = check(player, amount, reason, false);
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        return changed("withdraw", player, null, amount, reason, call("withdraw", player, p -> p.withdraw(player, amount, reason)));
    }

    /** Sets the player's balance (staff, tests). */
    public static CompletableFuture<EconomyResult> set(UUID player, long amount, EconomyReason reason) {
        String bad = check(player, amount, reason, true);
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        return changed("set", player, null, amount, reason, call("set", player, p -> p.set(player, amount, reason)));
    }

    /** Moves money from one player to another, both or neither. The result's balance is the payer's. */
    public static CompletableFuture<EconomyResult> transfer(UUID from, UUID to, long amount, EconomyReason reason) {
        String bad = check(from, amount, reason, false);
        if (bad == null && to == null) bad = "no player to pay";
        if (bad == null && from.equals(to)) bad = "a transfer needs two different players";
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        CompletableFuture<EconomyResult> out = call("transfer", from, p -> p.transfer(from, to, amount, reason));
        // the payee's balance changed too: read it again for what is shown
        return changed("transfer", from, to, amount, reason, out.whenComplete((r, e) -> {
            if (r != null && r.ok()) refresh(to);
        }));
    }

    /**
     * A change the facade made, told after it succeeded (0.1.99): {@code kind} is deposit, withdraw, set or transfer;
     * {@code other} the payee of a transfer; {@code amount} what was asked (for a set, the new balance); the result's
     * balance is the player's (the payer's for a transfer). Only changes made through this facade on this server are
     * told: an economy mod's own changes, and changes made on other servers, come through its own records.
     */
    public record Change(String kind, UUID player, @Nullable UUID other, long amount, EconomyReason reason, EconomyResult result) {}

    private static final List<Consumer<Change>> CHANGE_LISTENERS = new CopyOnWriteArrayList<>();

    /** Told (on any thread) after every successful change through the facade, with its reason. */
    public static void onChange(Consumer<Change> listener) {
        if (listener != null) CHANGE_LISTENERS.add(listener);
    }

    private static CompletableFuture<EconomyResult> changed(String kind, UUID player, @Nullable UUID other, long amount, EconomyReason reason,
                                                            CompletableFuture<EconomyResult> future) {
        if (CHANGE_LISTENERS.isEmpty()) return future;
        return future.whenComplete((r, e) -> {
            if (r == null || !r.ok()) return;
            Change c = new Change(kind, player, other, amount, reason, r);
            for (Consumer<Change> l : CHANGE_LISTENERS) {
                try {
                    l.accept(c);
                } catch (RuntimeException ex) {
                    Camafy.LOGGER.warn("[Camafy] An economy change listener failed: {}", ex.toString());
                }
            }
        });
    }

    @Nullable
    private static String check(UUID player, long amount, EconomyReason reason, boolean zeroAllowed) {
        if (player == null) return "no player";
        if (amount < 0 || (!zeroAllowed && amount == 0)) return "the amount must be above zero";
        if (reason == null || !reason.valid()) return "a change needs a reason with a mod and a key";
        return null;
    }

    private static CompletableFuture<EconomyResult> call(String what, @Nullable UUID cacheFor, Function<EconomyProvider, CompletableFuture<EconomyResult>> op) {
        EconomyProvider p = provider();
        if (p == null) return CompletableFuture.completedFuture(EconomyResult.noProvider());
        CompletableFuture<EconomyResult> future;
        try {
            future = op.apply(p);
        } catch (RuntimeException e) {
            logFailure(p, what, e);
            return CompletableFuture.completedFuture(EconomyResult.failed("the economy failed: " + e));
        }
        if (future == null) return CompletableFuture.completedFuture(EconomyResult.failed("the economy gave no answer"));
        return future.handle((r, e) -> {
            if (e != null) {
                logFailure(p, what, e);
                return EconomyResult.failed("the economy failed: " + e);
            }
            if (r == null) return EconomyResult.failed("the economy gave no answer");
            if (cacheFor != null && r.balance() >= 0 && (r.ok() || r.status() == EconomyResult.Status.INSUFFICIENT_FUNDS)) updateCached(cacheFor, r.balance());
            return r;
        });
    }

    private static void logFailure(EconomyProvider p, String what, Throwable e) {
        long now = System.currentTimeMillis();
        if (now - lastFailureLog < 10_000) return;
        lastFailureLog = now;
        Camafy.LOGGER.warn("[Camafy] The economy {} failed a {}: {}", p.id(), what, e.toString());
    }

    // ------------------------------------------------------------------ the cache, for what is shown

    /** The last balance seen for the player (a read or a change), or empty when none was seen yet. */
    public static OptionalLong cached(UUID player) {
        Long v = player == null ? null : CACHE.get(player);
        return v == null ? OptionalLong.empty() : OptionalLong.of(v);
    }

    /** {@link #cached}, or {@code fallback}. */
    public static long cachedOr(UUID player, long fallback) {
        Long v = player == null ? null : CACHE.get(player);
        return v == null ? fallback : v;
    }

    /** Reads the player's balance again, for the cache (nothing to wait for). */
    public static void refresh(UUID player) {
        if (player != null && available()) balance(player);
    }

    /** A provider tells Camafy a balance it knows changed (a trade on another server), so what is shown follows. */
    public static void updateCached(UUID player, long balance) {
        if (player == null || balance < 0) return;
        Long before = CACHE.put(player, balance);
        if (before == null || before != balance) {
            for (BiConsumer<UUID, Long> l : LISTENERS) {
                try {
                    l.accept(player, balance);
                } catch (RuntimeException e) {
                    Camafy.LOGGER.warn("[Camafy] An economy listener failed: {}", e.toString());
                }
            }
        }
    }

    /** Told (on any thread) whenever a cached balance changes. */
    public static void listen(BiConsumer<UUID, Long> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    // ------------------------------------------------------------------ wiring

    /** Called once from Camafy's constructor: the cache follows logins, the command, the stand-in's names. */
    public static void init(IEventBus forge) {
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer) return;
            StandInEconomy.NAMES.put(p.getUUID(), p.getGameProfile().getName());
            refresh(p.getUUID());
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) CACHE.remove(p.getUUID());
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END) return;
            ++ticks;
            // 0.1.98: the 0.1.96 files onto the shared storage, once (every 10 s until it is done)
            if (ticks % 200 == 40 && EconomyConfig.enabled() && registered == null) StandInEconomy.migrateOldFiles();
            int every = EconomyConfig.refreshSeconds();
            if (every <= 0 || ticks % (every * 20) != 0 || !available()) return;
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) return;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) if (!(p instanceof FakePlayer)) refresh(p.getUUID());
        });
        forge.addListener((ServerStoppedEvent e) -> CACHE.clear());
        EconomyCommand.init(forge);
        // 0.1.98: the stand-in's records on the shared storage, and a balance changed on another server shown at once
        Storage.namespace(StandInEconomy.NAMESPACE);
        Storage.namespace(StandInEconomy.META);
        Storage.listen(StandInEconomy.NAMESPACE, change -> {
            if (change.here() || !standInActive() || !StandInEconomy.onStorage()) return;
            UUID id;
            try {
                id = UUID.fromString(change.key());
            } catch (IllegalArgumentException ex) {
                return;
            }
            if (CACHE.containsKey(id)) updateCached(id, Math.max(0, change.record().getLong("balance", 0)));
        });
    }
}
