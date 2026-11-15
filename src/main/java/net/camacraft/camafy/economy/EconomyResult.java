package net.camacraft.camafy.economy;

/**
 * The answer to a read or a change of a balance. {@code balance} is the account's balance after the call (the payer's,
 * for a transfer), or -1 where it is not known (the economy could not be reached). {@code message} says what went
 * wrong in words a player may be shown; it is empty when all went well.
 *
 * @since 0.1.96
 */
public record EconomyResult(Status status, long balance, String message) {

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
        FAILED
    }

    public EconomyResult {
        if (status == null) status = Status.FAILED;
        if (message == null) message = "";
    }

    public boolean ok() {
        return status == Status.OK;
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
}
