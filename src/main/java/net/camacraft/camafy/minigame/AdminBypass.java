package net.camacraft.camafy.minigame;

import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /adminbypass [on|off]}: top staff run any command of any mod in any game or lobby. While it is on,
 * {@link MatchPolicies#mayUse} says yes and {@link MatchPolicies#holdsInventory} no for that player, so the refusals of
 * a match host (Game Start's rules for CamaCraft Essentials' {@code /god}, {@code /skull}, kits and the rest) pass.
 * Per player, off after a login, and it holds only while the player still has the permission
 * {@code camafy.command.adminbypass} (operator level {@value #LEVEL}). Nothing changes until a staff member uses it.
 * @since 0.1.137
 */
public final class AdminBypass {
    public static final String NODE = "command.adminbypass";
    public static final int LEVEL = 4;
    private static final Set<UUID> ON = ConcurrentHashMap.newKeySet();

    private AdminBypass() {}

    /** Whether {@code player} has switched the bypass on and still may. */
    public static boolean active(ServerPlayer player) {
        return player != null && !ON.isEmpty() && ON.contains(player.getUUID()) && Permissions.has(player, "camafy", NODE, LEVEL);
    }

    public static void init(IEventBus forge) {
        CamafyCommands.add("adminbypass", "top staff: run any command in any game or lobby (toggle)");
        forge.addListener((RegisterCommandsEvent e) -> e.getDispatcher().register(Commands.literal("adminbypass")
                .requires(Permissions.require("camafy", NODE, LEVEL))
                .executes(c -> set(c.getSource(), null))
                .then(Commands.literal("on").executes(c -> set(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> set(c.getSource(), false)))));
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> ON.remove(e.getEntity().getUUID()));
    }

    private static int set(CommandSourceStack src, Boolean want) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        boolean on = want != null ? want : !ON.contains(p.getUUID());
        if (on) ON.add(p.getUUID());
        else ON.remove(p.getUUID());
        src.sendSuccess(() -> Component.literal(on
                ? "Admin bypass ON: games, lobbies and match rules no longer refuse your commands. /adminbypass turns it off; it ends when you log out."
                : "Admin bypass OFF: match rules apply to you again.").withStyle(on ? ChatFormatting.GOLD : ChatFormatting.GREEN), false);
        return 1;
    }
}
