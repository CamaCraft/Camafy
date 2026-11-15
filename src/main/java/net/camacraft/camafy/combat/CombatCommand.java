package net.camacraft.camafy.combat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /combat}: a player's own tag ({@code /combat}), and for operators {@code status <player>}, {@code tag <players>
 * [seconds]}, {@code untag <players>}, {@code bodies} and {@code config [<name> [<value>]]} (every {@code [combat]} value of
 * {@code camafy-common.toml}, written to the file at once; {@code config blockedCommands add|remove <command>}).
 * @since 0.1.51
 */
public final class CombatCommand {
    private CombatCommand() {}

    public static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> config = Commands.literal("config").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.combat.config", 2))
                .executes(CombatCommand::listConfig);
        for (Map.Entry<String, ForgeConfigSpec.ConfigValue<?>> entry : CombatConfig.SETTINGS.entrySet()) {
            String name = entry.getKey();
            ForgeConfigSpec.ConfigValue<?> value = entry.getValue();
            LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(name).executes(c -> show(c, name, value));
            if (value instanceof ForgeConfigSpec.BooleanValue bool) {
                node.then(Commands.argument("value", BoolArgumentType.bool())
                        .executes(c -> set(c, name, bool, BoolArgumentType.getBool(c, "value"))));
            } else if (value instanceof ForgeConfigSpec.IntValue integer) {
                node.then(Commands.argument("value", IntegerArgumentType.integer(1, 3600))
                        .executes(c -> set(c, name, integer, IntegerArgumentType.getInteger(c, "value"))));
            } else {
                @SuppressWarnings("unchecked")
                ForgeConfigSpec.ConfigValue<List<? extends String>> list = (ForgeConfigSpec.ConfigValue<List<? extends String>>) value;
                node.then(Commands.literal("add").then(Commands.argument("command", StringArgumentType.word())
                                .executes(c -> editList(c, name, list, StringArgumentType.getString(c, "command"), true))))
                        .then(Commands.literal("remove").then(Commands.argument("command", StringArgumentType.word())
                                .executes(c -> editList(c, name, list, StringArgumentType.getString(c, "command"), false))));
            }
            config.then(node);
        }
        d.register(Commands.literal("combat")
                .executes(CombatCommand::self)
                .then(Commands.literal("status").executes(CombatCommand::self)
                        .then(Commands.argument("player", EntityArgument.player()).requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.combat.status", 2))
                                .executes(c -> status(c, EntityArgument.getPlayer(c, "player")))))
                .then(Commands.literal("tag").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.combat.tag", 2))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(c -> tag(c, CombatConfig.tagSeconds()))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600))
                                        .executes(c -> tag(c, IntegerArgumentType.getInteger(c, "seconds"))))))
                .then(Commands.literal("untag").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.combat.tag", 2))
                        .then(Commands.argument("players", EntityArgument.players()).executes(CombatCommand::untag)))
                .then(Commands.literal("bodies").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.combat.bodies", 2)).executes(CombatCommand::bodies))
                .then(config));
    }

    private static int self(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        return status(c, c.getSource().getPlayerOrException());
    }

    private static int status(CommandContext<CommandSourceStack> c, ServerPlayer p) {
        int s = Combat.secondsLeft(p);
        String who = p == c.getSource().getEntity() ? "You are" : p.getGameProfile().getName() + " is";
        c.getSource().sendSuccess(() -> Component.literal(s > 0 ? who + " in combat for " + s + " s more" : who + " not in combat"), false);
        return s;
    }

    private static int tag(CommandContext<CommandSourceStack> c, int seconds) throws CommandSyntaxException {
        if (!CombatConfig.enabled()) {
            c.getSource().sendFailure(Component.literal("Combat tags are off (/combat config enabled true)"));
            return 0;
        }
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) {
            Combat.tag(p, seconds);
            n++;
        }
        int count = n;
        c.getSource().sendSuccess(() -> Component.literal("Put " + count + " player(s) in combat for " + seconds + " s"), true);
        return n;
    }

    private static int untag(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) {
            Combat.untag(p);
            n++;
        }
        int count = n;
        c.getSource().sendSuccess(() -> Component.literal("Took " + count + " player(s) out of combat"), true);
        return n;
    }

    private static int bodies(CommandContext<CommandSourceStack> c) {
        List<String> lines = CombatBodies.describe(c.getSource().getServer());
        c.getSource().sendSuccess(() -> Component.literal(lines.isEmpty() ? "No bodies of logged-out players"
                : "Bodies of players who logged out in combat:\n " + String.join("\n ", lines)), false);
        return lines.size();
    }

    private static int listConfig(CommandContext<CommandSourceStack> c) {
        StringBuilder out = new StringBuilder("[combat] in camafy-common.toml (/combat config <name> <value>):");
        for (Map.Entry<String, ForgeConfigSpec.ConfigValue<?>> e : CombatConfig.SETTINGS.entrySet()) {
            out.append("\n ").append(e.getKey()).append(" = ").append(read(e.getValue()));
        }
        c.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
        return CombatConfig.SETTINGS.size();
    }

    private static int show(CommandContext<CommandSourceStack> c, String name, ForgeConfigSpec.ConfigValue<?> value) {
        c.getSource().sendSuccess(() -> Component.literal(name + " = " + read(value)), false);
        return 1;
    }

    private static <T> int set(CommandContext<CommandSourceStack> c, String name, ForgeConfigSpec.ConfigValue<T> value, T to) {
        value.set(to);
        value.save();
        c.getSource().sendSuccess(() -> Component.literal("combat." + name + " = " + to), true);
        return 1;
    }

    private static int editList(CommandContext<CommandSourceStack> c, String name, ForgeConfigSpec.ConfigValue<List<? extends String>> value,
                                String word, boolean add) {
        String w = word.trim().toLowerCase(Locale.ROOT).replaceFirst("^/", "");
        List<String> list = new ArrayList<>(value.get());
        boolean changed = add ? !list.contains(w) && list.add(w) : list.remove(w);
        if (!changed) {
            c.getSource().sendFailure(Component.literal(add ? w + " is already in " + name : w + " isn't in " + name));
            return 0;
        }
        value.set(list);
        value.save();
        c.getSource().sendSuccess(() -> Component.literal("combat." + name + " = " + list), true);
        return 1;
    }

    private static Object read(ForgeConfigSpec.ConfigValue<?> value) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return value.getDefault() + " (file not loaded)";
        }
    }
}
