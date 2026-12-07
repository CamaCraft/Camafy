package net.camacraft.camafy.client.emoji;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Modern UI's emoji shortcodes in every text box (0.1.143, patch {@code emoji_shortcodes}). Modern UI draws emoji
 * wherever text is drawn (its text engine, with Noto Color Emoji: chat, item names, name tags, signs, books, tooltips)
 * and any box takes one pasted or from the system's picker, but its {@code :name:} shortcodes are read only in the chat
 * box. Here the same codes become their emoji in every other box a player types in: an anvil's name box (Easy Anvils'
 * own box too, and its name tag editor), a sign's lines, a book's pages and title, server screens' fields, waypoint and
 * waystone names. The code is replaced when its closing colon is typed (the code just before the cursor), through the
 * box's own insert, so its length limit, its filter and Modern UI's undo apply. The table, and the player's choice, are
 * Modern UI's own ({@code FontResourceManager.lookupEmojiShortcode}, {@code emojiShortcodes} in its client.toml),
 * reached by reflection; nothing without Modern UI. The chat box stays Modern UI's (which also suggests codes there),
 * and a box holding a command ("/...") is left alone. {@code -Dcamafy.emojiShortcodes=false} turns it off.
 */
public final class EmojiShortcodes {
    public static final String PATCH = "emoji_shortcodes";
    /** A shortcode as Modern UI's own pattern takes one: letters, digits, _, + and - between two colons. */
    private static final Pattern CODE = Pattern.compile(":[\\w+\\-]+:");
    private static volatile boolean resolved;
    @Nullable
    private static MethodHandle instance;
    @Nullable
    private static MethodHandle lookup;
    @Nullable
    private static Field enabled;
    private static boolean replacing;
    /** How many codes were replaced this session (for the pack harness). */
    private static int replaced;

    private EmojiShortcodes() {}

    /** Whether codes are replaced now: the patch is on, Modern UI's table is there and the player keeps its shortcodes on. */
    public static boolean active() {
        if ("false".equals(System.getProperty("camafy.emojiShortcodes")) || !Patches.isOn(PATCH)) return false;
        resolve();
        if (lookup == null) return false;
        try {
            return enabled == null || enabled.getBoolean(null);
        } catch (IllegalAccessException e) {
            return true;
        }
    }

    public static int replaced() {
        return replaced;
    }

    /** The emoji for {@code code} (":fire:") in Modern UI's table, or null. */
    @Nullable
    public static String emojiFor(String code) {
        resolve();
        MethodHandle get = instance, find = lookup;
        if (get == null || find == null || code == null) return null;
        try {
            Object manager = get.invoke();
            return manager == null ? null : (String) find.invoke(manager, code);
        } catch (Throwable t) {
            LogOnce.warn(Camafy.LOGGER, "camafy-emoji-lookup", "[Camafy] Modern UI's emoji table could not be read; shortcodes stay as typed (logged once): {}", t.toString());
            return null;
        }
    }

    private static void resolve() {
        if (resolved) return;
        synchronized (EmojiShortcodes.class) {
            if (resolved) return;
            try {
                Class<?> manager = Class.forName("icyllis.modernui.mc.FontResourceManager");
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                instance = l.findStatic(manager, "getInstance", MethodType.methodType(manager));
                lookup = l.findVirtual(manager, "lookupEmojiShortcode", MethodType.methodType(String.class, String.class));
                try {
                    enabled = Class.forName("icyllis.modernui.mc.ModernUIClient").getField("sEmojiShortcodes");
                } catch (ReflectiveOperationException e) {
                    enabled = null; // an older or newer Modern UI without the switch: on
                }
            } catch (ClassNotFoundException e) {
                instance = lookup = null; // no Modern UI: nothing to do
            } catch (ReflectiveOperationException | RuntimeException e) {
                instance = lookup = null;
                LogOnce.warn(Camafy.LOGGER, "camafy-emoji-resolve", "[Camafy] Modern UI's emoji shortcodes could not be reached; they work in its chat box only: {}", e.toString());
            }
            resolved = true;
        }
    }

    // ---- the hooks --------------------------------------------------------------------------------------------------

    /** A character was typed into the open screen ({@code KeyboardHandler.charTyped}'s return). */
    public static void afterCharTyped(int codePoint) {
        if (codePoint != ':' || replacing) return;
        Screen screen = Minecraft.getInstance().screen;
        if (screen == null || screen instanceof ChatScreen || screen instanceof AbstractCommandBlockEditScreen) return;
        EditBox box = typingBox(screen);
        if (box == null || !active()) return;
        String value = box.getValue();
        if (value.startsWith("/")) return;
        int caret = box.getCursorPosition();
        int start = codeStart(value, caret);
        if (start < 0) return;
        String emoji = emojiFor(value.substring(start, caret));
        if (emoji == null) return;
        replacing = true;
        try {
            box.setCursorPosition(caret);
            box.setHighlightPos(start);
            box.insertText(emoji);
            replaced++;
        } finally {
            replacing = false;
        }
    }

    /** A character was typed into a sign's or a book's text ({@code TextFieldHelper.charTyped}'s return). */
    public static void afterCharTyped(TextFieldHelper field, char c, Supplier<String> text, int caret) {
        if (c != ':' || replacing) return;
        if (!active()) return;
        String value = text.get();
        if (value == null) return;
        int start = codeStart(value, caret);
        if (start < 0) return;
        String emoji = emojiFor(value.substring(start, caret));
        if (emoji == null) return;
        replacing = true;
        try {
            field.setSelectionRange(start, caret);
            field.insertText(emoji);
            replaced++;
        } finally {
            replacing = false;
        }
    }

    /** Where the shortcode that ends at {@code caret} (just after its closing colon) starts, or -1. */
    static int codeStart(String value, int caret) {
        if (caret < 3 || caret > value.length() || value.charAt(caret - 1) != ':') return -1;
        int start = value.lastIndexOf(':', caret - 2);
        if (start < 0 || caret - start > 64) return -1;
        // a code begins the text or follows a space or a sign, never a letter or digit: "minecraft:fire:" typed in a
        // config box or a JSON field stays an id
        if (start > 0 && Character.isLetterOrDigit(value.charAt(start - 1))) return -1;
        return CODE.matcher(value).region(start, caret).matches() ? start : -1;
    }

    /** The box the player types in: the focused child down the screen's focus path, else a focused box among its children. */
    @Nullable
    static EditBox typingBox(Screen screen) {
        GuiEventListener at = screen.getFocused();
        for (int depth = 0; at != null && depth < 16; depth++) {
            if (at instanceof EditBox box) return box.canConsumeInput() ? box : null;
            at = at instanceof ContainerEventHandler c ? c.getFocused() : null;
        }
        // a screen that hands keys to its box itself without making it the focused child (the creative search)
        for (GuiEventListener l : screen.children()) {
            if (l instanceof EditBox box && box.canConsumeInput()) return box;
        }
        return null;
    }
}
