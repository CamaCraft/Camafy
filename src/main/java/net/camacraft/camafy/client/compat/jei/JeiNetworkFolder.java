package net.camacraft.camafy.client.compat.jei;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JEI keeps a player's bookmarks (and lookup history) in a folder per server, named after the server list's entry the
 * client is connected through ({@code config/jei/world/server/<name> (<address>)}). A network whose servers a player
 * moves between without leaving (CamaCraft Networking) joins each server under a name and address of its own, so each
 * gets a folder of its own; and since JEI keeps running across such a move, it reads only the first server's folder at
 * the join and writes the whole list into whichever server's folder the player is on when they change a bookmark. After
 * a relog the player is back on the first server, whose folder holds the list as it was before: bookmarks made
 * anywhere else are gone from JEI (and the next change there overwrites the other server's copy).
 * <p>
 * With the patch {@code jei_network_folder} (0.1.158) JEI's folder for a multiplayer server is always that of the entry
 * the player joined by: the server whose connection was opened from the game's own connect screen (the server list,
 * direct connect, quick play, a reconnect to the hub). Moves made without that screen keep it, so every server of the
 * network reads and writes one folder. A plain server is joined through the connect screen, so nothing changes for it.
 * Singleplayer and Realms are left as JEI has them. The first time the patch serves an entry's folder, the bookmarks JEI
 * wrote into the network's other folders ({@code <name> - <server> (...)}) are added to it, newest list first, none
 * twice; a marker file ({@code camafy-network-merge.txt}) keeps that from happening again. JEI's own path functions are
 * used through method handles, so the folder is named exactly as JEI names it.
 * <p>
 * Applied by {@code mixin.client.jei.ServerConfigPathNetworkMixin} to JEI 15's {@code ServerConfigPathUtil}.
 */
public final class JeiNetworkFolder {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String MARKER = "camafy-network-merge.txt";
    private static final String BOOKMARKS = "bookmarks.json";

    /** The entry the player joined by (a copy), or null. */
    @Nullable
    private static volatile ServerData entry;
    /** The connect screen opened: the next login is a join of the player's own. */
    private static volatile boolean nextLoginIsEntry;
    private static final Set<Path> MERGED = ConcurrentHashMap.newKeySet();
    private static volatile boolean warned;
    @Nullable
    private static MethodHandle getServerPath, sanitize;
    private static boolean looked;

    private JeiNetworkFolder() {}

    public static void init(IEventBus forgeBus) {
        forgeBus.addListener(JeiNetworkFolder::onScreenOpening);
        forgeBus.addListener(JeiNetworkFolder::onLoggingIn);
    }

