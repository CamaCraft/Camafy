package net.camacraft.camafy.portal.ticket;

import com.mojang.brigadier.CommandDispatcher;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** {@code /portalticket status|reload}: what the dimension tickets are doing, and reading their file again. */
final class TicketCommand {
    private TicketCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("portalticket")
                .requires(Permissions.require("camafy", "command.portalticket", 2))
                .then(Commands.literal("status").executes(c -> {
                    String status = DimensionTickets.status();
                    c.getSource().sendSuccess(() -> Component.literal("Dimension tickets: " + status), false);
                    return 1;
                }))
                .then(Commands.literal("reload").executes(c -> {
                    String error = DimensionTickets.reload();
                    if (error.isEmpty()) {
                        c.getSource().sendSuccess(() -> Component.literal("Dimension tickets: " + DimensionTickets.FILE + " read. " + DimensionTickets.status()), true);
                        return 1;
                    }
                    c.getSource().sendFailure(Component.literal(DimensionTickets.FILE + " couldn't be read (the settings in force stay): " + error));
                    return 0;
                })));
    }
}
