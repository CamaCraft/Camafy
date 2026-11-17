package net.camacraft.camafy.combat.blame;

import com.mojang.brigadier.CommandDispatcher;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** {@code /killcredit status|reload}: what kill credit is doing, and reading its file again. */
final class KillCreditCommand {
    private KillCreditCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("killcredit")
                .requires(Permissions.require("camafy", "command.killcredit", 2))
                .then(Commands.literal("status").executes(c -> {
                    String status = KillCredit.status();
                    c.getSource().sendSuccess(() -> Component.literal("Kill credit: " + status), false);
                    return 1;
                }))
                .then(Commands.literal("reload").executes(c -> {
                    String error = KillCredit.reload();
                    if (error.isEmpty()) {
                        c.getSource().sendSuccess(() -> Component.literal("Kill credit: " + KillCredit.FILE + " read. " + KillCredit.status()), true);
                        return 1;
                    }
                    c.getSource().sendFailure(Component.literal(KillCredit.FILE + " couldn't be read (the settings in force stay): " + error));
                    return 0;
                })));
    }
}
