package net.camacraft.camafy.enchant;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * {@code /enchantments} (permission {@code camafy.command.enchantments}, level 3): {@code info <enchantment>} (its
 * own maximum, rarity, category and flags, and what the rules make of it), {@code list} (every enchantment a rule
 * changes), {@code reload} (the file read again and sent to every client), {@code sweep} (every online player's items
 * held to the rules now).
 *
 * @since 0.1.109
 */
public final class EnchantCommand {
    private EnchantCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext build) {
        dispatcher.register(Commands.literal("enchantments")
                .requires(Permissions.require("camafy", "command.enchantments", 3))
                .then(Commands.literal("info").then(Commands.argument("enchantment", ResourceArgument.resource(build, Registries.ENCHANTMENT))
                        .executes(EnchantCommand::info)))
                .then(Commands.literal("list").executes(EnchantCommand::list))
                .then(Commands.literal("reload").executes(EnchantCommand::reload))
                .then(Commands.literal("sweep").executes(EnchantCommand::sweep)));
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Holder.Reference<Enchantment> holder = ResourceArgument.getResource(ctx, "enchantment", Registries.ENCHANTMENT);
        String text = EnchantControl.describe(holder.value());
        if (!EnchantControl.enabled()) text += " (enchantment control is off)";
        String shown = text;
        ctx.getSource().sendSuccess(() -> Component.literal(shown), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!EnchantControl.enabled()) {
            src.sendSuccess(() -> Component.literal("Enchantment control is off ([enchantments] enabled in camafy-common.toml)."), false);
            return 0;
        }
        int n = 0;
        for (Enchantment e : BuiltInRegistries.ENCHANTMENT) {
            if (!EnchantControl.setting(e).changesAnything()) continue;
            String line = EnchantControl.describe(e);
            src.sendSuccess(() -> Component.literal(line), false);
            n++;
        }
        int count = n;
        src.sendSuccess(() -> Component.literal(count + " enchantment(s) changed by " + EnchantControl.rules() + " (config/" + EnchantControl.FILE + ")."), false);
        return n;
    }

    private static int reload(CommandContext<CommandSourceStack> ctx) {
        String error = EnchantControl.reload(ctx.getSource().getServer());
        if (!error.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("config/" + EnchantControl.FILE + " couldn't be read, the rules in force stay: " + error));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Enchantment rules: " + EnchantControl.rules() + ", sent to every client."), true);
        return 1;
    }

    private static int sweep(CommandContext<CommandSourceStack> ctx) {
        int items = 0;
        for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) items += EnchantControl.sweep(p, true);
        int changed = items;
        ctx.getSource().sendSuccess(() -> Component.literal(changed + " item(s) changed."), true);
        return changed;
    }
}
