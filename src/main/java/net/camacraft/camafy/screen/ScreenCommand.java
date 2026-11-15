package net.camacraft.camafy.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * {@code /screen}: open, show, update and close server-sent screens for players, and read the folder again.
 * <ul>
 *   <li>{@code /screen open <players> <id>}: a screen of {@code config/camafy/screens/};</li>
 *   <li>{@code /screen show <players> <json>}: a screen written in the command;</li>
 *   <li>{@code /screen update <players> <element> <json>}: fields of an element of the open screen;</li>
 *   <li>{@code /screen close <players>}, {@code /screen list}, {@code /screen reload}.</li>
 * </ul>
 * Permissions: {@code camafy.command.screen} (open, close, list) and {@code camafy.command.screen.edit} (show,
 * update, reload: screens written at run time), both standing for operator level 2.
 */
final class ScreenCommand {
    private ScreenCommand() {}

    static void init(IEventBus forge) {
        CamafyCommands.add("screen", "server-sent screens: open, show, update, close, list, reload (config/camafy/screens/)");
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        var use = Permissions.require("camafy", "command.screen", 2);
        var edit = Permissions.require("camafy", "command.screen.edit", 2);
        d.register(Commands.literal("screen").requires(source -> use.test(source) || edit.test(source))
                .then(Commands.literal("open").requires(use)
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(ScreenFiles.ids(), b))
                                        .executes(ScreenCommand::open))))
                .then(Commands.literal("show").requires(edit)
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("json", StringArgumentType.greedyString()).executes(ScreenCommand::show))))
                .then(Commands.literal("update").requires(edit)
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("element", StringArgumentType.string())
                                        .then(Commands.argument("json", StringArgumentType.greedyString()).executes(ScreenCommand::update)))))
                .then(Commands.literal("close").requires(use)
                        .then(Commands.argument("players", EntityArgument.players()).executes(ScreenCommand::close)))
                .then(Commands.literal("list").requires(use).executes(ScreenCommand::list))
                .then(Commands.literal("reload").requires(edit).executes(ScreenCommand::reload)));
    }

    private static int open(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        String id = StringArgumentType.getString(c, "id");
        ScreenDef def = ScreenFiles.get(id);
        if (def == null) {
            c.getSource().sendFailure(Component.literal("No screen \"" + id + "\" in config/camafy/screens/ (/screen reload reads the folder again)"));
            return 0;
        }
        return openFor(c, EntityArgument.getPlayers(c, "players"), def);
    }

    private static int show(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ScreenDef def;
        try {
            def = ScreenDef.parse(StringArgumentType.getString(c, "json"));
        } catch (ScreenDef.Invalid e) {
            c.getSource().sendFailure(Component.literal("Not a screen: " + String.join("; ", e.problems())));
            return 0;
        }
        return openFor(c, EntityArgument.getPlayers(c, "players"), def);
    }

    private static int openFor(CommandContext<CommandSourceStack> c, Collection<ServerPlayer> players, ScreenDef def) {
        int screens = 0, chests = 0, none = 0;
        for (ServerPlayer p : players) {
            switch (ServerScreens.open(p, def, null)) {
                case SCREEN -> screens++;
                case CHEST -> chests++;
                default -> none++;
            }
        }
        int s = screens, ch = chests, n = none;
        c.getSource().sendSuccess(() -> Component.literal("Screen \"" + def.id() + "\": " + s + " shown, " + ch + " as a chest menu"
                + (n > 0 ? ", " + n + " not shown (no Camafy on their client, and the screen does not fit a chest menu)" : "")), true);
        return screens + chests;
    }

    private static int update(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        JsonObject fields;
        try {
            JsonElement e = JsonParser.parseString(StringArgumentType.getString(c, "json"));
            if (!e.isJsonObject()) throw new IllegalArgumentException("not an object");
            fields = e.getAsJsonObject();
        } catch (RuntimeException e) {
            c.getSource().sendFailure(Component.literal("The fields are a JSON object, e.g. {\"value\": 40}: " + e.getMessage()));
            return 0;
        }
        String element = StringArgumentType.getString(c, "element");
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) if (ServerScreens.update(p, element, fields)) n++;
        int done = n;
        if (done == 0) c.getSource().sendFailure(Component.literal("Nothing updated (no screen open, no such element, or the change was refused: see the log)"));
        else c.getSource().sendSuccess(() -> Component.literal("Updated \"" + element + "\" for " + done + " player(s)"), true);
        return done;
    }

    private static int close(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) if (ServerScreens.close(p)) n++;
        int done = n;
        c.getSource().sendSuccess(() -> Component.literal("Closed " + done + " screen(s)"), true);
        return done;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        StringBuilder out = new StringBuilder("Screens in config/camafy/screens: ");
        List<String> ids = ScreenFiles.ids();
        out.append(ids.isEmpty() ? "none" : String.join(", ", ids));
        Map<String, String> open = ServerScreens.openScreens(c.getSource().getServer());
        out.append("\nOpen: ").append(open.isEmpty() ? "none" : "");
        for (Map.Entry<String, String> e : open.entrySet()) out.append("\n ").append(e.getKey()).append(": ").append(e.getValue());
        out.append("\nReports from clients: ").append(ServerScreens.passed()).append(" taken, ").append(ServerScreens.dropped()).append(" dropped ").append(ServerScreens.droppedBy());
        c.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
        return ids.size();
    }

    private static int reload(CommandContext<CommandSourceStack> c) {
        List<String> problems = ScreenFiles.reload();
        int n = ScreenFiles.ids().size();
        c.getSource().sendSuccess(() -> Component.literal("Read " + n + " screen(s) from config/camafy/screens/" + (problems.isEmpty() ? "" : "; " + problems.size() + " could not be read:")), true);
        for (String p : problems) c.getSource().sendFailure(Component.literal(p));
        return n;
    }
}
