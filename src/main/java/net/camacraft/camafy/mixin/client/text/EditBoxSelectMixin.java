package net.camacraft.camafy.mixin.client.text;

import net.camacraft.camafy.client.text.SelectableText;
import net.camacraft.camafy.client.text.TextSelection;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code text_selection} (0.1.146): the game's one-line text box selects by dragging, a double click selects a word
 * and a shift-click extends the selection by the shift key held at the click ({@link TextSelection}). Only injections
 * at a method's head and tail and a variable read at the drawing's head, so other mods' hooks into the box stack.
 */
@Mixin(EditBox.class)
public abstract class EditBoxSelectMixin implements SelectableText {
    @Shadow
    private String value;
    @Shadow
    private int displayPos;
    @Shadow
    private int cursorPos;
    @Shadow
    private int highlightPos;
    @Shadow
    private boolean shiftPressed;
    @Shadow
    private boolean bordered;
    @Shadow
    @Final
    private Font font;

    @Shadow
    public abstract int getInnerWidth();

    @Shadow
    public abstract void moveCursorTo(int pos);

    @Shadow
    public abstract void setCursorPosition(int pos);

    @Shadow
    public abstract void setHighlightPos(int pos);

    @Shadow
    public abstract boolean isVisible();

    @Unique
    private EditBox camafy$self() {
        return (EditBox) (Object) this;
    }

    /** A click ending a drag that already selected keeps the selection; any other reads the shift key held now. */
    @Inject(method = "onClick(DD)V", at = @At("HEAD"), cancellable = true)
    private void camafy$clickStarts(double mouseX, double mouseY, CallbackInfo ci) {
        if (!TextSelection.enabled()) return;
        if (TextSelection.endsDrag(this)) {
            ci.cancel();
            return;
        }
        shiftPressed = Screen.hasShiftDown();
    }

    /**
     * After the click put the cursor down: on the character clicked (a text engine that measures without the spaces at
     * the end, Modern UI's, put it before a space just left of the click), the drag starts here, and a second click
     * selects the word.
     */
    @Inject(method = "onClick(DD)V", at = @At("TAIL"))
    private void camafy$clickEnds(double mouseX, double mouseY, CallbackInfo ci) {
        if (!TextSelection.enabled()) return;
        boolean shift = shiftPressed;
        shiftPressed = false;
        int pos = camafy$positionAt(mouseX);
        if (pos != cursorPos) {
            setCursorPosition(pos);
            if (!shift) setHighlightPos(pos);
        }
        if (TextSelection.clicked(this, mouseX, mouseY) && !shift) camafy$selectWord(cursorPos);
    }

    @ModifyVariable(method = "renderWidget(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int camafy$drawn(int mouseX, GuiGraphics graphics, int mouseXArg, int mouseY, float partialTick) {
        TextSelection.drawn(this, graphics);
        return mouseX;
    }

    /** Where a click at {@code x} puts the cursor: before the character there (the game's own reckoning in {@code onClick}). */
    @Unique
    private int camafy$positionAt(double x) {
        int i = Mth.floor(x) - camafy$self().getX();
        if (bordered) i -= 4;
        int from = Math.min(displayPos, value.length());
        String rest = value.substring(from);
        String shown = rest.substring(0, camafy$fit(rest, getInnerWidth()));
        return camafy$fit(shown, i) + from;
    }

    /**
     * How many characters of {@code text} fit in {@code width}, the game's way (a character fits when it ends within the
     * width). Spaces that fit are counted too: Modern UI's text engine leaves them off the end of what fits.
     */
    @Unique
    private int camafy$fit(String text, int width) {
        int n = font.plainSubstrByWidth(text, width).length();
        while (n < text.length() && text.charAt(n) == ' ' && font.width(text.substring(0, n + 1)) <= width) n++;
        return n;
    }

    /** The word under the cursor and the spaces after it (a run of spaces on its own when the cursor is in one). */
    @Unique
    private void camafy$selectWord(int at) {
        int length = value.length();
        if (length == 0) return;
        int i = Mth.clamp(at, 0, length - 1);
        if (value.charAt(i) == ' ' && i > 0 && value.charAt(i - 1) != ' ') i--;   // just past a word's end: that word
        boolean space = value.charAt(i) == ' ';
        int start = i, end = i + 1;
        while (start > 0 && (value.charAt(start - 1) == ' ') == space) start--;
        while (end < length && (value.charAt(end) == ' ') == space) end++;
        if (!space) while (end < length && value.charAt(end) == ' ') end++;
        shiftPressed = false;
        moveCursorTo(start);
        shiftPressed = true;
        moveCursorTo(end);
        shiftPressed = false;
    }

    @Override
    public void camafy$dragTo(double x, double y) {
        int pos = camafy$positionAt(x);
        setCursorPosition(pos);
        if (cursorPos == displayPos && displayPos > 0) {
            // at or past the box's left edge: the text moves back a box's width, as the game's scrolling does from 1.20.2
            displayPos = Mth.clamp(displayPos - font.plainSubstrByWidth(value, getInnerWidth(), true).length(), 0, value.length());
        }
        // the selection's far end never left of the shown text (the game's drawing would cut a string at a negative index)
        if (highlightPos < displayPos) displayPos = highlightPos;
    }

    @Override
    public void camafy$anchorAt(double x, double y) {
        shiftPressed = false;
        moveCursorTo(camafy$positionAt(x));
    }

    @Override
    public boolean camafy$takesDrag() {
        return isVisible();
    }

    @Override
    public boolean camafy$hasSelection() {
        return cursorPos != highlightPos;
    }

    @Override
    public boolean camafy$isOver(double x, double y) {
        return camafy$self().isMouseOver(x, y);
    }
}
