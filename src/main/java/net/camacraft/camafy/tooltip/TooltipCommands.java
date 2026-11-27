package net.camacraft.camafy.tooltip;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /camafy tooltip} (0.1.132): staff set up the item in their main hand before handing it out, the way
 * {@link PlainTooltips} reads it on every client. {@code plain} marks it plain (its name and lore only), {@code hide
 * <pattern>} adds a line to hide on that one stack ({@link PlainTooltips#HIDE_TAG}: plain text, {@code key:<translation
 * key>} or {@code /regex/}, as {@code [tooltips] hideLines}), {@code show <pattern>} takes one away, {@code normal}
 * takes both off, {@code info} says what the stack carries. Library code: it only writes the stack's NBT. Permission
 * {@code camafy.command.camafy.tooltip} (level 2).
 */
public final class TooltipCommands {
    private static final String NODE = "command.camafy.tooltip";
    private static final int LEVEL = 2;

    private TooltipCommands() {}

    /** Called once from {@code Camafy}. */
    public static void init(IEventBus forge) {
        Permissions.entry(Camafy.MODID, NODE, LEVEL);
        forge.addListener(TooltipCommands::register);
    }

    private static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("camafy").then(Commands.literal("tooltip")
                .requires(Permissions.require(Camafy.MODID, NODE, LEVEL))
                .executes(TooltipCommands::info)
                .then(Commands.literal("info").executes(TooltipCommands::info))
                .then(Commands.literal("plain").executes(ctx -> plain(ctx, true)))
                .then(Commands.literal("normal").executes(TooltipCommands::normal))
                .then(Commands.literal("hide").then(Commands.argument("pattern", StringArgumentType.greedyString())
                        .executes(ctx -> hide(ctx, true))))
                .then(Commands.literal("show").then(Commands.argument("pattern", StringArgumentType.greedyString())
                        .suggests((ctx, b) -> {
                            ServerPlayer p = ctx.getSource().getPlayer();
                            if (p != null) for (String s : PlainTooltips.hideLinesOf(p.getMainHandItem())) b.suggest(s);
                            return b.buildFuture();
                        })
                        .executes(ctx -> hide(ctx, false))))));
    }

    private static ItemStack held(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ItemStack stack = ctx.getSource().getPlayerOrException().getMainHandItem();
        if (stack.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("Hold the item in your main hand"));
            return null;
        }
        return stack;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ItemStack stack = held(ctx);
        if (stack == null) return 0;
        boolean plain = PlainTooltips.isPlain(stack);
        List<String> own = PlainTooltips.hideLinesOf(stack);
        ctx.getSource().sendSuccess(() -> Component.literal(stack.getHoverName().getString() + ": "
                + (plain ? "plain (its name and lore only)" : "its full tooltip")
                + (own.isEmpty() ? "" : "; lines hidden on this item: " + String.join(" | ", own))), false);
        return 1;
    }

    private static int plain(CommandContext<CommandSourceStack> ctx, boolean on) throws CommandSyntaxException {
        ItemStack stack = held(ctx);
        if (stack == null) return 0;
        if (on) PlainTooltips.mark(stack);
        else PlainTooltips.unmark(stack);
        ctx.getSource().sendSuccess(() -> Component.literal(stack.getHoverName().getString()
                + (on ? " now shows only its name and lore" : " shows its full tooltip again")), false);
        return 1;
    }

    private static int normal(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ItemStack stack = held(ctx);
        if (stack == null) return 0;
        PlainTooltips.unmark(stack);
        PlainTooltips.hideLines(stack, List.of());
        ctx.getSource().sendSuccess(() -> Component.literal(stack.getHoverName().getString() + " shows its full tooltip again"), false);
        return 1;
    }

    private static int hide(CommandContext<CommandSourceStack> ctx, boolean add) throws CommandSyntaxException {
        ItemStack stack = held(ctx);
        if (stack == null) return 0;
        String pattern = StringArgumentType.getString(ctx, "pattern").strip();
        List<String> own = new ArrayList<>(PlainTooltips.hideLinesOf(stack));
        boolean changed = add ? !own.contains(pattern) && own.add(pattern) : own.remove(pattern);
        if (!changed) {
            ctx.getSource().sendFailure(Component.literal(add ? "This item hides that line already" : "This item does not hide " + pattern));
            return 0;
        }
        PlainTooltips.hideLines(stack, own);
        ctx.getSource().sendSuccess(() -> Component.literal(stack.getHoverName().getString() + (add ? " hides " : " shows again ") + pattern
                + (own.isEmpty() ? "" : " (hidden on it: " + String.join(" | ", own) + ")")), false);
        return 1;
    }
}
