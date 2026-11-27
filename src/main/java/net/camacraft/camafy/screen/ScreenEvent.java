package net.camacraft.camafy.screen;

import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;

/**
 * What a player did with a screen the server sent, after Camafy checked it: the server thread, the player's own
 * session, the current screen, an element of it that may send, values within their limits.
 *
 * @param kind      what happened
 * @param player    who
 * @param session   the screen session (what is open, its values; {@link ServerScreens#update} and the rest act on it)
 * @param screen    the id of the screen on display (a carried screen's after an {@code open})
 * @param element   the element that sent it (a button, an item, an input with {@code on_change}); empty for a close
 * @param values    the screen's input values, the ones just sent laid over what the server held
 * @param right     a right click (a chest menu's, or a right click on an item or a button)
 * @param shift     shift was held
 * @param reason    why a {@link Kind#CLOSE} happened, else null
 * @since 0.1.95
 */
public record ScreenEvent(Kind kind, ServerPlayer player, ScreenSession session, String screen, String element,
                          ScreenValues values, boolean right, boolean shift, @Nullable CloseReason reason) {

    public enum Kind {
        /** A {@code submit} action ran: a button, an item, or a chest menu's slot. */
        SUBMIT,
        /** An input with a {@code submit} in its {@code on_change} changed. */
        CHANGE,
        /** The player went to a carried screen (an {@code open} action), or back to the one before it (Back). */
        NAVIGATE,
        /** The screen is gone; {@link #reason} says why. Sent for every session exactly once. */
        CLOSE,
        /**
         * The player came back to this screen with Back from a screen that was opened from it (0.1.132). The session is
         * a new one ({@link ScreenSession#cameBack()} true) holding the definition, the carried screen on display and
         * the values as the player left them, with the handler that opened it: a host that keeps state per session
         * takes the new one here (or opens its screen again, which keeps the way back).
         */
        BACK
    }

    public enum CloseReason {
        /** The player closed it (Escape, a {@code close} action, another screen of the client's own). */
        PLAYER,
        /** The server closed it ({@link ServerScreens#close}). */
        SERVER,
        /** Another screen took its place ({@link ServerScreens#open} while it was open). */
        REPLACED,
        /** The player logged out, or the server stopped. */
        LEFT,
        /** The player went Back to the screen this one was opened from (0.1.132): that screen is open again in its place. */
        BACK
    }
}
