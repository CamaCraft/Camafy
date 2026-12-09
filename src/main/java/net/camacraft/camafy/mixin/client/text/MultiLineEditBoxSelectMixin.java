package net.camacraft.camafy.mixin.client.text;

import net.camacraft.camafy.client.text.SelectableText;
import net.camacraft.camafy.client.text.TextSelection;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultilineTextField;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code text_selection} (0.1.146): the game's multi-line text box selects by dragging where its screen hands it
 * the drag, but a click never moved its cursor (its scroll area took every click in the text first and the box's own
 * cursor code after it never ran; fixed in 1.20.2). This puts the cursor at the click (a shift-click extends the
 * selection), lets a double click select the word under the mouse (as the game does from 1.21.9) and follows the drag
 * where the screen doesn't hand it on ({@link TextSelection}). One injection at the click's returns.
 */
@Mixin(MultiLineEditBox.class)
public abstract class MultiLineEditBoxSelectMixin implements SelectableText {
    @Shadow
    @Final
    private MultilineTextField textField;
    @Shadow
    @Final
    private Font font;

    @Shadow
    private void seekCursorScreen(double x, double y) {
        throw new AssertionError();
    }

    /**
     * A left click the box took in its text: the cursor goes there (the shift key held extends the selection), the drag
     * starts here, and a second click selects the word.
     */
    @Inject(method = "mouseClicked(DDI)Z", at = @At("RETURN"))
    private void camafy$clicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button != 0 || !TextSelection.enabled() || !cir.getReturnValueZ() || !camafy$inText(mouseX, mouseY)) return;
        boolean shift = Screen.hasShiftDown();
        textField.setSelecting(shift);
        seekCursorScreen(mouseX, mouseY);
        camafy$pastSpaces(mouseX);
        textField.setSelecting(false);
        if (TextSelection.clicked(this, mouseX, mouseY) && !shift) camafy$selectWord();
    }

    /** After the box's own drag in its text (where its screen hands it the drag): the cursor on the character there. */
    @Inject(method = "mouseDragged(DDIDD)Z", at = @At("RETURN"))
    private void camafy$dragged(double mouseX, double mouseY, int button, double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        if (button != 0 || !TextSelection.enabled() || !cir.getReturnValueZ() || !camafy$inText(mouseX, mouseY)) return;
        textField.setSelecting(true);
        camafy$pastSpaces(mouseX);
        textField.setSelecting(Screen.hasShiftDown());
    }

    /**
     * The box put the cursor at a point ({@code seekCursorScreen}); a text engine that measures without the spaces at the
     * end (Modern UI's) left it before spaces that lie left of the point: it goes past them, as the game's measuring has
     * it. The cursor's line and the point's horizontal place are all it needs.
     */
    @Unique
    private void camafy$pastSpaces(double x) {
        int cursor = textField.cursor();
        String value = textField.value();
        if (cursor >= value.length() || value.charAt(cursor) != ' ' || camafy$linesUnreadable) return;
        int begin, end;
        try {
            StringViewAccessor line = (StringViewAccessor) (Object) textField.getLineView(textField.getLineAtCursor());
            begin = line.camafy$beginIndex();
            end = line.camafy$endIndex();
        } catch (Throwable t) {
            // never let a click fail over this: the box keeps the game's placing
            camafy$linesUnreadable = true;
            return;
        }
        if (cursor < begin || cursor > end) return;
        // the box's text starts 4 pixels in (its scroll area's inner padding)
        int width = Mth.floor(x - ((MultiLineEditBox) (Object) this).getX() - 4);
        int n = cursor;
        while (n < end && value.charAt(n) == ' ' && font.width(value.substring(begin, n + 1)) <= width) n++;
        if (n != cursor) textField.seekCursor(Whence.ABSOLUTE, n);
    }

    @Unique
    private static boolean camafy$linesUnreadable;

    /** Inside the box's text area (not its scroll bar), as the box's scroll area reckons it. */
    @Unique
    private boolean camafy$inText(double x, double y) {
        MultiLineEditBox self = (MultiLineEditBox) (Object) this;
        return self.visible && x >= self.getX() && x < self.getX() + self.getWidth() && y >= self.getY() && y < self.getY() + self.getHeight();
    }

    /** The word (or the run of blanks) under the cursor. */
    @Unique
    private void camafy$selectWord() {
        String value = textField.value();
        int length = value.length();
        if (length == 0) return;
        int i = Mth.clamp(textField.cursor(), 0, length - 1);
        if (Character.isWhitespace(value.charAt(i)) && i > 0 && !Character.isWhitespace(value.charAt(i - 1))) i--;
        boolean blank = Character.isWhitespace(value.charAt(i));
        int start = i, end = i + 1;
        while (start > 0 && Character.isWhitespace(value.charAt(start - 1)) == blank) start--;
        while (end < length && Character.isWhitespace(value.charAt(end)) == blank) end++;
        textField.setSelecting(false);
        textField.seekCursor(Whence.ABSOLUTE, start);
        textField.setSelecting(true);
        textField.seekCursor(Whence.ABSOLUTE, end);
        textField.setSelecting(false);
    }

    @Override
    public void camafy$dragTo(double x, double y) {
        // what the box's own drag does in its text
        textField.setSelecting(true);
        seekCursorScreen(x, y);
        camafy$pastSpaces(x);
        textField.setSelecting(Screen.hasShiftDown());
    }

    @Override
    public void camafy$anchorAt(double x, double y) {
        textField.setSelecting(false);
        seekCursorScreen(x, y);
        camafy$pastSpaces(x);
    }

    @Override
    public boolean camafy$takesDrag() {
        return ((MultiLineEditBox) (Object) this).visible;
    }

    @Override
    public boolean camafy$hasSelection() {
        return textField.hasSelection();
    }

    @Override
    public boolean camafy$isOver(double x, double y) {
        return ((MultiLineEditBox) (Object) this).isMouseOver(x, y);
    }
}
