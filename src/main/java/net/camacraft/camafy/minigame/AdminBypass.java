package net.camacraft.camafy.minigame;

import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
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
 * Since 0.1.161 it also lifts waits: every mod that asks {@link net.camacraft.camafy.permission.Bypasses#waits} skips its
 * cooldowns and warm-ups for that player (CamaCraft Essentials' teleports, kits and handcuffs), and the combat timer no
 * longer refuses their travel ({@code combat.Combat#refusal}).
 * Per player, off after a login, and it holds only while the player still has the permission
 * {@code camafy.command.adminbypass} (operator level {@value #LEVEL}). Nothing changes until a staff member uses it.
 * Since 0.1.152 each switch (and a log-out with it on) posts {@link AdminBypassEvent}, so other mods' admin modes go on
 * and off with it, and the answer names them.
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
        net.camacraft.camafy.permission.Bypasses.declare(); // camafy.bypass.waits, known before the permissions are collected (0.1.161)
        CamafyCommands.add("adminbypass", "top staff: run any command in any game or lobby, without cooldowns and warm-ups (toggle)");
        forge.addListener((RegisterCommandsEvent e) -> e.getDispatcher().register(Commands.literal("adminbypass")
                .requires(Permissions.require("camafy", NODE, LEVEL))
                .executes(c -> set(c.getSource(), null))
                .then(Commands.literal("on").executes(c -> set(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> set(c.getSource(), false)))));
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            // 0.1.152: the mods that follow the bypass (AdminBypassEvent) end their own modes with it
            if (ON.remove(e.getEntity().getUUID()) && e.getEntity() instanceof ServerPlayer p) {
                MinecraftForge.EVENT_BUS.post(new AdminBypassEvent(p, false, AdminBypassEvent.Cause.LOGOUT));
            }
        });
    }

    /**
     * Switches {@code player}'s bypass on or off as the command does (other mods' admin modes follow through
     * {@link AdminBypassEvent}) and answers the event, whose {@code changedList} names what followed. It still holds only
     * while the player has the command's permission ({@link #active}). Server thread.
     * @since 0.1.161
     */
    public static AdminBypassEvent set(ServerPlayer player, boolean on) {
        if (on) ON.add(player.getUUID());
        else ON.remove(player.getUUID());
        // 0.1.152: other mods' admin modes follow (Frontiers: Open Parties and Claims' admin modes), named in the answer
        AdminBypassEvent event = new AdminBypassEvent(player, on, AdminBypassEvent.Cause.COMMAND);
        MinecraftForge.EVENT_BUS.post(event);
        return event;
    }

    private static int set(CommandSourceStack src, Boolean want) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        boolean on = want != null ? want : !ON.contains(p.getUUID());
        AdminBypassEvent event = set(p, on);
        MutableComponent line = Component.literal(on
                ? "Admin bypass ON: games, lobbies and match rules no longer refuse your commands, and cooldowns, warm-ups and the combat timer no longer hold you. /adminbypass turns it off; it ends when you log out."
                : "Admin bypass OFF: match rules, cooldowns and warm-ups apply to you again.");
        if (!event.changedList().isEmpty()) {
            line.append(on ? " Also on: " : " Also off: ");
            for (int i = 0; i < event.changedList().size(); i++) {
                if (i > 0) line.append(", ");
                line.append(event.changedList().get(i));
            }
            line.append(".");
        }
        MutableComponent answer = line.withStyle(on ? ChatFormatting.GOLD : ChatFormatting.GREEN);
        src.sendSuccess(() -> answer, false);
        return 1;
    }
}
