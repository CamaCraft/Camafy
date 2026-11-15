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
}
