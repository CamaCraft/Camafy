package net.camacraft.camafy.screen;

/**
 * Told what a player does with a screen: a submit, a change, a move to a carried screen, the close. Server thread.
 * A KubeJS script passes a function: {@code ServerScreens.open(player, def, e => { ... })}.
 *
 * @since 0.1.95
 */
@FunctionalInterface
public interface ScreenHandler {
    void handle(ScreenEvent event);
}
