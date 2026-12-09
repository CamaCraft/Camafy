package net.camacraft.camafy.mixin.client.emoji;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import net.camacraft.camafy.client.emoji.EmojiShortcodes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.SharedSuggestionProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;

/**
 * Patch {@code emoji_shortcodes} (0.1.146): while a code is typed in a command's message text in the chat box, Modern
 * UI's codes that complete it are the suggestions shown, as in a chat line ({@link EmojiShortcodes#commandCompletions});
 * shown at once with the game's automatic suggestions on, else on Tab. A list the player is going through is kept.
 */
@Mixin(CommandSuggestions.class)
public abstract class CommandSuggestionsEmojiMixin {
    @Shadow
    @Final
    Minecraft minecraft;
    @Shadow
    @Final
    private Screen screen;
    @Shadow
    @Final
    EditBox input;
    @Shadow
    private ParseResults<SharedSuggestionProvider> currentParse;
    @Shadow
    private CompletableFuture<Suggestions> pendingSuggestions;
    @Shadow
    private CommandSuggestions.SuggestionsList suggestions;
    @Shadow
    private boolean allowSuggestions;
    @Shadow
    boolean keepSuggestions;

    @Shadow
    public abstract void showSuggestions(boolean narrateFirstSuggestion);

    @Inject(method = "updateCommandInfo()V", at = @At("TAIL"))
    private void camafy$emojiCompletions(CallbackInfo ci) {
        if (suggestions != null && keepSuggestions) return;
        CompletableFuture<Suggestions> codes = EmojiShortcodes.commandCompletions(screen, input, currentParse);
        if (codes == null) return;
        pendingSuggestions = codes;
        if (allowSuggestions && minecraft.options.autoSuggestions().get()) showSuggestions(false);
    }
}
