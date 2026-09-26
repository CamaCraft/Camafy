package net.camacraft.camafy.client.input;

import net.minecraft.client.KeyMapping;

import javax.annotation.Nullable;

/**
 * Implemented by a mod that takes key mappings over and routes input to them itself, so other
 * mods can still learn which physical key drives a mapping without reflecting into it. Register
 * one with {@link KeyResolvers#register}.
 *
 * <p>No Conflict is the case this exists for. It resolves a conflict by <em>unbinding</em> every
 * mapping on the key ({@code setKey(UNKNOWN)}) and routing presses itself: a short tap fires the
 * chosen tap mapping, a long hold the chosen hold mapping, and the rest are picked from a radial
 * menu. To anyone asking the mapping directly, those keys all read "Not Bound", and a mod polling
 * the mapping's key through GLFW sees nothing held.
 *
 * <p>How No Conflict delivers a routed press (not documented elsewhere, and worth knowing for any
 * mod that listens for input):
 * <ul>
 *   <li>For the length of the press it re-binds the mapping to the physical key, sets it down and
 *       bumps its click count, so {@code isDown()}, {@code consumeClick()} and
 *       {@code isActiveAndMatches(key)} all work during it.</li>
 *   <li>It then posts a <b>synthetic</b> {@code InputEvent.Key} (keyboard) or
 *       {@code InputEvent.MouseButton.Post} (mouse). A mouse press is <b>never</b> posted as
 *       {@code MouseButton.Pre}, so listen on {@code Post} to see routed mouse presses.</li>
 *   <li>A tap arrives when the key is <em>released</em> (that's when it is known to be a tap), and
 *       its synthetic release, with {@code setDown(false)}, comes at the end of the next client
 *       tick, so tick handlers polling {@code isDown()} see it for one tick. The physical key is
 *       already up by then. Taps picked from the radial menu carry a scancode of 0.</li>
 *   <li>A hold is pressed once the key has been held past the hold time (at once, for a mapping
 *       chosen for both tap and hold) and released with the physical key. Synthetic hold presses
 *       also carry a scancode of 0.</li>
 * </ul>
 */
public interface KeyResolver {
    /**
     * How an <em>unbound</em> mapping is really reached, or null if this resolver doesn't manage
     * it. Only asked about mappings whose own key is {@code UNKNOWN}: a mapping that is bound is
     * driven by its binding, even one a resolver bound temporarily for a routed press.
     * Called every frame by HUD code, so it must be cheap.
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
