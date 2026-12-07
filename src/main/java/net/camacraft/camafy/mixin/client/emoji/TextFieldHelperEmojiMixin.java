package net.camacraft.camafy.mixin.client.emoji;

import net.camacraft.camafy.client.emoji.EmojiShortcodes;
import net.minecraft.client.gui.font.TextFieldHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Supplier;

/**
 * Patch {@code emoji_shortcodes} (0.1.143): a sign's lines and a book's pages and title are typed through
 * {@code TextFieldHelper}, not a box; a {@code :code:} closed there becomes its emoji too ({@link EmojiShortcodes}).
 */
@Mixin(TextFieldHelper.class)
public abstract class TextFieldHelperEmojiMixin {
    @Shadow
    @Final
    private Supplier<String> getMessageFn;
    @Shadow
    private int cursorPos;

    @Inject(method = "charTyped(C)Z", at = @At("RETURN"))
    private void camafy$emojiShortcode(char c, CallbackInfoReturnable<Boolean> cir) {
        EmojiShortcodes.afterCharTyped((TextFieldHelper) (Object) this, c, getMessageFn, cursorPos);
    }

    /**
     * A book's page is typed through {@code insertText} one character at a time ({@code BookEditScreen.charTyped}), not
     * through {@code charTyped}; a paste goes through the private overload and isn't seen here.
     */
    @Inject(method = "insertText(Ljava/lang/String;)V", at = @At("RETURN"))
    private void camafy$emojiShortcodeInserted(String text, CallbackInfo ci) {
        if (text != null && text.length() == 1) EmojiShortcodes.afterCharTyped((TextFieldHelper) (Object) this, text.charAt(0), getMessageFn, cursorPos);
    }
}
