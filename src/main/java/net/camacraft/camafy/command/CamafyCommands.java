package net.camacraft.camafy.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /camafy}: every command Camafy (and a mod built on it) has, in one place to tab through. The owner (2026-10-24):
 * "there are a lot of commands to keep track of ... someone who forgot camafy commands can do /camafy". Each
 * {@code /camafy <name> ...} is the command {@code /<name> ...} itself (a Brigadier redirect, with its permission), so the
 * short forms stay and the two can't drift apart; {@code /camafy} alone lists them with a line each.
 *
 * <p>A mod adds its own with {@link #add} before commands are registered (its constructor or common setup): the name of
 * a root command it registers, and a line for the list. Since 0.1.50.</p>
 */
public final class CamafyCommands {
    private static final Map<String, String> COMMANDS = new LinkedHashMap<>();

    static {
        add("planet", "VS Genesis' planets, moons and stars: list, info, orbit, create, moon, add, remove, star, set, delete");
        add("dimensions", "close and open worlds: list, close, open (and worlds.redirectedDimensions in camafy-common.toml)");
        add("weather", "local weather: start a weather here or at a place, for a time, over a radius; clear it");
        add("combat", "combat tags: your own, status, tag, untag, bodies of players who logged out, config");
    }

    private CamafyCommands() {
    }

    /** Lists the root command {@code name} under {@code /camafy}, with a line saying what it does. */
    public static synchronized void add(String name, String description) {
        COMMANDS.put(name, description);
    }

    public static void init(IEventBus forge) {
        // last, so every command it points at is registered already
        forge.addListener(EventPriority.LOWEST, (RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static synchronized void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("camafy").executes(ctx -> {
            StringBuilder out = new StringBuilder("Camafy's commands (also as /<name>):");
            int n = 0;
            for (Map.Entry<String, String> e : COMMANDS.entrySet()) {
                CommandNode<CommandSourceStack> node = d.getRoot().getChild(e.getKey());
                if (node == null || !node.canUse(ctx.getSource())) continue;
                out.append("\n /camafy ").append(e.getKey()).append(": ").append(e.getValue());
                n++;
            }
            ctx.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
            return n;
        });
        for (String name : COMMANDS.keySet()) {
            CommandNode<CommandSourceStack> node = d.getRoot().getChild(name);
            if (node == null) continue;
            LiteralArgumentBuilder<CommandSourceStack> alias = Commands.literal(name).requires(node.getRequirement());
            if (node.getChildren().isEmpty()) {
                // 0.1.145: a command without arguments (CamaCraft Networking's /hub) is run, not redirected to. Brigadier
                // counts two literal nodes with the same name, children and command as equal whatever they redirect to,
                // so a redirecting alias equals its own target: Forge's per-player copy of the tree (a map keyed by node)
                // then puts the alias in the target's place, and the commands packet numbers the two as one node that
                // redirects to itself. The client overflows its stack reading it and nobody can join. Zero Point
                // Systems 2.6.4's rewrite of the packet's numbering hid this; 2.7.1 dropped it.
                if (node.getCommand() == null && node.getRedirect() == null) continue;
                if (node.getCommand() != null) alias.executes(node.getCommand());
                if (node.getRedirect() != null && node.getRedirect() != node) {
                    alias.forward(node.getRedirect(), node.getRedirectModifier(), node.isFork());
                }
            } else {
                alias.redirect(node);
                if (node.getCommand() != null) alias.executes(node.getCommand());
            }
            root.then(alias);
        }
        // every staff permission the pack's commands ask for, for whoever sets the permissions mod up
        root.then(Commands.literal("permissions").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.camafy.permissions", 3)).executes(ctx -> {
            java.util.List<net.camacraft.camafy.permission.Permissions.Entry> known = net.camacraft.camafy.permission.Permissions.known();
            StringBuilder list = new StringBuilder(known.size() + " permissions (the operator level that also opens each; \"file\": set in "
                    + net.camacraft.camafy.permission.Permissions.FILE + "):");
            java.util.Collection<net.minecraftforge.server.permission.nodes.PermissionNode<?>> registered =
                    net.minecraftforge.server.permission.PermissionAPI.getRegisteredNodes();
            for (net.camacraft.camafy.permission.Permissions.Entry entry : known) {
                int level = net.camacraft.camafy.permission.Permissions.levelOf(entry);
                list.append("\n ").append(entry.id()).append(" (").append(level).append(")");
                // 0.1.143: the server owner's file sets another level than the code asked for
                if (level != entry.level()) list.append(" (file; the code's ").append(entry.level()).append(")");
                // one first asked for after the server started is known to the permissions mod from the next start
                if (!registered.contains(entry.node())) list.append(" (from the next start)");
            }
            java.util.List<String> problems = net.camacraft.camafy.permission.Permissions.problems();
            if (!problems.isEmpty()) list.append("\n").append(problems.size()).append(" problem(s) in ").append(net.camacraft.camafy.permission.Permissions.FILE).append(": ").append(String.join("; ", problems));
            ctx.getSource().sendSuccess(() -> Component.literal(list.toString()), false);
            return known.size();
        })
                // 0.1.143: the server owner's levels read again (config/camafy-permissions.json)
                .then(Commands.literal("reload").executes(ctx -> {
                    java.util.List<String> problems = net.camacraft.camafy.permission.Permissions.reload();
                    int n = net.camacraft.camafy.permission.Permissions.fileEntries().size();
                    if (problems.isEmpty()) ctx.getSource().sendSuccess(() -> Component.literal("Read " + n + " permission level(s) from " + net.camacraft.camafy.permission.Permissions.FILE + "."), true);
                    else ctx.getSource().sendFailure(Component.literal("Read " + n + " permission level(s) from " + net.camacraft.camafy.permission.Permissions.FILE + ", with " + problems.size() + " problem(s): " + String.join("; ", problems)));
                    return n;
                })));
        // 0.1.110: the patches for other mods and the game, on or off and why
        root.then(net.camacraft.camafy.patch.PatchCommand.node());
        // 0.1.134: what holds each world's chunks in memory (holders, tickets by type, the heap)
        root.then(ChunksCommand.node());
        d.register(root);
    }
}
