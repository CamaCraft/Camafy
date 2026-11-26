package net.camacraft.camafy.protection;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * A player's protection beginning or ending ({@link LoginProtection}), posted on Forge's event bus on the server
 * thread. A mod with protection rules of its own (a game's spawn protection) listens here instead of keeping its own.
 *
 * @since 0.1.129
 */
public abstract class LoginProtectionEvent extends Event {
    private final ServerPlayer player;
    private final LoginProtection.Cause cause;

    protected LoginProtectionEvent(ServerPlayer player, LoginProtection.Cause cause) {
        this.player = player;
        this.cause = cause;
    }

    public ServerPlayer getPlayer() {
        return player;
    }

    public LoginProtection.Cause getCause() {
        return cause;
    }

    /** A protection is about to begin. Cancelled: it doesn't (the player is as unprotected as without Camafy). */
    @Cancelable
    public static class Start extends LoginProtectionEvent {
        private final int maxTicks;

        public Start(ServerPlayer player, LoginProtection.Cause cause, int maxTicks) {
            super(player, cause);
            this.maxTicks = maxTicks;
        }

        /** The most it may last, in ticks of 50 ms (counted by the clock, not the server's ticks). */
        public int getMaxTicks() {
            return maxTicks;
        }
    }

    /** A protection has ended (the player may be hurt again from now on, or has left or died). */
    public static class End extends LoginProtectionEvent {
        private final LoginProtection.Reason reason;
        private final String detail;
        private final long millis;
        private final long readyMillis;

        public End(ServerPlayer player, LoginProtection.Cause cause, LoginProtection.Reason reason, String detail, long millis, long readyMillis) {
            super(player, cause);
            this.reason = reason;
            this.detail = detail;
            this.millis = millis;
            this.readyMillis = readyMillis;
        }

        public LoginProtection.Reason getReason() {
            return reason;
        }

        /** What happened, in a few words ("used an item", "pressed a key", a mod's own reason). */
        public String getDetail() {
            return detail;
        }

        /** How long it lasted, in milliseconds. */
        public long getMillis() {
            return millis;
        }

        /** When the player's game first reported the world drawn, in milliseconds after the start; -1 if it never did. */
        public long getReadyMillis() {
            return readyMillis;
        }
    }
}
