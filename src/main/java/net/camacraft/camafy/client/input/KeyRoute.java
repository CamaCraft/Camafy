package net.camacraft.camafy.client.input;

import com.mojang.blaze3d.platform.InputConstants;

import java.util.Objects;

/**
 * Which physical key really drives a key mapping, and how.
 *
 * @param key     the physical key; {@link InputConstants#UNKNOWN} when nothing drives the mapping
 * @param trigger how pressing {@code key} reaches the mapping
 */
public record KeyRoute(InputConstants.Key key, Trigger trigger) {
    /** A mapping that is unbound and that no {@link KeyResolver} claims. */
    public static final KeyRoute UNBOUND = new KeyRoute(InputConstants.UNKNOWN, Trigger.BOUND);

    public KeyRoute {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(trigger, "trigger");
    }

    public enum Trigger {
        /** The mapping's own binding: vanilla delivers the key to it directly. Shown as "X". */
        BOUND,
        /** Routed by another mod (No Conflict): a short tap fires it. Shown as "X". */
        TAP,
        /** Routed: holding the key past the hold time fires it. Shown as "Hold X". */
        HOLD,
        /** Routed: only reachable by holding the key and picking it from a menu. Shown as "X (menu)". */
        MENU
    }

    public static KeyRoute bound(InputConstants.Key key) {
        return new KeyRoute(key, Trigger.BOUND);
    }

    public static KeyRoute tap(InputConstants.Key key) {
        return new KeyRoute(key, Trigger.TAP);
    }

    public static KeyRoute hold(InputConstants.Key key) {
        return new KeyRoute(key, Trigger.HOLD);
    }

    public static KeyRoute menu(InputConstants.Key key) {
        return new KeyRoute(key, Trigger.MENU);
    }

    public boolean isUnbound() {
        return key.equals(InputConstants.UNKNOWN);
    }
}
