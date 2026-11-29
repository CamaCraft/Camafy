package net.camacraft.camafy.economy;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * An economy: the currency players earn, trade and spend across the pack, implemented by an economy mod and
 * registered with {@link Economy#register}. Camafy's own stand-in ({@link StandInEconomy}) is used while none is.
 *
 * <p>Every call is asynchronous: the store may be a database several servers share, and nothing may wait for it on
 * the server thread. A future may complete on any thread, and must complete (with a {@link EconomyResult}, never
 * exceptionally where it can be helped: Camafy turns an exception into {@link EconomyResult.Status#FAILED}). Amounts are
 * {@code long}s in the currency's smallest unit. A withdrawal or transfer the balance can't cover is refused
 * ({@link EconomyResult.Status#INSUFFICIENT_FUNDS}), never taken below zero. Every change carries an
 * {@link EconomyReason} for the provider's log. Camafy checks amounts and reasons before a call reaches the provider:
 * a deposit, withdrawal and transfer get an amount above zero, a set an amount of zero or more, a transfer two
 * different accounts, and every change a reason with a mod and a key.
 *
 * <p>An account that does not exist yet has a balance of zero: a provider makes it on its first deposit.
 *
 * @since 0.1.96
 */
public interface EconomyProvider {

    /** A short id for logs and {@code /camafy money}: the mod id, or {@code <modid>:<name>}. */
    String id();

    /** The currency's name for one ({@code coin}). */
    String currencySingular();

    /** The currency's name for several ({@code coins}). */
    String currencyPlural();

    /** An amount as players read it: {@code 1,250 coins} by default. */
    default String format(long amount) {
        return String.format(Locale.ROOT, "%,d", amount) + " " + (Math.abs(amount) == 1 ? currencySingular() : currencyPlural());
    }

    /** The player's balance ({@link EconomyResult#balance()}). */
    CompletableFuture<EconomyResult> balance(UUID player);

    /** Adds to the player's balance. */
    CompletableFuture<EconomyResult> deposit(UUID player, long amount, EconomyReason reason);

    /** Takes from the player's balance, or refuses when it can't cover the amount. */
    CompletableFuture<EconomyResult> withdraw(UUID player, long amount, EconomyReason reason);

    /** Sets the player's balance (staff). */
    CompletableFuture<EconomyResult> set(UUID player, long amount, EconomyReason reason);

    /**
     * Moves money from one player to another as one change: both happen or neither does. Refused when the payer's
     * balance can't cover it. The result's balance is the payer's.
     */
    CompletableFuture<EconomyResult> transfer(UUID from, UUID to, long amount, EconomyReason reason);

    /** One place of {@link #top}: the player, the name the economy knows them by (may be empty) and their balance. */
    record Rank(UUID player, String name, long balance) {}

    /**
     * The {@code limit} richest accounts, richest first (0.1.134; a leaderboard, a reward for the top of the month).
     * An economy that can't rank its accounts answers an empty list, the default.
     */
    default CompletableFuture<java.util.List<Rank>> top(int limit) {
        return CompletableFuture.completedFuture(java.util.List.of());
    }

    // ------------------------------------------------------------------ currencies (0.1.135)

    /**
     * The id of the economy's own currency, the one every call without a currency means ({@code craftcoins}): lower
     * case letters, digits and {@code _}. By default the plural name made into an id.
     */
    default String mainCurrency() {
        String id = currencyPlural().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        return id.isEmpty() ? "coins" : id;
    }

    /** Whether the economy keeps this currency now ({@code camacoins} only while its ledger is switched on). The main one always. */
    default boolean hasCurrency(String currency) {
        return mainCurrency().equals(currency);
    }

    /** Every currency it keeps now, the main one first. */
    default java.util.List<String> currencies() {
        return java.util.List.of(mainCurrency());
    }

    default String currencySingular(String currency) {
        return currencySingular();
    }

    default String currencyPlural(String currency) {
        return currencyPlural();
    }

    /** An amount of a currency as players read it. */
    default String format(long amount, String currency) {
        if (mainCurrency().equals(currency)) return format(amount);
        return String.format(Locale.ROOT, "%,d", amount) + " " + (Math.abs(amount) == 1 ? currencySingular(currency) : currencyPlural(currency));
    }

    /*
     * The calls with a currency. Camafy hands the provider a currency it said it keeps ({@link #hasCurrency}), never
     * the main one (that goes to the calls above), so an economy with one currency needs none of these.
     */

    default CompletableFuture<EconomyResult> balance(UUID player, String currency) {
        return CompletableFuture.completedFuture(EconomyResult.refused("there is no currency " + currency));
    }

    default CompletableFuture<EconomyResult> deposit(UUID player, long amount, EconomyReason reason, String currency) {
        return CompletableFuture.completedFuture(EconomyResult.refused("there is no currency " + currency));
    }

    default CompletableFuture<EconomyResult> withdraw(UUID player, long amount, EconomyReason reason, String currency) {
        return CompletableFuture.completedFuture(EconomyResult.refused("there is no currency " + currency));
    }

    default CompletableFuture<EconomyResult> set(UUID player, long amount, EconomyReason reason, String currency) {
        return CompletableFuture.completedFuture(EconomyResult.refused("there is no currency " + currency));
    }

    default CompletableFuture<EconomyResult> transfer(UUID from, UUID to, long amount, EconomyReason reason, String currency) {
        return CompletableFuture.completedFuture(EconomyResult.refused("there is no currency " + currency));
    }
}
