/**
 * What a minigame host can show a client that has Camafy, on top of what every client gets (0.1.94; clientbound only
 * since 0.1.95): HUD widgets, waypoints (on Xaero's minimap and World Map when the client has them), a banner, a line
 * under the crosshair.
 *
 * <ul>
 *   <li>{@link net.camacraft.camafy.minigame.ui.MatchUi} is the whole API for a host (Game Start): what to show a
 *       player. The server decides everything; the client draws.</li>
 *   <li>{@link net.camacraft.camafy.minigame.ui.MatchUiNet} is the channel {@code camafy:matchui}, optional on both
 *       sides. Nothing is sent to a client without it ({@code MatchUi.has}).</li>
 *   <li>The client half is {@code client.minigame}.</li>
 * </ul>
 *
 * <p>A match's moves and abilities are not here: they are the pack's own mods' (WallJump Unbound's double jump, Combat
 * Roll, Go Prone, Ping Wheel's pings), switched off, granted and tuned per player through
 * {@link net.camacraft.camafy.minigame.MatchPolicies} ({@code mayUse}, {@code tuning}, {@code markAudience}).
 *
 * <p>Nothing here names a client class outside the messages' handlers, so the package loads on a dedicated server.
 */
package net.camacraft.camafy.minigame.ui;
