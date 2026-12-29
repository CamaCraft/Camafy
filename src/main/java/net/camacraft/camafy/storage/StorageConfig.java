package net.camacraft.camafy.storage;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * {@code [storage]} in camafy-common.toml (0.1.98): the shared storage's one switch, its mode and each mode's settings.
 * {@code -Dcamafy.storage=false} switches the layer off for a run whatever the file says.
 */
public final class StorageConfig {
    private static ForgeConfigSpec.BooleanValue ENABLED;
    private static ForgeConfigSpec.ConfigValue<String> MODE;
    private static ForgeConfigSpec.ConfigValue<String> FOLDER;
    private static ForgeConfigSpec.IntValue TIMEOUT_SECONDS;
    private static ForgeConfigSpec.IntValue UPDATE_RETRIES;
    private static ForgeConfigSpec.IntValue CACHE_ENTRIES;
    private static ForgeConfigSpec.IntValue MAX_RECORD_KB;
    private static ForgeConfigSpec.BooleanValue ACCEPT_MEMBER_NAMESPACES;
    private static ForgeConfigSpec.ConfigValue<String> DB_URL;
    private static ForgeConfigSpec.ConfigValue<String> DB_USER;
    private static ForgeConfigSpec.ConfigValue<String> DB_PASSWORD;
    private static ForgeConfigSpec.ConfigValue<String> DB_PREFIX;
    private static ForgeConfigSpec.IntValue DB_POOL;

