package net.camacraft.camafy.client.text;

/**
 * A text box that can be selected by dragging the mouse (patch {@code text_selection}, 0.1.146): the game's one-line box
 * and its multi-line box take this through Camafy's mixins, so every box built on them (the chat's, an anvil's, JEI's
 * search box, other mods' fields) has it. Coordinates are the box's own (the ones its clicks get).
 */
public interface SelectableText {
    /** Moves the cursor to the point and keeps the other end of the selection where it is. */
    void camafy$dragTo(double x, double y);

    /** Puts the cursor at the point with nothing selected (where a drag starts that no click began). */
    void camafy$anchorAt(double x, double y);

    /** Whether the box still takes a drag (it is shown). */
    boolean camafy$takesDrag();

    /** Whether some text is selected. */
    boolean camafy$hasSelection();

    /** Whether the point is over the box. */
    boolean camafy$isOver(double x, double y);
}