    private static void onScreenOpening(ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof ConnectScreen) nextLoginIsEntry = true;
    }

    private static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!nextLoginIsEntry) return;
        nextLoginIsEntry = false;
        ServerData d = Minecraft.getInstance().getCurrentServer();
        boolean local = event.getConnection() != null && event.getConnection().isMemoryConnection();
        ServerData was = entry;
        // the networking mod's own reconnects (back to the hub after a server closed, the network back up) go through the
        // connect screen under "<entry> - <server>": the same network, so the same folder
        if (was != null && d != null && !local && d.name != null && d.name.startsWith(was.name + " - ")) return;
        entry = d == null || local ? null : new ServerData(d.name, d.ip, d.isLan());
    }

    /** The entry the player joined by, for tests; null when none. */
    @Nullable
    public static ServerData entry() {
        return entry;
    }

    /**
     * JEI's world folder for the current server ({@code ServerConfigPathUtil.getWorldPath}), or null to leave JEI's own
     * answer: the patch off, singleplayer, Realms, no entry seen, or JEI's path functions missing.
     */
    @Nullable
    public static Optional<Path> folder(Path basePath) {
        if (!Patches.isOn("jei_network_folder")) return null;
        ServerData e = entry;
        if (e == null) return null;
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener listener = mc.getConnection();
        if (listener == null || listener.getConnection().isMemoryConnection() || mc.isConnectedToRealms()) return null;
        return folderFor(basePath, e);
    }

    /**
     * The folder JEI uses for the entry {@code e} under {@code basePath} (JEI's own naming), its network's other folders'
     * bookmarks added the first time; null when JEI's path functions are missing. Public for the pack harness.
     */
    @Nullable
    public static Optional<Path> folderFor(Path basePath, ServerData e) {
        if (!lookUp()) return null;
        try {
            Path relative = (Path) getServerPath.invoke(basePath, e.name, e.ip, e.isLan());
            Path folder = basePath.resolve(relative);
            if (MERGED.add(folder)) mergeOnce(folder, folder.getParent(), e);
            return Optional.of(folder);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOGGER.warn("[Camafy] JEI's folder for the server joined could not be worked out, JEI's own is kept: {}", t.toString());
            }
            return null;
        }
    }

    private static synchronized boolean lookUp() {
        if (looked) return getServerPath != null && sanitize != null;
        looked = true;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> util = Class.forName("mezz.jei.common.util.ServerConfigPathUtil");
            getServerPath = lookup.findStatic(util, "getServerPath", MethodType.methodType(Path.class, Path.class, String.class, String.class, boolean.class));
            Class<?> path = Class.forName("mezz.jei.common.util.PathUtil");
            sanitize = lookup.findStatic(path, "sanitizePathName", MethodType.methodType(String.class, String.class));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            getServerPath = null;
            sanitize = null;
            LOGGER.warn("[Camafy] JEI's server folder functions are not as expected, its folders are left as they are: {}", e.toString());
            return false;
        }
    }

    /**
     * Adds the bookmarks of the network's other folders ({@code <entry name> - <server> (...)}, beside the entry's) to
     * the entry's, once (the marker file). Newest file first; a bookmark already there is not added again.
     */
    private static void mergeOnce(Path folder, @Nullable Path serverDir, ServerData e) {
        try {
            if (serverDir == null || Files.exists(folder.resolve(MARKER)) || !Files.isDirectory(serverDir)) return;
            String prefix = (String) sanitize.invoke(e.name) + " - ";
            List<Path> files = new ArrayList<>();
            List<String> from = new ArrayList<>();
            try (DirectoryStream<Path> dirs = Files.newDirectoryStream(serverDir)) {
                for (Path dir : dirs) {
                    if (dir.equals(folder) || !Files.isDirectory(dir) || !dir.getFileName().toString().startsWith(prefix)) continue;
                    Path f = dir.resolve(BOOKMARKS);
                    if (Files.isRegularFile(f)) {
                        files.add(f);
                        from.add(dir.getFileName().toString());
                    }
                }
            }
            Files.createDirectories(folder);
            if (files.isEmpty()) {
                Files.writeString(folder.resolve(MARKER), "nothing to add\n", StandardCharsets.UTF_8);
                return;
            }
            Path own = folder.resolve(BOOKMARKS);
            if (Files.isRegularFile(own)) files.add(own);
            files.sort((a, b) -> {
                try {
                    return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));
                } catch (IOException x) {
                    return 0;
                }
            });
            Set<String> seen = new LinkedHashSet<>();
            JsonArray out = new JsonArray();
            JsonObject version = new JsonObject();
            version.addProperty("version", 1);
            out.add(version);
            int before = Files.isRegularFile(own) ? read(own).size() : 0;
            for (Path f : files) {
                for (JsonElement el : read(f)) {
                    if (seen.add(el.toString())) out.add(el);
                }
            }
            Path temp = Files.createTempFile(folder, "bookmarks", ".tmp");
            try (Writer w = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                w.write(out.toString());
            }
            try {
                Files.move(temp, own, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException x) {
                Files.move(temp, own, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(folder.resolve(MARKER), "added the bookmarks of: " + String.join(", ", from) + "\n", StandardCharsets.UTF_8);
            LOGGER.info("[Camafy] JEI: one bookmark folder for the servers of {}: {} bookmarks, {} of them from {}", e.name, seen.size(), seen.size() - before, from);
        } catch (Throwable t) {
            LOGGER.warn("[Camafy] JEI: the bookmarks of the network's other folders could not be added: {}", t.toString());
        }
    }

    /** A JEI bookmark file's entries after its version line; empty for another version or an unreadable file. */
    private static List<JsonElement> read(Path f) {
        List<JsonElement> list = new ArrayList<>();
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(r);
            if (!root.isJsonArray() || root.getAsJsonArray().isEmpty()) return list;
            JsonArray a = root.getAsJsonArray();
            JsonElement first = a.get(0);
            if (!first.isJsonObject() || !first.getAsJsonObject().has("version") || first.getAsJsonObject().get("version").getAsInt() != 1) return list;
            for (int i = 1; i < a.size(); i++) list.add(a.get(i));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[Camafy] JEI: bookmark file {} not read: {}", f, e.toString());
        }
        return list;
    }
}
