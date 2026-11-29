package net.camacraft.camafy.announce;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.synchronization.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Consumer;

/**
 * {@code /setwelcome} (0.1.138; {@code camafy.command.setwelcome}, level 2): the welcome for a player's first join of the
 * network ({@code network}: the rule {@code welcome_network}, "when": "first_join") and for their first join of this
 * server ({@code server}: {@code welcome_server}, "when": "first_server_join") are two rules of
 * {@code config/camafy-announcements.json}; this command turns them on or off and edits their text and sound, writing
 * the file and reading it again (no second system: {@code /announce rules} lists them). A new rule is shown to the player
 * alone, two seconds after they join.
 * <ul>
 * <li>{@code /setwelcome <network|server>}: what it says now.</li>
 * <li>{@code ... on|off}, {@code ... message <text>}, {@code ... title <title> [| <subtitle>]},
 * {@code ... sound <id|none> [volume] [pitch]}, {@code ... test} (shows it to the sender).</li>
 * </ul>
 */
final class Welcome {
    static final String NETWORK = "welcome_network";
    static final String SERVER = "welcome_server";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private Welcome() {}

    static void register(CommandDispatcher<CommandSourceStack> d) {
        var root = Commands.literal("setwelcome").requires(Permissions.require(Camafy.MODID, "command.setwelcome", 2));
        root.then(scope("network", NETWORK, "first_join", "&6Welcome to the network, {player}!"));
        root.then(scope("server", SERVER, "first_server_join", "&6Welcome to {server}, {player}!"));
        d.register(root);
    }

    private static ArgumentBuilder<CommandSourceStack, ?> scope(String literal, String id, String when, String defaultText) {
        var node = Commands.literal(literal).executes(c -> status(c.getSource(), id));
        node.then(Commands.literal("on").executes(c -> change(c.getSource(), id, when, defaultText, o -> o.remove("enabled"), "on")));
        node.then(Commands.literal("off").executes(c -> change(c.getSource(), id, when, defaultText, o -> o.addProperty("enabled", false), "off")));
        node.then(Commands.literal("message").then(Commands.argument("text", StringArgumentType.greedyString())
                .executes(c -> change(c.getSource(), id, when, defaultText, o -> {
                    o.addProperty("chat", StringArgumentType.getString(c, "text"));
                    o.remove("enabled");
                }, "message set"))));
        node.then(Commands.literal("title").then(Commands.argument("text", StringArgumentType.greedyString())
                .executes(c -> change(c.getSource(), id, when, defaultText, o -> {
                    String raw = StringArgumentType.getString(c, "text");
                    int bar = raw.indexOf('|');
                    o.addProperty("title", bar < 0 ? raw.trim() : raw.substring(0, bar).trim());
                    if (bar < 0) o.remove("subtitle");
                    else o.addProperty("subtitle", raw.substring(bar + 1).trim());
                    o.remove("enabled");
                }, "title set"))));
        var sound = Commands.argument("sound", ResourceLocationArgument.id()).suggests(SuggestionProviders.AVAILABLE_SOUNDS);
        var volume = Commands.argument("volume", FloatArgumentType.floatArg(0f, 10f));
        var pitch = Commands.argument("pitch", FloatArgumentType.floatArg(0.5f, 2f));
        pitch.executes(c -> setSound(c, id, when, defaultText, true, true));
        volume.executes(c -> setSound(c, id, when, defaultText, true, false)).then(pitch);
        sound.executes(c -> setSound(c, id, when, defaultText, false, false)).then(volume);
        node.then(Commands.literal("sound").then(sound));
        node.then(Commands.literal("test").executes(c -> {
            AnnounceRule rule = AnnounceRules.byId(id);
            if (rule == null) return fail(c.getSource(), "It is off, or the file has a problem with it (/announce reload names them).");
            AnnounceRules.test(rule, c.getSource().getPlayerOrException(), false);
            return 1;
        }));
        return node;
    }

    private static int setSound(CommandContext<CommandSourceStack> c, String id, String when, String defaultText, boolean vol, boolean pit) {
        ResourceLocation sound = ResourceLocationArgument.getId(c, "sound");
        boolean none = sound.getNamespace().equals("minecraft") && sound.getPath().equals("none");
        float v = vol ? FloatArgumentType.getFloat(c, "volume") : 1f, p = pit ? FloatArgumentType.getFloat(c, "pitch") : 1f;
        return change(c.getSource(), id, when, defaultText, o -> {
            o.addProperty("sound", none ? "none" : sound.toString());
            if (v != 1f) o.addProperty("volume", v);
            else o.remove("volume");
            if (p != 1f) o.addProperty("pitch", p);
            else o.remove("pitch");
        }, none ? "silent" : "sound set");
    }

    private static int status(CommandSourceStack source, String id) {
        JsonObject o;
        try {
            o = find(root(), id);
        } catch (IOException | RuntimeException e) {
            return fail(source, Announcements.FILE + " can't be read: " + e.getMessage());
        }
        if (o == null) {
            source.sendSuccess(() -> Component.literal(id + " is off (nothing set yet).").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        boolean off = o.has("enabled") && !o.get("enabled").getAsBoolean();
        StringBuilder b = new StringBuilder(id).append(off ? " is off" : " is on").append(" (").append(o.get("when").getAsString()).append(")");
        for (String k : new String[] {"chat", "title", "subtitle", "sound", "volume", "pitch"}) {
            if (o.has(k)) b.append("\n ").append(k).append(": ").append(o.get(k).getAsString());
        }
        source.sendSuccess(() -> Component.literal(b.toString()).withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static synchronized int change(CommandSourceStack source, String id, String when, String defaultText, Consumer<JsonObject> edit, String what) {
        try {
            JsonObject root = root();
            JsonObject o = find(root, id);
            if (o == null) {
                o = new JsonObject();
                o.addProperty("id", id);
                o.addProperty("when", when);
                o.addProperty("to", "player");
                o.addProperty("delay", 2);
                o.addProperty("chat", defaultText);
                root.getAsJsonArray("announcements").add(o);
            }
            edit.accept(o);
            write(root);
        } catch (IOException | RuntimeException e) {
            return fail(source, Announcements.FILE + " can't be written: " + e.getMessage());
        }
        List<String> problems = Announcements.reload();
        source.sendSuccess(() -> Component.literal(id + ": " + what + ".").withStyle(ChatFormatting.GRAY), true);
        for (String p : problems) source.sendFailure(Component.literal(" - " + p));
        return 1;
    }

    /** The file as an object with an "announcements" list (a bare list or a missing file become one). */
    private static JsonObject root() throws IOException {
        Path f = Announcements.file();
        JsonObject root = new JsonObject();
        if (Files.isRegularFile(f)) {
            JsonElement el = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
            if (el.isJsonObject()) root = el.getAsJsonObject();
            else if (el.isJsonArray()) root.add("announcements", el.getAsJsonArray());
        }
        if (!root.has("announcements") || !root.get("announcements").isJsonArray()) root.add("announcements", new JsonArray());
        return root;
    }

    private static JsonObject find(JsonObject root, String id) {
        for (JsonElement e : root.getAsJsonArray("announcements")) {
            if (e.isJsonObject() && e.getAsJsonObject().has("id") && id.equalsIgnoreCase(e.getAsJsonObject().get("id").getAsString())) return e.getAsJsonObject();
        }
        return null;
    }

    private static void write(JsonObject root) throws IOException {
        Path f = Announcements.file();
        Path tmp = f.resolveSibling(Announcements.FILE + ".tmp");
        Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