    private StorageConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Shared storage (storage.Storage): the records mods keep about players and the network (balances, unlocks,",
                "statistics), in one place every server of a network reads and writes. See docs/SHARED_STORAGE.md in Camafy's repository.").push("storage");
        ENABLED = b.comment("Off: no mod can read or write shared records (every call answers DISABLED), and the stand-in economy keeps",
                        "its balances in its own files as in 0.1.96. -Dcamafy.storage=false does the same without the file.")
                .define("enabled", true);
        MODE = b.comment("Where the records are kept:",
                        "  auto     - \"network\" when this server is a member of a CamaCraft Networking network, else \"local\" (the hub",
                        "             too). A network needs no storage setup at all: link the servers and the hub keeps everything.",
                        "  local    - files in a folder (the setting below).",
                        "  network  - every call goes to the network's hub and is carried out there, on the hub's own mode. A member",
                        "             whose link is down fails its calls; it never writes anything of its own meanwhile.",
                        "  database - a MySQL or MariaDB database ([storage.database] below), on the hub or on any server.")
                .define("mode", "auto");
        FOLDER = b.comment("The local mode's folder. Empty: camafy/storage in the world's folder. An absolute path (or one relative to the",
                        "server's folder) can be shared by several servers on one machine: every change reads the record fresh, holds",
                        "the namespace's lock file and moves the new file into place in one step, so no change is ever lost.")
                .define("folder", "");
        TIMEOUT_SECONDS = b.comment("Network mode: seconds a call waits for the hub's answer. A call whose link dropped on the way is sent again",
                        "within this time when the link is back (the hub carries each change out once, however often it is sent).")
                .defineInRange("requestTimeoutSeconds", 10, 2, 120);
        UPDATE_RETRIES = b.comment("How often Storage.update tries again when another server changed the record between its read and its write.")
                .defineInRange("updateRetries", 8, 1, 50);
        CACHE_ENTRIES = b.comment("Records kept in memory for what is shown (Storage.cached): the latest reads, changes and notices.")
                .defineInRange("cacheEntries", 20000, 0, 1_000_000);
        MAX_RECORD_KB = b.comment("The largest record, in kilobytes of JSON. Larger writes are refused.")
                .defineInRange("maxRecordKilobytes", 256, 1, 900);
        ACCEPT_MEMBER_NAMESPACES = b.comment("The hub: answer members for namespaces the hub's own mods don't register (a minigame mod that only the",
                        "games server runs). Off: only the namespaces registered on the hub.")
                .define("acceptMemberNamespaces", true);
        b.comment("The database mode's connection: MariaDB or MySQL (the bundled MariaDB driver speaks to both).").push("database");
        DB_URL = b.comment("jdbc:mariadb://host:3306/database (jdbc:mysql://... works too). Options go after a ?, as the driver reads them.")
                .define("url", "jdbc:mariadb://localhost:3306/camacraft");
        DB_USER = b.comment("The database user.")
                .define("user", "camacraft");
        DB_PASSWORD = b.comment("The user's password: the password itself, env:NAME (an environment variable) or file:path (the first line",
                        "of a file). Keep this file private when the password is in it.")
                .define("password", "");
        DB_PREFIX = b.comment("Put in front of the table's name (camafy_records), so several networks can share one database.")
                .define("tablePrefix", "camafy_");
        DB_POOL = b.comment("Connections (and threads) the database calls use.")
                .defineInRange("poolSize", 4, 1, 32);
        b.pop();
        b.pop();
    }

    /** The layer's switch. */
    public static boolean enabled() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.storage", ""))) return false;
        return ENABLED == null || ConfigUtil.getOr(ENABLED, true);
    }

    /** The configured mode ({@link StorageMode#AUTO} when the setting isn't one, with a line in the log). */
    public static StorageMode mode() {
        String text = MODE == null ? "auto" : ConfigUtil.getOr(MODE, "auto");
        StorageMode m = StorageMode.parse(text);
        if (m == null) {
            warnOnce("mode", "[storage] mode '" + text + "' isn't auto, local, network or database; auto is used");
            return StorageMode.AUTO;
        }
        return m;
    }

    /** The configured folder ("" for the world's). */
    public static String folder() {
        String f = FOLDER == null ? "" : ConfigUtil.getOr(FOLDER, "");
        return f == null ? "" : f.trim();
    }

    /** The configured folder as a path, or null when it is empty or not a path. */
    static Path folderPath() {
        String f = folder();
        if (f.isEmpty()) return null;
        try {
            Path p = Path.of(f);
            return p.isAbsolute() ? p.normalize() : FMLPaths.GAMEDIR.get().resolve(p).normalize();
        } catch (InvalidPathException e) {
            warnOnce("folder", "[storage] folder '" + f + "' isn't a path; the world's folder is used");
            return null;
        }
    }

    public static int timeoutSeconds() {
        return TIMEOUT_SECONDS == null ? 10 : ConfigUtil.getOr(TIMEOUT_SECONDS, 10);
    }

    public static int updateRetries() {
        return UPDATE_RETRIES == null ? 8 : ConfigUtil.getOr(UPDATE_RETRIES, 8);
    }

    public static int cacheEntries() {
        return CACHE_ENTRIES == null ? 20000 : ConfigUtil.getOr(CACHE_ENTRIES, 20000);
    }

    public static int maxRecordBytes() {
        return (MAX_RECORD_KB == null ? 256 : ConfigUtil.getOr(MAX_RECORD_KB, 256)) * 1024;
    }

    public static boolean acceptMemberNamespaces() {
        return ACCEPT_MEMBER_NAMESPACES == null || ConfigUtil.getOr(ACCEPT_MEMBER_NAMESPACES, true);
    }

    private static volatile String lastRaw;
    private static volatile DatabaseBackend.Settings lastSettings;

    /** The database settings as configured, the password resolved (read again only when the config changes). */
    public static DatabaseBackend.Settings database() {
        String url = DB_URL == null ? "jdbc:mariadb://localhost:3306/camacraft" : ConfigUtil.getOr(DB_URL, "jdbc:mariadb://localhost:3306/camacraft");
        String user = DB_USER == null ? "camacraft" : ConfigUtil.getOr(DB_USER, "camacraft");
        String prefix = DB_PREFIX == null ? "camafy_" : ConfigUtil.getOr(DB_PREFIX, "camafy_");
        int pool = DB_POOL == null ? 4 : ConfigUtil.getOr(DB_POOL, 4);
        String rawPassword = DB_PASSWORD == null ? "" : ConfigUtil.getOr(DB_PASSWORD, "");
        String raw = url + "\n" + user + "\n" + prefix + "\n" + pool + "\n" + rawPassword;
        DatabaseBackend.Settings cached = lastSettings;
        if (cached != null && raw.equals(lastRaw)) return cached;
        DatabaseBackend.Settings made = new DatabaseBackend.Settings(url == null ? "" : url.trim(), user == null ? "" : user.trim(),
                password(rawPassword), prefix == null ? "" : prefix.trim(), pool);
        lastSettings = made;
        lastRaw = raw;
        return made;
    }

    private static String password(String p) {
        if (p == null) return "";
        if (p.startsWith("env:")) {
            String v = System.getenv(p.substring(4).trim());
            if (v == null) warnOnce("password-env", "[storage.database] password names the environment variable " + p.substring(4).trim() + ", which isn't set");
            return v == null ? "" : v;
        }
        if (p.startsWith("file:")) {
            try {
                Path file = Path.of(p.substring(5).trim());
                if (!file.isAbsolute()) file = FMLPaths.GAMEDIR.get().resolve(file);
                String text = Files.readString(file, StandardCharsets.UTF_8);
                int nl = text.indexOf('\n');
                return (nl < 0 ? text : text.substring(0, nl)).trim();
            } catch (IOException | InvalidPathException e) {
                warnOnce("password-file", "[storage.database] password names the file " + p.substring(5).trim() + ", which can't be read: " + e.getMessage());
                return "";
            }
        }
        return p;
    }

    private static final java.util.Set<String> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static void warnOnce(String what, String line) {
        if (WARNED.add(what + line)) Camafy.LOGGER.warn("[Camafy] {}", line);
    }
}
