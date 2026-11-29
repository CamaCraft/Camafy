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
            LiteralArgumentBuilder<CommandSourceStack> alias = Commands.literal(name).requires(node.getRequirement()).redirect(node);
            if (node.getCommand() != null) alias.executes(node.getCommand());
            root.then(alias);
        }
        // every staff permission the pack's commands ask for, for whoever sets the permissions mod up
        root.then(Commands.literal("permissions").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.camafy.permissions", 3)).executes(ctx -> {
            java.util.List<net.camacraft.camafy.permission.Permissions.Entry> known = net.camacraft.camafy.permission.Permissions.known();
            StringBuilder list = new StringBuilder(known.size() + " permissions (the operator level that also opens each):");
            java.util.Collection<net.minecraftforge.server.permission.nodes.PermissionNode<?>> registered =
                    net.minecraftforge.server.permission.PermissionAPI.getRegisteredNodes();
            for (net.camacraft.camafy.permission.Permissions.Entry entry : known) {
                list.append("\n ").append(entry.id()).append(" (").append(entry.level()).append(")");
                // one first asked for after the server started is known to the permissions mod from the next start
                if (!registered.contains(entry.node())) list.append(" (from the next start)");
            }
            ctx.getSource().sendSuccess(() -> Component.literal(list.toString()), false);
            return known.size();
        }));
        // 0.1.110: the patches for other mods and the game, on or off and why
        root.then(net.camacraft.camafy.patch.PatchCommand.node());
        // 0.1.134: what holds each world's chunks in memory (holders, tickets by type, the heap)
        root.then(ChunksCommand.node());
        d.register(root);
    }
}
