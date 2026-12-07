package net.camacraft.camafy.permission;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.permission.PermissionAPI;
import net.minecraftforge.server.permission.events.PermissionGatherEvent;
import net.minecraftforge.server.permission.nodes.PermissionNode;
import net.minecraftforge.server.permission.nodes.PermissionTypes;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
 *
 * <p><b>The server owner's levels (0.1.143):</b> {@code config/camafy-permissions.json} sets any permission's operator
 * level without a permissions mod, over the level the code asked for: {@code "levels": {"camaeconomy.command.createshop": 4,
 * "camaessentials.command.*": 2, "*": 4}}. An exact name wins over a pattern, a longer pattern over a shorter one;
 * {@code *} alone is every permission. Level 4 (or 5) makes a permissions mod the only way in for players; 0 opens a
 * command to everyone. Read as the server starts and by {@code /camafy permissions reload}; the level a permissions
 * mod falls back to for a node nobody set follows it too.</p>
 */
public final class Permissions {
    /** A permission and the operator level the code asked for ({@link #levelOf} gives the level that holds). */
    public record Entry(PermissionNode<Boolean> node, int level) {
        public String id() {
            return node.getNodeName();
        }
    }

    public static final String FILE = "camafy-permissions.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();
    /** The file's exact names, and its patterns ({@code prefix.*} or {@code *}) by prefix, longest first. */
    private static volatile Map<String, Integer> exact = Map.of();
    private static volatile List<Map.Entry<String, Integer>> patterns = List.of();
    /** The level that holds for each permission asked so far (emptied when the file is read again). */
    private static final Map<String, Integer> RESOLVED = new ConcurrentHashMap<>();
    private static volatile boolean fileRead;
    private static volatile List<String> problems = List.of();
    @Nullable
    private static Path file;

    private Permissions() {}

    /** Forge asks for the permissions as a server starts. Called once from Camafy's setup. */
    public static void gather(PermissionGatherEvent.Nodes event) {
        reload();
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
        String id = modid + "." + name;
        return ENTRIES.computeIfAbsent(id, k -> new Entry(new PermissionNode<>(modid, name, PermissionTypes.BOOLEAN,
                (player, uuid, context) -> player != null && player.hasPermissions(levelOf(id, level))), level));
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
        if (source.hasPermission(levelOf(entry))) return true;
        // the player who typed it, not one a command block or the console runs it as
        return source.source instanceof ServerPlayer player && source.getEntity() == player && has(player, entry);
    }

    private static boolean has(ServerPlayer player, Entry entry) {
        if (player.hasPermissions(levelOf(entry))) return true;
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

    // ------------------------------------------------------------------ the owner's levels (0.1.143)

    /** The operator level that holds for {@code entry}: the file's where it names it, else the code's. */
    public static int levelOf(Entry entry) {
        return levelOf(entry.id(), entry.level());
    }

    /** The operator level that holds for the permission {@code id} whose code asked for {@code level}. */
    public static int levelOf(String id, int level) {
        if (!fileRead) reload();
        Integer known = RESOLVED.get(id);
        if (known != null) return known;
        Integer fromFile = fileLevel(id);
        int out = fromFile != null ? fromFile : level;
        RESOLVED.put(id, out);
        return out;
    }

    /** The level the file sets for {@code id} (an exact name first, then the longest pattern), or null. */
    @Nullable
    public static Integer fileLevel(String id) {
        Integer x = exact.get(id);
        if (x != null) return x;
        for (Map.Entry<String, Integer> p : patterns) {
            String prefix = p.getKey();
            if (prefix.isEmpty() || id.startsWith(prefix)) return p.getValue();
        }
        return null;
    }

    /** The file's entries as written (names and patterns to levels). */
    public static Map<String, Integer> fileEntries() {
        Map<String, Integer> out = new LinkedHashMap<>(exact);
        for (Map.Entry<String, Integer> p : patterns) out.put(p.getKey().isEmpty() ? "*" : p.getKey() + "*", p.getValue());
        return out;
    }

    /** The problems the last read found (empty when it read clean). */
    public static List<String> problems() {
        return problems;
    }

    /** For tests: another file (null: the config folder's). */
    public static synchronized void useFile(@Nullable Path f) {
        file = f;
        fileRead = false;
    }

    public static Path file() {
        Path f = file;
        return f != null ? f : FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Reads {@code config/camafy-permissions.json} (writes an example when there is none); the problems found. */
    public static synchronized List<String> reload() {
        fileRead = true;
        List<String> found = new ArrayList<>();
        Map<String, Integer> names = new LinkedHashMap<>();
        List<Map.Entry<String, Integer>> pats = new ArrayList<>();
        Path f = file();
        if (!Files.exists(f)) writeExample(f);
        try {
            JsonObject root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject levels = root.has("levels") && root.get("levels").isJsonObject() ? root.getAsJsonObject("levels") : new JsonObject();
            for (Map.Entry<String, JsonElement> e : levels.entrySet()) {
                String key = e.getKey().trim().toLowerCase(Locale.ROOT);
                if (!e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isNumber()) {
                    found.add(key + ": the level must be a number from 0 to 5");
                    continue;
                }
                int level = e.getValue().getAsInt();
                if (level < 0 || level > 5) {
                    found.add(key + ": the level must be from 0 to 5, not " + level);
                    continue;
                }
                if (key.equals("*")) pats.add(Map.entry("", level));
                else if (key.endsWith(".*")) pats.add(Map.entry(key.substring(0, key.length() - 1), level));
                else if (key.endsWith("*")) pats.add(Map.entry(key.substring(0, key.length() - 1), level));
                else if (key.isEmpty() || key.contains("*") || key.contains(" ")) found.add("'" + e.getKey() + "' is not a permission name or a pattern (name.*)");
                else names.put(key, level);
            }
        } catch (IOException | RuntimeException e) {
            found.add(f.getFileName() + " can't be read: " + e.getMessage());
        }
        pats.sort((a, b) -> Integer.compare(b.getKey().length(), a.getKey().length()));
        exact = Collections.unmodifiableMap(names);
        patterns = List.copyOf(pats);
        problems = List.copyOf(found);
        RESOLVED.clear();
        if (!names.isEmpty() || !pats.isEmpty()) {
            Camafy.LOGGER.info("[Camafy] {}: {} permission level(s) set by the server owner ({} pattern(s))", FILE, names.size() + pats.size(), pats.size());
        }
        if (!found.isEmpty()) Camafy.LOGGER.warn("[Camafy] {}: {} problem(s): {}", FILE, found.size(), String.join("; ", found));
        return problems;
    }

    private static void writeExample(Path f) {
        JsonObject root = new JsonObject();
        root.addProperty("_help", "The operator level of any permission the CamaCraft mods ask for (/camafy permissions lists them), over the level in "
                + "the code: 0 opens a command to everyone, 2 to operators, 4 (or 5) leaves it to a permissions mod (LuckPerms) alone. "
                + "A pattern ends in .* (every permission under it) and * alone is every permission; an exact name wins over a pattern, "
                + "a longer pattern over a shorter one. Read at the server's start and by /camafy permissions reload.");
        JsonObject example = new JsonObject();
        example.addProperty("camaeconomy.command.createshop", 4);
        example.addProperty("camaessentials.command.*", 2);
        root.add("_example", example);
        root.add("levels", new JsonObject());
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] {} could not be written: {}", f, e.toString());
        }
    }
}
