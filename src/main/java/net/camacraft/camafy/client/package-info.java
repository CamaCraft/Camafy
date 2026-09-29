/**
 * Camafy's client toolkit. Everything under this package is client-only: call it only from code
 * that itself only loads on a physical client, and nothing outside {@code client} may reference it.
 * <ul>
 *   <li>{@code gui.hud}: the shared XP-bar slot ({@code XpBarSlot}), its bar and hint drawing
 *       ({@code HudBar}, {@code HudHint}), and guarded overlay registration ({@code HudOverlays}).</li>
 *   <li>{@code anim}: frame-rate independent fades ({@code AnimatedFloat}) and tick-driven flashes
 *       ({@code Blink}).</li>
 *   <li>{@code input}: physical key polling and key display that stay correct when a mod such as
 *       No Conflict reroutes keys ({@code Keys}, {@code KeyResolver}).</li>
 *   <li>{@code sound}: live effects on game audio, shared between mods ({@code AudioEffects}).</li>
 *   <li>{@code camera}: trauma-model camera shake ({@code CameraShake}).</li>
 *   <li>{@code charge}: the client half of the shared hold-to-charge mechanic: the tremble of a hand
 *       that has held a charge too long ({@code HandTremor}) and the sweeping charge bar
 *       ({@code ChargeBar}).</li>
 *   <li>{@code render}: whether an entity is being drawn as a GUI portrait, such as the inventory
 *       paper doll ({@code GuiEntityRender}), so world-space model turns can stand down.</li>
 * </ul>
 */
package net.camacraft.camafy.client;
