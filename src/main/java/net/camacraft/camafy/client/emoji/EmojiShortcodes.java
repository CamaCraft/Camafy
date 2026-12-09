package net.camacraft.camafy.client.emoji;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.util.log.LogOnce;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.MessageArgument;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.regex.Matcher;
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
 *
 * <p>Commands typed in the chat box (0.1.146): Modern UI leaves any chat line that starts with "/" alone, so a code in
 * a whisper ({@code /msg Bob hi :fire:}), a reply, a party or channel line or {@code /me} reached the other player as
 * typed. Here a command's message text takes its codes as a chat line does: every code in the text of a message
 * argument ({@code minecraft:message}, which {@code /msg}, {@code /r}, {@code /p}, {@code /me} and {@code /say} take,
 * or a greedy string, such as a report's reason) becomes its emoji as the box changes ({@code ChatScreen.onEdited},
 * typed, pasted or completed), and a code begun there is completed from Modern UI's list as in chat
 * ({@code CommandSuggestions.updateCommandInfo}). Where the message begins is the client's own parse of the command
 * with the server's command tree, asked only when a code with an emoji is in the line; a name, an id or a selector
 * before it is never touched. Undoing a replacement (Modern UI's undo) leaves the code as typed.</p>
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
    /** Of those, how many in a command's message text, and how many times codes were offered there (for the pack harness). */
    private static int replacedInCommands;
    private static int offeredInCommands;
    /** Modern UI's codes that begin with a letter ({@code getEmojiShortcodes(char)}), and its undo state of a box. */
    @Nullable
    private static MethodHandle prefixed;
    @Nullable
    private static MethodHandle undoManager;
    @Nullable
    private static MethodHandle inUndo;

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

    public static int replacedInCommands() {
        return replacedInCommands;
    }

    public static int offeredInCommands() {
        return offeredInCommands;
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
                try {
                    prefixed = l.findVirtual(manager, "getEmojiShortcodes", MethodType.methodType(List.class, char.class));
                } catch (ReflectiveOperationException e) {
                    prefixed = null; // no list to complete from: codes are still replaced
                }
                try {
                    Class<?> box = Class.forName("icyllis.modernui.mc.IModernEditBox");
                    Class<?> undo = Class.forName("icyllis.modernui.core.UndoManager");
                    undoManager = l.findVirtual(box, "modernUI_MC$getUndoManager", MethodType.methodType(undo));
                    inUndo = l.findVirtual(undo, "isInUndo", MethodType.methodType(boolean.class));
                } catch (ReflectiveOperationException e) {
                    undoManager = inUndo = null; // no undo of Modern UI's: nothing to wait for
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

    // ---- commands in the chat box (0.1.146) ---------------------------------------------------------------------------

    /**
     * The chat box changed ({@code ChatScreen.onEdited}, before the game reads the line): in a command, every code in
     * the text of its message argument becomes its emoji, as Modern UI does for a chat line. Nothing is parsed unless
     * the line holds a code with an emoji.
     */
    public static void chatEdited(@Nullable EditBox box) {
        if (replacing || box == null) return;
        String value = box.getValue();
        if (value.length() < 4 || value.charAt(0) != '/' || value.indexOf(':') < 0) return;
        if (!active() || inUndo(box)) return;
        int textStart = Integer.MIN_VALUE;
        int from = 1;
        for (int guard = 0; guard < 128; guard++) {
            value = box.getValue();
            if (from >= value.length()) return;
            Matcher m = CODE.matcher(value);
            if (!m.find(from)) return;
            int start = m.start(), end = m.end();
            // the closing colon may open the next code: look on from it
            from = end - 1;
            if (Character.isLetterOrDigit(value.charAt(start - 1))) continue;
            String emoji = emojiFor(value.substring(start, end));
            if (emoji == null) continue;
            if (textStart == Integer.MIN_VALUE) textStart = messageStart(value);
            if (textStart < 0) return;
            if (start < textStart) continue;
            int caret = box.getCursorPosition();
            replacing = true;
            try {
                box.setCursorPosition(end);
                box.setHighlightPos(start);
                box.insertText(emoji);
                // a caret elsewhere in the line (a paste in the middle) stays where it was in the text
                if (caret != end) {
                    int moved = caret > end ? caret - (end - start) + emoji.length() : caret;
                    box.setCursorPosition(Math.min(moved, box.getValue().length()));
                    box.setHighlightPos(box.getCursorPosition());
                }
                replaced++;
                replacedInCommands++;
            } finally {
                replacing = false;
            }
            from = start + 1;
        }
    }

    /**
     * Modern UI's codes that complete the code being typed at the box's caret in a command's message text, for
     * {@code CommandSuggestions} to show as the chat box does for a chat line; null when the word at the caret is no
     * code there (the command's own completions stay).
     */
    @Nullable
    public static CompletableFuture<Suggestions> commandCompletions(@Nullable Screen screen, @Nullable EditBox box,
                                                                     @Nullable ParseResults<SharedSuggestionProvider> parse) {
        if (!(screen instanceof ChatScreen) || box == null || parse == null) return null;
        String value = box.getValue();
        int caret = box.getCursorPosition();
        if (caret < 4 || caret > value.length() || value.charAt(0) != '/') return null;
        int word = caret;
        while (word > 0 && !Character.isWhitespace(value.charAt(word - 1))) word--;
        if (caret - word < 2 || value.charAt(word) != ':') return null;
        if (!active() || prefixed == null) return null;
        int textStart = messageStart(parse);
        if (textStart < 0 || word < textStart) return null;
        List<String> codes = codesFor(value.charAt(word + 1));
        if (codes.isEmpty()) return null;
        offeredInCommands++;
        return SharedSuggestionProvider.suggest(codes, new SuggestionsBuilder(value.substring(0, caret), word));
    }

    /** Where the message text of the command in {@code line} ("/msg Bob hi") begins, or -1 when it has none. */
    static int messageStart(String line) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return -1;
        try {
            StringReader reader = new StringReader(line);
            reader.skip();
            return messageStart(connection.getCommands().parse(reader, connection.getSuggestionsProvider()));
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Where the parsed command's message argument begins (in the whole line, the slash counted), or -1. */
    static int messageStart(ParseResults<SharedSuggestionProvider> parse) {
        int start = -1;
        CommandContextBuilder<SharedSuggestionProvider> context = parse.getContext();
        for (int depth = 0; context != null && depth < 16; depth++) {
            for (ParsedCommandNode<SharedSuggestionProvider> n : context.getNodes()) {
                if (n.getNode() instanceof ArgumentCommandNode<?, ?> a && isMessage(a.getType())) start = n.getRange().getStart();
            }
            context = context.getChild();
        }
        return start;
    }

    /** A message argument: vanilla's chat message ({@code /msg}, {@code /me}, {@code /say}) or a greedy string. */
    static boolean isMessage(ArgumentType<?> type) {
        return type instanceof MessageArgument
                || type instanceof StringArgumentType s && s.getType() == StringArgumentType.StringType.GREEDY_PHRASE;
    }

    @SuppressWarnings("unchecked")
    private static List<String> codesFor(char first) {
        MethodHandle get = instance, list = prefixed;
        if (get == null || list == null) return List.of();
        try {
            Object manager = get.invoke();
            Object codes = manager == null ? null : list.invoke(manager, first);
            return codes instanceof List<?> l ? (List<String>) l : List.of();
        } catch (Throwable t) {
            return List.of();
        }
    }

    /** Whether Modern UI is undoing in {@code box} (a replacement undone must stay undone, as in its chat). */
    private static boolean inUndo(EditBox box) {
        MethodHandle get = undoManager, undoing = inUndo;
        if (get == null || undoing == null) return false;
        try {
            Object manager = get.invoke(box);
            return manager != null && (boolean) undoing.invoke(manager);
        } catch (Throwable t) {
            return false;
        }
    }
}
