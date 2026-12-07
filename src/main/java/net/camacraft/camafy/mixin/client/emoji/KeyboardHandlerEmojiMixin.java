package net.camacraft.camafy.mixin.client.emoji;

import net.camacraft.camafy.client.emoji.EmojiShortcodes;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code emoji_shortcodes} (0.1.143): after the open screen took a typed character, a {@code :code:} just closed
 * in the box being typed in becomes its emoji ({@link EmojiShortcodes}). Hooked here, after the screen, so every box
 * counts, including ones that replace the game's own typing (Easy Anvils' anvil and name tag boxes).
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerEmojiMixin {
    @Inject(method = "charTyped(JII)V", at = @At("RETURN"))
    private void camafy$emojiShortcode(long window, int codePoint, int modifiers, CallbackInfo ci) {
        EmojiShortcodes.afterCharTyped(codePoint);
    }
}
