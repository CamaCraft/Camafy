package net.camacraft.camafy.economy;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The economy's live rules over every change made through {@link Economy} (0.1.135), whichever economy keeps the
 * balances: one mod registers them ({@link Economy#setControl}; CamaCraft Economy's income sources, fees and frozen
 * accounts). Without one, every change goes through as asked.
 *
 * <ul>
 * <li>{@link #refusal}: a change for this account refused right now (an account staff froze), asked for a deposit,
 *     a withdrawal and both sides of a transfer; a set (staff) is never refused.</li>
 * <li>{@link #income}: what a deposit actually pays. A deposit's {@link EconomyReason} key is its source
 *     ({@code gamestart:prison}, {@code camaeconomy:daily}); the control applies its multiplier, its daily cap and its
 *     tax and answers the amount to pay (0 pays nothing, and the result's {@link EconomyResult#amount} says 0).</li>
 * <li>{@link #paid}: told after a deposit went through, with what was asked and what was paid.</li>
 * </ul>
 * Calls come on any thread and must not wait on the server thread.
 */
public interface EconomyControl {

    /** Why a change of {@code kind} (deposit, withdraw, transfer) for the player is refused, or null. Must answer at once. */
    @Nullable
    default String refusal(UUID player, String kind, EconomyReason reason, String currency) {
        return null;
    }

    /** The amount a deposit of {@code amount} pays the player (0 or more). */
    default CompletableFuture<Long> income(UUID player, long amount, EconomyReason reason, String currency) {
        return CompletableFuture.completedFuture(amount);
    }

    /** A deposit went through: {@code asked} by the mod, {@code paid} after the rules. */
    default void paid(UUID player, long asked, long paid, EconomyReason reason, String currency) {
    }
}
