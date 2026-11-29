package net.camacraft.camafy.economy;

/**
 * The answer to a read or a change of a balance. {@code balance} is the account's balance after the call (the payer's,
 * for a transfer), or -1 where it is not known (the economy could not be reached). {@code message} says what went
 * wrong in words a player may be shown; it is empty when all went well. {@code amount} (0.1.135) is what the change
 * actually moved: for a deposit what was paid after the economy's income rules (a multiplier, a tax, a daily cap:
 * {@link EconomyControl}), which may be more or less than was asked, or 0; for the other changes what was asked; -1
 * for a read or where it is not known. A mod that tells the player what they got says {@code amount}.
 *
 * @since 0.1.96
 */
public record EconomyResult(Status status, long balance, String message, long amount) {

    public enum Status {
        /** Done. */
        OK,
        /** A withdrawal or transfer the balance can't cover: refused, nothing moved. {@code balance} is what there is. */
        INSUFFICIENT_FUNDS,
        /** An amount of zero or less (below zero for a set), too large, or a transfer to oneself: refused. */
        INVALID_AMOUNT,
        /** No economy: none is registered and the stand-in is off, or the economy package is switched off. */
        NO_PROVIDER,
        /** The economy failed (its store could not be read or written, it threw, it timed out): nothing is known to have moved. */
        FAILED,
        /** The economy refused the change for this account or this currency (an account frozen by staff, a currency that can't be earned or moved this way; 0.1.135). */
        REFUSED
    }

    public EconomyResult {
        if (status == null) status = Status.FAILED;
        if (message == null) message = "";
    }

    /** The answer without an amount (before 0.1.135). */
    public EconomyResult(Status status, long balance, String message) {
        this(status, balance, message, -1);
    }

    public boolean ok() {
        return status == Status.OK;
    }

    /** The same answer with {@code amount} as what moved (0.1.135). */
    public EconomyResult withAmount(long amount) {
        return new EconomyResult(status, balance, message, amount);
    }

    /** What moved, or {@code asked} where the answer does not say. */
    public long amountOr(long asked) {
        return amount >= 0 ? amount : asked;
    }

    public static EconomyResult ok(long balance) {
        return new EconomyResult(Status.OK, balance, "");
    }

    public static EconomyResult insufficient(long balance) {
        return new EconomyResult(Status.INSUFFICIENT_FUNDS, balance, "not enough money");
    }

    public static EconomyResult invalid(String why) {
        return new EconomyResult(Status.INVALID_AMOUNT, -1, why);
    }

    public static EconomyResult noProvider() {
        return new EconomyResult(Status.NO_PROVIDER, -1, "there is no economy on this server");
    }

    public static EconomyResult failed(String why) {
        return new EconomyResult(Status.FAILED, -1, why);
    }

    /** Refused for this account or currency, with the reason a player may be shown (0.1.135). */
    public static EconomyResult refused(String why) {
        return new EconomyResult(Status.REFUSED, -1, why);
    }
}
