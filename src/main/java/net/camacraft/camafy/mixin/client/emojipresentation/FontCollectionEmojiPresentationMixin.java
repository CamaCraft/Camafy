package net.camacraft.camafy.mixin.client.emojipresentation;

import com.ibm.icu.lang.UCharacter;
import com.ibm.icu.lang.UProperty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Patch {@code emoji_presentation} (0.1.152): an emoji that is shown as an emoji by default (Unicode's Emoji_Presentation,
 * as 🔥, 🌊, 🏹, 🔔) is drawn from Modern UI's colour emoji font even where an earlier font has a glyph for it. The
 * game's own font has small monochrome pictures at some of those code points (its nonlatin_european.png page: 🔥 🌊 🏹 🪓 🔱 🎣 🧪
 * 🍖 🪣 🔔 ⏳ and more), Modern UI keeps the game's font first (its {@code defaultFontBehavior}), and its font choice
 * ({@code FontCollection.getFamilyForChar}) takes the first font that has the character unless the emoji selector
 * U+FE0F follows it, so "🔥" typed, pasted or picked showed the game's flame. This asks for the emoji font as that
 * selector would; text that follows a character with U+FE0E (text style) keeps the plain glyph, and characters shown as
 * text by default (☀, ✂, 🗡) are left as they were. Chat, signs, books, names: everywhere Modern UI lays text out.
 * By name, for Modern UI 3.x.
 */
@Pseudo
@Mixin(targets = "icyllis.modernui.graphics.text.FontCollection", remap = false)
public abstract class FontCollectionEmojiPresentationMixin {
    @ModifyVariable(method = "getFamilyForChar(II)Ljava/util/List;", at = @At("HEAD"), argsOnly = true, ordinal = 1, remap = false, require = 0)
    private int camafy$emojiPresentation(int vs, int ch, int vsArgument) {
        if (vs != 0 || ch < 0x2000) return vs;
        return UCharacter.hasBinaryProperty(ch, UProperty.EMOJI_PRESENTATION) ? 0xFE0F : vs;
    }
}
