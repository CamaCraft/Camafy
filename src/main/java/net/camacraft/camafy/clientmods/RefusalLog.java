package net.camacraft.camafy.clientmods;

import net.camacraft.camafy.Camafy;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/**
 * The record of every client Camafy refused at login (0.1.77): one line per attempt appended to
 * {@code logs/camafy-refused-clients.log} under the game directory (the server's own folder on a dedicated server),
 * the last {@value #KEPT} kept in memory for {@code /clientmods refused}, and a chat line to every online operator
 * ({@code clientMods.logRefusals}, {@code clientMods.notifyOperators}). A line holds the time in UTC, the player's name
 * and UUID, their address, why they were refused, the mods behind it, and the client's whole reported list of mod ids
 * (sorted; Forge's handshake carries no versions), so what they tried to join with can be judged afterwards.
 */
public final class RefusalLog {
    public static final String FILE = "camafy-refused-clients.log";
    static final int KEPT = 200;
    private static final Deque<Entry> RECENT = new ArrayDeque<>();

    private RefusalLog() {
    }

    /** One refused attempt. {@code client} is the mod ids the client reported. */
    public record Entry(Instant time, String name, UUID uuid, String address, ClientMods.Refusal refusal, List<String> client) {
        /** The line written to the file. */
        public String line() {
            StringBuilder sb = new StringBuilder();
            sb.append(DateTimeFormatter.ISO_INSTANT.format(time.truncatedTo(ChronoUnit.SECONDS)));
            sb.append("\tname=").append(name);
            sb.append("\tuuid=").append(uuid);
            sb.append("\taddress=").append(address);
            sb.append("\treason=").append(refusal.reason().key());
            sb.append("\tmods=").append(String.join(",", refusal.mods()));
            sb.append("\tclient=").append(String.join(",", client));
            return sb.toString();
        }

        /** The short form shown in chat. */
        public String summary() {
            return name + " refused (" + refusal.reason().key() + "): " + String.join(", ", refusal.mods());
        }
    }

    /** The file the lines go to. */
    public static Path file() {
        return FMLPaths.GAMEDIR.get().resolve("logs").resolve(FILE);
    }

    public static void record(@Nullable MinecraftServer server, ServerPlayer player, ClientMods.Refusal refusal, Collection<String> client) {
        record(server, new Entry(Instant.now(), clean(player.getGameProfile().getName()), player.getUUID(),
                clean(String.valueOf(player.getIpAddress())), refusal, kept(client)));
    }

    /** The most ids of a list no Forge client sends that are kept: enough to see what it was. */
    private static final int KEPT_OF_UNREADABLE = 50;

    /**
     * What is kept of a client's list (0.1.88): all of a list that reads as one, sorted; of any other its first
     * {@value #KEPT_OF_UNREADABLE} ids, each cleaned. The list is the client's word and went whole into the file,
     * the memory and operators' chat: megabytes a refusal, and ids holding line breaks wrote lines of their own.
     */
    static List<String> kept(Collection<String> client) {
        List<String> list = new ArrayList<>(client);
        if (ClientMods.unreadable(list) == null) return list.stream().sorted().toList();
        List<String> out = new ArrayList<>();
        for (String id : list) {
            if (out.size() >= KEPT_OF_UNREADABLE) break;
            out.add(clean(id));
        }
        out.add("...(" + list.size() + " in all)");
        return out;
    }

    /** A string from outside, made safe for one line of a log and of chat: no control characters, no section sign, at most 64 long. */
    static String clean(@Nullable String s) {
        if (s == null) return "?";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && sb.length() < ClientMods.MAX_ID_LENGTH; i++) {
            char c = s.charAt(i);
            sb.append(Character.isISOControl(c) || c == (char) 0xA7 || c == ',' ? '?' : c);
        }
        return sb.toString();
    }

    public static void record(@Nullable MinecraftServer server, Entry entry) {
        synchronized (RECENT) {
            RECENT.addFirst(entry);
            while (RECENT.size() > KEPT) RECENT.removeLast();
        }
        if (ClientModsConfig.logRefusals()) append(entry);
        if (server != null && ClientModsConfig.notifyOperators()) {
            Component line = Component.literal("[Camafy] " + entry.summary() + " (logs/" + FILE + ")");
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (net.camacraft.camafy.permission.Permissions.has(p, "camafy", "clientmods.notify", 2) && !p.getUUID().equals(entry.uuid())) p.sendSystemMessage(line);
            }
        }
    }

    private static void append(Entry entry) {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.line() + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't write {}: {}", file, e.toString());
        }
    }

    /** The last refusals since the server started, newest first, at most {@code count}. */
    public static List<Entry> recent(int count) {
        synchronized (RECENT) {
            List<Entry> out = new ArrayList<>();
            for (Entry e : RECENT) {
                if (out.size() >= count) break;
                out.add(e);
            }
            return out;
        }
    }

    /** Forgets the in-memory list (tests). */
    public static void clear() {
        synchronized (RECENT) {
            RECENT.clear();
        }
    }
}
