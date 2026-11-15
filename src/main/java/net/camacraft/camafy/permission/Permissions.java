package net.camacraft.camafy.permission;

import net.camacraft.camafy.Camafy;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.permission.PermissionAPI;
import net.minecraftforge.server.permission.events.PermissionGatherEvent;
import net.minecraftforge.server.permission.nodes.PermissionNode;
import net.minecraftforge.server.permission.nodes.PermissionTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Staff permissions for the pack's commands (0.1.89). A command that used to ask for an operator level asks here for
 * a named permission, {@code <modid>.<name>} (by convention {@code <modid>.command.<command>[.<part>]}), through
 * Forge's permission API. A permissions mod on the server (LuckPerms) answers it, so a moderator can be given
 * {@code /network ban} or {@code /garage owner} without being made an operator. The operator level the command asked
 * for before still opens it, for operators, the console, RCON, command blocks and functions alike: nothing changes
 * on a server that sets nothing up, and a permission only ever adds people. Only a player's own command is judged by
 * that player's permission: one run as a player by something else ({@code /execute as}) goes by its source's level,
 * as in the game, so a command block cannot borrow a moderator's rights.
 * <pre>{@code
 * Commands.literal("garage").then(Commands.literal("owner")
 *         .requires(Permissions.require("valkyriengarages", "command.garage.admin", 2)) ...
 * if (Permissions.has(player, "camafy", "itemban.exempt", 2)) ...
 * }</pre>
 * A permission is made known to Forge the first time it is asked for, and Forge collects the known ones as a server
 * starts, after the commands are registered: ask for a permission while registering commands (as {@link #require}
 * does) or earlier, and the permissions mod lists it. One first asked for later still works by its operator level
 * until the next start. {@link #known()} lists them all ({@code /camafy permissions}).
 */
public final class Permissions {
    /** A permission and the operator level that stands for it where nothing else answers. */
    public record Entry(PermissionNode<Boolean> node, int level) {
        public String id() {
            return node.getNodeName();
        }
    }

    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();

    private Permissions() {}

    /** Forge asks for the permissions as a server starts. Called once from Camafy's setup. */
    public static void gather(PermissionGatherEvent.Nodes event) {
        for (Entry entry : ENTRIES.values()) {
            try {
                event.addNodes(entry.node());
            } catch (RuntimeException e) {
                // another mod registered a permission of the same name: ours answers by its operator level
                Camafy.LOGGER.warn("[Camafy] the permission {} could not be registered: {}", entry.id(), e.toString());
            }
        }
    }

    /** The permission {@code <modid>.<name>}, made on first use; {@code level} is the operator level that stands for it. */
    public static Entry entry(String modid, String name, int level) {
        return ENTRIES.computeIfAbsent(modid + "." + name, id -> new Entry(new PermissionNode<>(modid, name, PermissionTypes.BOOLEAN,
                (player, uuid, context) -> player != null && player.hasPermissions(level)), level));
    }

    /** For a command's {@code requires}: whoever runs it has the permission (a player), or the operator level (anything else). */
    public static Predicate<CommandSourceStack> require(String modid, String name, int level) {
        Entry entry = entry(modid, name, level);
        return source -> has(source, entry);
    }

    public static boolean has(CommandSourceStack source, String modid, String name, int level) {
        return has(source, entry(modid, name, level));
    }

    public static boolean has(ServerPlayer player, String modid, String name, int level) {
        return has(player, entry(modid, name, level));
    }

    private static boolean has(CommandSourceStack source, Entry entry) {
        if (source.hasPermission(entry.level())) return true;
        // the player who typed it, not one a command block or the console runs it as
        return source.source instanceof ServerPlayer player && source.getEntity() == player && has(player, entry);
    }

    private static boolean has(ServerPlayer player, Entry entry) {
        if (player.hasPermissions(entry.level())) return true;
        try {
            return PermissionAPI.getPermission(player, entry.node());
        } catch (RuntimeException e) {
            // not registered with the permission handler (first asked for after the server started), or the handler failed
            return false;
        }
    }

    /** Every permission asked for so far, by name. */
    public static List<Entry> known() {
        List<Entry> out = new ArrayList<>(ENTRIES.values());
        out.sort((a, b) -> a.id().compareTo(b.id()));
        return out;
    }
}
