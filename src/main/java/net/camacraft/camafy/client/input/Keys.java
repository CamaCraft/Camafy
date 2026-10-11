package net.camacraft.camafy.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Key mapping questions the mods kept answering by hand, answered once, aware of mods that
 * reroute keys (see {@link KeyResolver}).
 *
 * <h2>Physically down</h2>
 * {@code KeyMapping.isDown()} is a flag written on key events, and two mappings sharing one
 * button (Better Toss's catch and vanilla's use, both right-click) don't reliably both get the
 * events; vanilla also drops releases that land while a screen is open. So "is it held" is asked
 * of the device, with this policy:
 * <ul>
 *   <li>{@code MOUSE}: {@code glfwGetMouseButton}.</li>
 *   <li>{@code KEYSYM}: {@code glfwGetKey} (via {@code InputConstants.isKeyDown}).</li>
 *   <li>{@code SCANCODE}: GLFW can't be polled by scancode, so the mapping's own flag is trusted.</li>
 *   <li>Unbound, and not routed by any {@link KeyResolver}: not down.</li>
 * </ul>
 * The key asked about is {@link #physicalKey}: the mapping's own binding, or, when No Conflict has
 * unbound it, the key it really sits on. This deliberately ignores No Conflict's tap/hold routing:
 * the answer is "is the button the player bound this to held", which is what a hold-to-charge
 * mechanic wants. Key modifiers (Shift+G) are not checked. For the routed meaning, use
 * {@code mapping.isDown()}.
 */
public final class Keys {
    private Keys() {}

    /**
     * How the mapping is really reached: a resolver's route when one manages it (a tap, hold or menu
     * on its key), else its own key if bound, else {@link KeyRoute#UNBOUND}.
     */
    public static KeyRoute route(KeyMapping mapping) {
        KeyRoute routed = KeyResolvers.resolve(mapping);
        if (routed != null && !routed.isUnbound()) return routed;
        InputConstants.Key own = mapping.getKey();
        if (!own.equals(InputConstants.UNKNOWN)) return KeyRoute.bound(own);
        return routed != null ? routed : KeyRoute.UNBOUND;
    }

    /** The physical key that drives the mapping, or {@code UNKNOWN}. */
    public static InputConstants.Key physicalKey(KeyMapping mapping) {
        return route(mapping).key();
    }

    /** Bound, or routed by a resolver. */
    public static boolean isBound(KeyMapping mapping) {
        return !route(mapping).isUnbound();
    }

    /** Whether the mapping's physical key is held right now, by the policy in the class notes. */
    public static boolean isPhysicallyDown(KeyMapping mapping) {
        InputConstants.Key key = physicalKey(mapping);
        if (key.equals(InputConstants.UNKNOWN)) return false;
        return key.getType() == InputConstants.Type.SCANCODE ? mapping.isDown() : isPhysicallyDown(key);
    }

    /**
     * Whether a raw key is held. {@code MOUSE} and {@code KEYSYM} are polled from GLFW; a scancode
     * can't be polled and {@code UNKNOWN} is never down, so both answer false.
     */
    public static boolean isPhysicallyDown(InputConstants.Key key) {
        long window = Minecraft.getInstance().getWindow().getWindow();
        int value = key.getValue();
        return switch (key.getType()) {
            // Out-of-range values would make GLFW report an error rather than answer.
            case MOUSE -> value >= 0 && value <= GLFW.GLFW_MOUSE_BUTTON_LAST
                    && GLFW.glfwGetMouseButton(window, value) == GLFW.GLFW_PRESS;
            case KEYSYM -> value >= GLFW.GLFW_KEY_SPACE && value <= GLFW.GLFW_KEY_LAST
                    && InputConstants.isKeyDown(window, value);
            case SCANCODE -> false;
        };
    }

    /** {@link #isPhysicallyDown(KeyMapping)}, but only in game: no screen open and a player present. */
    public static boolean isHeldInGame(KeyMapping mapping) {
        Minecraft mc = Minecraft.getInstance();
        return mc.screen == null && mc.player != null && isPhysicallyDown(mapping);
    }

    /**
     * The mapping's own {@code isDown()} flag, believed only when the device agrees; a flag the
     * device contradicts is cleared on the spot ({@code setDown(false)}) so everything else
     * reading the mapping agrees too.
     *
     * <p>Vanilla drops a release that lands while a screen is open, and the two edges that paper
     * over it (the release-all when a screen opens, the re-sync when the mouse is grabbed) can
     * both be skipped: an unfocused window, a mod that keeps the mouse grabbed, a mod that cancels
     * the release-all. A missed release leaves the flag stuck down until the key is pressed again,
     * which for a held mechanic (MKW's free look) means stuck on. Re-deriving the answer on every
     * read fixes it without waiting for an edge.
     *
     * <p>Trusted without checking: scancode bindings (can't be polled), and mappings a
     * {@link KeyResolver} says it is holding down itself (No Conflict's synthetic taps, which stay
     * down a tick after the key is released). Something else that sets mappings down with no key
     * held (a controller mod's key adapter) must be checked by the caller <em>before</em> calling
     * this, or its presses will be healed away.
     */
    public static boolean isDownVerified(KeyMapping mapping) {
        if (!mapping.isDown()) return false;
        InputConstants.Key key = mapping.getKey();
        if (key.getType() == InputConstants.Type.SCANCODE || KeyResolvers.holdsDown(mapping)) return true;
        if (isPhysicallyDown(key)) return true;
        mapping.setDown(false);
        return false;
    }

    /**
     * Throws away queued presses and returns how many there were. For a one-shot key that is only
     * polled some of the time: presses made while nobody polls it otherwise sit in the queue and
     * all fire the moment polling resumes.
     */
    public static int drainClicks(KeyMapping mapping) {
        int count = 0;
        while (mapping.consumeClick()) count++;
        return count;
    }

    /**
     * Whether the mapping's conflict context is active, treating a context that throws (some
     * crash on the title screen, with no level) as inactive.
     */
    public static boolean safeIsActive(KeyMapping mapping) {
        return safeIsActive(mapping, false);
    }

    /** As {@link #safeIsActive(KeyMapping)}, choosing the answer for a context that throws. */
    public static boolean safeIsActive(KeyMapping mapping, boolean ifThrows) {
        try {
            return mapping.getKeyConflictContext().isActive();
        } catch (RuntimeException e) {
            return ifThrows;
        }
    }

    /** {@code isActiveAndMatches} (context, modifier and key), false if a context throws. */
    public static boolean safeIsActiveAndMatches(KeyMapping mapping, InputConstants.Key key) {
        try {
            return mapping.isActiveAndMatches(key);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Whether a keyboard event ({@code InputEvent.Key}'s key and scancode) is the mapping's physical
     * key: a keysym binding matches the key code, a scancode binding the scancode. For recognising
     * releases in a raw input listener. An unbound mapping matches nothing.
     */
    public static boolean matchesKeyEvent(KeyMapping mapping, int keyCode, int scanCode) {
        InputConstants.Key key = physicalKey(mapping);
        if (key.equals(InputConstants.UNKNOWN)) return false;
        return switch (key.getType()) {
            case KEYSYM -> key.getValue() == keyCode;
            case SCANCODE -> key.getValue() == scanCode;
            case MOUSE -> false;
        };
    }

    /** Whether a mouse event's button is the mapping's physical key. */
    public static boolean matchesMouseEvent(KeyMapping mapping, int button) {
        InputConstants.Key key = physicalKey(mapping);
        return key.getType() == InputConstants.Type.MOUSE && key.getValue() == button;
    }

    /**
     * What to show a player as "the key for this": when a resolver routes it, its key as {@code "X"}
     * (tap), {@code "Hold X"} or {@code "X (menu)"}; otherwise the binding's usual name (with its
     * modifier), or vanilla's "Not Bound". A mapping No Conflict leaves to its key (nothing else on
     * it, its "trigger all" mode) shows its plain key name.
     */
    public static Component displayText(KeyMapping mapping) {
        return displayText(mapping, "camafy.key.hold", "camafy.key.menu");
    }

    /**
     * {@link #displayText(KeyMapping)} with your own translation keys for the two routed forms;
     * each gets the key name as {@code %s}, and falls back to English ("Hold %s", "%s (menu)").
     */
    public static Component displayText(KeyMapping mapping, String holdTranslationKey, String menuTranslationKey) {
        KeyRoute route = KeyResolvers.resolve(mapping);
        if (route == null || route.isUnbound()) return mapping.getTranslatedKeyMessage();
        // a bound mapping's own name carries its key modifier (Shift + G)
        Component name = mapping.isUnbound() ? route.key().getDisplayName() : mapping.getTranslatedKeyMessage();
        return switch (route.trigger()) {
            case BOUND, TAP -> name;
            case HOLD -> Component.translatableWithFallback(holdTranslationKey, "Hold %s", name);
            case MENU -> Component.translatableWithFallback(menuTranslationKey, "%s (menu)", name);
        };
    }
}
