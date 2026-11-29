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
    private static volatile EconomyControl control;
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

    // ------------------------------------------------------------------ currencies (0.1.135)

    /**
     * The id of the economy's own currency ({@code craftcoins}); what an empty currency, and every call without one,
     * means. The stand-in's is its plural name made into an id.
     */
    public static String mainCurrency() {
        EconomyProvider p = provider();
        try {
            return p == null ? StandInEconomy.INSTANCE.mainCurrency() : Price.normalize(p.mainCurrency());
        } catch (RuntimeException e) {
            return "coins";
        }
    }

    /** Whether {@code currency} ({@code ""}, null or the main id) is the economy's own. */
    public static boolean isMain(@Nullable String currency) {
        String c = Price.normalize(currency);
        return c.isEmpty() || c.equals(mainCurrency());
    }

    /** Whether the economy keeps {@code currency} now (the main one whenever there is an economy). */
    public static boolean hasCurrency(@Nullable String currency) {
        EconomyProvider p = provider();
        if (p == null) return false;
        if (isMain(currency)) return true;
        try {
            return p.hasCurrency(Price.normalize(currency));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The currencies the economy keeps now, the main one first. */
    public static List<String> currencies() {
        EconomyProvider p = provider();
        if (p == null) return List.of();
        try {
            List<String> c = p.currencies();
            return c == null || c.isEmpty() ? List.of(mainCurrency()) : c;
        } catch (RuntimeException e) {
            return List.of(mainCurrency());
        }
    }

    public static String currencySingular(@Nullable String currency) {
        EconomyProvider p = provider();
        if (p == null || isMain(currency)) return currencySingular();
        try {
            return p.currencySingular(Price.normalize(currency));
        } catch (RuntimeException e) {
            return Price.normalize(currency);
        }
    }

    public static String currencyPlural(@Nullable String currency) {
        EconomyProvider p = provider();
        if (p == null || isMain(currency)) return currencyPlural();
        try {
            return p.currencyPlural(Price.normalize(currency));
        } catch (RuntimeException e) {
            return Price.normalize(currency);
        }
    }

    /** An amount of a currency as the economy writes it ({@code 40 CamaCoins}). */
    public static String format(long amount, @Nullable String currency) {
        if (isMain(currency)) return format(amount);
        EconomyProvider p = provider();
        String c = Price.normalize(currency);
        if (p == null) return String.format(java.util.Locale.ROOT, "%,d", amount) + " " + c;
        try {
            String s = p.format(amount, c);
            return s == null ? amount + " " + c : s;
        } catch (RuntimeException e) {
            return amount + " " + c;
        }
    }

    // ------------------------------------------------------------------ the economy's live rules (0.1.135)

    /** Makes {@code c} the rules over every change ({@link EconomyControl}); null takes them away. */
    public static void setControl(@Nullable EconomyControl c) {
        control = c;
    }

    @Nullable
    public static EconomyControl control() {
        return control;
    }

    @Nullable
    private static String refusal(UUID player, String kind, EconomyReason reason, String currency) {
        EconomyControl c = control;
        if (c == null) return null;
        try {
            return c.refusal(player, kind, reason, currency);
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] The economy's rules failed to answer for a {}: {}", kind, e.toString());
            return null;
        }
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

    /**
     * The {@code limit} (1 to 100) richest accounts, richest first (0.1.134): an empty list without an economy, from an
     * economy that can't rank its accounts, or when it fails. Never completes exceptionally; any thread.
     */
    public static CompletableFuture<List<EconomyProvider.Rank>> top(int limit) {
        EconomyProvider p = provider();
        if (p == null) return CompletableFuture.completedFuture(List.of());
        int n = Math.max(1, Math.min(100, limit));
        CompletableFuture<List<EconomyProvider.Rank>> f;
        try {
            f = p.top(n);
        } catch (RuntimeException e) {
            logFailure(p, "top", e);
            return CompletableFuture.completedFuture(List.of());
        }
        if (f == null) return CompletableFuture.completedFuture(List.of());
        return f.handle((r, e) -> {
            if (e != null) {
                logFailure(p, "top", e);
                return List.of();
            }
            return r == null ? List.<EconomyProvider.Rank>of() : (r.size() > n ? List.copyOf(r.subList(0, n)) : r);
        });
    }

    /** The player's balance. Refreshes the cache. */
    public static CompletableFuture<EconomyResult> balance(UUID player) {
        return balance(player, "");
    }

    /** The player's balance in {@code currency} (0.1.135; {@code ""}: the economy's own, which refreshes the cache). */
    public static CompletableFuture<EconomyResult> balance(UUID player, @Nullable String currency) {
        if (player == null) return CompletableFuture.completedFuture(EconomyResult.invalid("no player"));
        if (isMain(currency)) return call("balance", player, p -> p.balance(player));
        String c = Price.normalize(currency);
        if (!hasCurrency(c)) return CompletableFuture.completedFuture(EconomyResult.refused(unknown(c)));
        return call("balance", null, p -> p.balance(player, c));
    }

    /** Pays the player. The result's {@link EconomyResult#amount} is what was paid after the economy's rules. */
    public static CompletableFuture<EconomyResult> deposit(UUID player, long amount, EconomyReason reason) {
        return deposit(player, amount, reason, "");
    }

    /**
     * Pays the player in {@code currency} (0.1.135). The economy's rules ({@link EconomyControl}) may refuse it, or pay
     * more, less or nothing (an event's multiplier, a daily cap, a tax): the result's {@link EconomyResult#amount} is
     * what was paid, the number to tell the player.
     */
    public static CompletableFuture<EconomyResult> deposit(UUID player, long amount, EconomyReason reason, @Nullable String currency) {
        String bad = check(player, amount, reason, false);
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        String c = Price.normalize(currency);
        boolean main = isMain(c);
        if (!main && !hasCurrency(c)) return CompletableFuture.completedFuture(EconomyResult.refused(unknown(c)));
        String no = refusal(player, "deposit", reason, main ? "" : c);
        if (no != null) return CompletableFuture.completedFuture(EconomyResult.refused(no));
        EconomyControl ctl = control;
        CompletableFuture<Long> adjusted;
        if (ctl == null) {
            adjusted = CompletableFuture.completedFuture(amount);
        } else {
            try {
                adjusted = ctl.income(player, amount, reason, main ? "" : c);
                if (adjusted == null) adjusted = CompletableFuture.completedFuture(amount);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] The economy's income rules failed: {}", e.toString());
                adjusted = CompletableFuture.completedFuture(amount);
            }
            adjusted = adjusted.handle((v, e) -> e != null || v == null ? amount : Math.max(0, v));
        }
        return adjusted.thenCompose(pay -> {
            if (pay <= 0) {
                // the rules pay nothing: the balance as it is, and 0 paid
                return balance(player, main ? "" : c).thenApply(b -> b.ok() ? EconomyResult.ok(b.balance()).withAmount(0) : b.withAmount(0));
            }
            CompletableFuture<EconomyResult> f = main ? call("deposit", player, p -> p.deposit(player, pay, reason))
                    : call("deposit", null, p -> p.deposit(player, pay, reason, c));
            return changed("deposit", player, null, pay, reason, main ? "" : c, f.thenApply(r -> {
                if (!r.ok()) return r;
                if (ctl != null) {
                    try {
                        ctl.paid(player, amount, pay, reason, main ? "" : c);
                    } catch (RuntimeException e) {
                        Camafy.LOGGER.warn("[Camafy] The economy's rules failed after a deposit: {}", e.toString());
                    }
                }
                return r.withAmount(pay);
            }));
        });
    }

    /** Charges the player; refused ({@link EconomyResult.Status#INSUFFICIENT_FUNDS}) when the balance can't cover it. */
    public static CompletableFuture<EconomyResult> withdraw(UUID player, long amount, EconomyReason reason) {
        return withdraw(player, amount, reason, "");
    }

    /** Charges the player in {@code currency} (0.1.135). */
    public static CompletableFuture<EconomyResult> withdraw(UUID player, long amount, EconomyReason reason, @Nullable String currency) {
        String bad = check(player, amount, reason, false);
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        String c = Price.normalize(currency);
        boolean main = isMain(c);
        if (!main && !hasCurrency(c)) return CompletableFuture.completedFuture(EconomyResult.refused(unknown(c)));
        String no = refusal(player, "withdraw", reason, main ? "" : c);
        if (no != null) return CompletableFuture.completedFuture(EconomyResult.refused(no));
        CompletableFuture<EconomyResult> f = main ? call("withdraw", player, p -> p.withdraw(player, amount, reason))
                : call("withdraw", null, p -> p.withdraw(player, amount, reason, c));
        return changed("withdraw", player, null, amount, reason, main ? "" : c, f.thenApply(r -> r.ok() ? r.withAmount(amount) : r));
    }

    /** Sets the player's balance (staff, tests). */
    public static CompletableFuture<EconomyResult> set(UUID player, long amount, EconomyReason reason) {
        return set(player, amount, reason, "");
    }

    /** Sets the player's balance in {@code currency} (0.1.135; staff, tests). Never refused by the rules. */
    public static CompletableFuture<EconomyResult> set(UUID player, long amount, EconomyReason reason, @Nullable String currency) {
        String bad = check(player, amount, reason, true);
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        String c = Price.normalize(currency);
        boolean main = isMain(c);
        if (!main && !hasCurrency(c)) return CompletableFuture.completedFuture(EconomyResult.refused(unknown(c)));
        CompletableFuture<EconomyResult> f = main ? call("set", player, p -> p.set(player, amount, reason))
                : call("set", null, p -> p.set(player, amount, reason, c));
        return changed("set", player, null, amount, reason, main ? "" : c, f.thenApply(r -> r.ok() ? r.withAmount(amount) : r));
    }

    /** Moves money from one player to another, both or neither. The result's balance is the payer's. */
    public static CompletableFuture<EconomyResult> transfer(UUID from, UUID to, long amount, EconomyReason reason) {
        return transfer(from, to, amount, reason, "");
    }

    /** Moves money of {@code currency} from one player to another (0.1.135); the economy may keep a currency from being moved. */
    public static CompletableFuture<EconomyResult> transfer(UUID from, UUID to, long amount, EconomyReason reason, @Nullable String currency) {
        String bad = check(from, amount, reason, false);
        if (bad == null && to == null) bad = "no player to pay";
        if (bad == null && from.equals(to)) bad = "a transfer needs two different players";
        if (bad != null) return CompletableFuture.completedFuture(EconomyResult.invalid(bad));
        String c = Price.normalize(currency);
        boolean main = isMain(c);
        if (!main && !hasCurrency(c)) return CompletableFuture.completedFuture(EconomyResult.refused(unknown(c)));
        String no = refusal(from, "transfer", reason, main ? "" : c);
        if (no == null) no = refusal(to, "transfer", reason, main ? "" : c);
        if (no != null) return CompletableFuture.completedFuture(EconomyResult.refused(no));
        CompletableFuture<EconomyResult> out = main ? call("transfer", from, p -> p.transfer(from, to, amount, reason))
                : call("transfer", null, p -> p.transfer(from, to, amount, reason, c));
        // the payee's balance changed too: read it again for what is shown
        return changed("transfer", from, to, amount, reason, main ? "" : c, out.thenApply(r -> r.ok() ? r.withAmount(amount) : r).whenComplete((r, e) -> {
            if (r != null && r.ok() && main) refresh(to);
        }));
    }

    /** Charges a price (0.1.135): {@link #withdraw} of its amount in its currency; a free price is OK at once. */
    public static CompletableFuture<EconomyResult> charge(UUID player, Price price, EconomyReason reason) {
        if (price == null || price.free()) return CompletableFuture.completedFuture(EconomyResult.ok(-1).withAmount(0));
        return withdraw(player, price.amount(), reason, price.currency());
    }

    /** Pays a price (0.1.135): {@link #deposit} of its amount in its currency. */
    public static CompletableFuture<EconomyResult> pay(UUID player, Price price, EconomyReason reason) {
        if (price == null || price.free()) return CompletableFuture.completedFuture(EconomyResult.ok(-1).withAmount(0));
        return deposit(player, price.amount(), reason, price.currency());
    }

    private static String unknown(String currency) {
        return "the economy has no currency " + (currency.isEmpty() ? "of that name" : currency) + " here";
    }

    /**
     * A change the facade made, told after it succeeded (0.1.99): {@code kind} is deposit, withdraw, set or transfer;
     * {@code other} the payee of a transfer; {@code amount} what was asked (for a set, the new balance); the result's
     * balance is the player's (the payer's for a transfer). Only changes made through this facade on this server are
     * told: an economy mod's own changes, and changes made on other servers, come through its own records.
     */
    public record Change(String kind, UUID player, @Nullable UUID other, long amount, EconomyReason reason, EconomyResult result, String currency) {
        public Change {
            currency = currency == null ? "" : currency;
        }

        /** A change of the economy's own currency (before 0.1.135). */
        public Change(String kind, UUID player, @Nullable UUID other, long amount, EconomyReason reason, EconomyResult result) {
            this(kind, player, other, amount, reason, result, "");
        }
    }

    private static final List<Consumer<Change>> CHANGE_LISTENERS = new CopyOnWriteArrayList<>();

    /** Told (on any thread) after every successful change through the facade, with its reason. */
    public static void onChange(Consumer<Change> listener) {
        if (listener != null) CHANGE_LISTENERS.add(listener);
    }

    private static CompletableFuture<EconomyResult> changed(String kind, UUID player, @Nullable UUID other, long amount, EconomyReason reason,
                                                            String currency, CompletableFuture<EconomyResult> future) {
        if (CHANGE_LISTENERS.isEmpty()) return future;
        return future.whenComplete((r, e) -> {
            if (r == null || !r.ok()) return;
            Change c = new Change(kind, player, other, amount, reason, r, isMain(currency) ? "" : Price.normalize(currency));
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
