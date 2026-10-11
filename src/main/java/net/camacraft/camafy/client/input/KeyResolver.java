package net.camacraft.camafy.client.input;

import net.minecraft.client.KeyMapping;

import javax.annotation.Nullable;

/**
 * Implemented by a mod that takes key mappings over and routes input to them itself, so other
 * mods can still learn which physical key drives a mapping without reflecting into it. Register
 * one with {@link KeyResolvers#register}.
 *
 * <p>No Conflict is the case this exists for: several mappings on one key, a short tap firing the
 * chosen tap mapping, a long hold the chosen hold mapping, the rest picked from a radial menu.
 *
 * <p>How No Conflict delivers a routed press (worth knowing for any mod that listens for input).
 * Since No Conflict 0.4.0 (Camafy 0.1.36) it never unbinds anything: every mapping keeps its real
 * key, and a mapping it manages answers to that key ({@code matches}, {@code matchesMouse},
 * {@code isActiveAndMatches}, and so vanilla's clicks and held state) only while the key is routed to
 * it.
 * <ul>
 *   <li>A tap arrives when the key is <em>released</em> (that's when it is known to be a tap): No
 *       Conflict replays the key's press through vanilla's own keyboard or mouse handler with the key
 *       routed to the chosen mapping, so a raw listener (Forge's {@code InputEvent.Key} /
 *       {@code MouseButton}, a mixin at the head of {@code KeyboardHandler.keyPress}) sees one press
 *       with the physical key's code, scancode and modifiers, and {@code matches} answers yes for that
 *       mapping only. The replayed release comes at the end of the client tick, so tick handlers polling
 *       {@code isDown()} see it for one tick; the physical key is already up by then.</li>
 *   <li>A hold is routed once the key has been held past the hold time (the missed press replayed
 *       then), or at once for a mapping chosen for both tap and hold (the physical press is then its
 *       own), and released with the physical key.</li>
 *   <li>Inside a screen the physical press goes to the tap selection at once.</li>
 *   <li>The physical events themselves still go through vanilla, so a mod reading raw key codes in
 *       real time keeps seeing them; they just reach no managed mapping that the key isn't routed to.</li>
 * </ul>
 * Before 0.4.0 No Conflict unbound the managed mappings ({@code setKey(UNKNOWN)}), which is why
 * {@link Keys#route} and {@link Keys#displayText} still also ask about unbound mappings.
 */
public interface KeyResolver {
    /**
     * How a mapping this resolver manages is really reached (its physical key and whether a tap, a
     * hold or a menu reaches it), or null if it doesn't manage it. Asked first, for bound and unbound
     * mappings alike (since Camafy 0.1.36; before, only about unbound ones). Called every frame by HUD
     * code, so it must be cheap.
     */
    @Nullable
    KeyRoute resolve(KeyMapping mapping);

    /**
     * True while this resolver is itself holding {@code mapping} down (No Conflict's synthetic tap,
     * which stays down for a tick after the physical key was released). {@link Keys#isDownVerified}
     * then trusts the mapping's flag instead of "healing" it against the keyboard.
     */
    default boolean holdsDown(KeyMapping mapping) {
        return false;
    }
}
