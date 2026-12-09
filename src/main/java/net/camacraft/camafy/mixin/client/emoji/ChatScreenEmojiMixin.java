package net.camacraft.camafy.mixin.client.emoji;

import net.camacraft.camafy.client.emoji.EmojiShortcodes;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code emoji_shortcodes} (0.1.146): the chat box changed; in a command, the codes in its message text become
 * their emoji before the game reads the line ({@link EmojiShortcodes#chatEdited}). Modern UI's own hook here does the
 * same for a chat line and leaves commands alone; the two never touch the same line.
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenEmojiMixin {
    @Shadow
    protected EditBox input;

    @Inject(method = "onEdited(Ljava/lang/String;)V", at = @At("HEAD"))
    private void camafy$emojiInCommands(String value, CallbackInfo ci) {
        EmojiShortcodes.chatEdited(input);
    }
}
