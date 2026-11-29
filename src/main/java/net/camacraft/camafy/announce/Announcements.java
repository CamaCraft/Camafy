package net.camacraft.camafy.announce;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.schedule.Schedule;
import net.camacraft.camafy.schedule.ScheduleConfig;
import net.camacraft.camafy.servers.ServerNetwork;
import net.camacraft.camafy.storage.Storage;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Server announcements (0.1.108): any mod sends an {@link Announcement} with {@link #send}; it is shown to every
 * player of this server and, when the announcement says so and CamaCraft Networking links the server to a network,
 * to every player of the other servers too (a {@code camafy:announce} notice through {@code servers.ServerNetwork}).
 * Staff send them with {@code /announce}; announcements at set times come from {@code config/camafy-announcements.json}
 * ({@link #reload}). A countdown is a boss bar that empties until its time is up; a player who joins meanwhile sees it.
 *
 * <p>Scheduled announcements fire at their moments while the server runs; one whose moment passed while the server
 * was down is not sent late. With shared storage ({@code [storage]}) a network-wide one is sent by the first server
 * of the network that reaches its moment, never by every server that has the file.
 *
 * <p>Switch: {@code [announce] enabled} in camafy-common.toml ({@link AnnounceConfig}).
 */
public final class Announcements {
    public static final String TOPIC = "camafy:announce";
    public static final String FILE = "camafy-announcements.json";
    static final String NAMESPACE = "camafy.announce";

    /** A scheduled announcement of the file. */
    public record Scheduled(String id, Schedule schedule, Announcement announcement) {
    }

    /** {@code everyone}: a player who joins while it runs sees it too (an announcement to the whole server). */
    private record Countdown(ServerBossEvent bar, String text, long endMillis, int total, boolean everyone) {
    }

    private static final List<Countdown> COUNTDOWNS = new CopyOnWriteArrayList<>();
    private static final List<java.util.function.Consumer<Announcement>> SHOWN = new CopyOnWriteArrayList<>();
    private static volatile Map<String, Scheduled> scheduled = Map.of();
    private static volatile List<String> problems = List.of();
    private static final Set<String> FIRED = Collections.synchronizedSet(new HashSet<>());
    private static Instant lastCheck;
    private static int ticks;

    private Announcements() {}

    public static void init(IEventBus forge) {
        net.camacraft.camafy.permission.Permissions.entry(Camafy.MODID, "command.announce", 2);
        Storage.namespace(NAMESPACE);
        ServerNetwork.onNotice(TOPIC, (from, body) -> {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null || !AnnounceConfig.enabled()) return;
            Announcement a = Announcement.fromJson(body, new ArrayList<>());
            if (a != null) server.execute(() -> showHere(server, a));
        });
        // 0.1.111: read as the server is about to start, so the rules' permissions are known when Forge collects them
        forge.addListener((net.minecraftforge.event.server.ServerAboutToStartEvent e) -> reload());
        forge.addListener((ServerStartedEvent e) -> lastCheck = Instant.now());
        forge.addListener((ServerStoppedEvent e) -> {
            for (Countdown c : COUNTDOWNS) c.bar().removeAllPlayers();
            COUNTDOWNS.clear();
            FIRED.clear();
            lastCheck = null;
        });
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) for (Countdown c : COUNTDOWNS) if (c.everyone()) c.bar().addPlayer(p);
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END) return;
            if (++ticks % 10 == 0) tickCountdowns();
            if (ticks % 20 == 0) fireDue(e.getServer());
        });
        AnnounceCommand.init(forge);
        AnnounceRules.init(forge);
    }

    // ------------------------------------------------------------------ sending

    /** Shows the announcement here and, when it is a network one and the server is linked, on every other server. Server thread. */
    public static void send(MinecraftServer server, Announcement a) {
        if (server == null || a == null || a.isEmpty() || !AnnounceConfig.enabled()) return;
        showHere(server, a);
        if (a.network() && ServerNetwork.connected()) ServerNetwork.notice(TOPIC, a.toJson());
    }

    /** Shows the announcement to this server's players only. Server thread. */
    public static void showHere(MinecraftServer server, Announcement a) {
        if (server == null || a == null || a.isEmpty()) return;
        show(server, server.getPlayerList().getPlayers(), a, true);
    }

    /**
     * Shows the announcement to some of this server's players (0.1.111: an announcement rule's {@code "to"}); a
     * countdown's bar goes to them alone. Server thread.
     */
    public static void showTo(MinecraftServer server, java.util.Collection<ServerPlayer> players, Announcement a) {
        if (server == null || a == null || a.isEmpty() || players == null || players.isEmpty()) return;
        show(server, List.copyOf(players), a, false);
    }

    private static void show(MinecraftServer server, List<ServerPlayer> players, Announcement a, boolean everyone) {
        Component chat = a.chat().isBlank() ? null : Announcement.text(a.chat());
        Component title = a.title().isBlank() ? null : Announcement.text(a.title());
        Component subtitle = a.subtitle().isBlank() ? null : Announcement.text(a.subtitle());
        Component bar = a.actionbar().isBlank() ? null : Announcement.text(a.actionbar());
        SoundEvent sound = sound(a.sound());
        for (ServerPlayer p : players) {
            if (chat != null) p.sendSystemMessage(chat);
            if (title != null || subtitle != null) {
                p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 20));
                if (subtitle != null) p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
                p.connection.send(new ClientboundSetTitleTextPacket(title != null ? title : Component.empty()));
            }
            if (bar != null) p.connection.send(new ClientboundSetActionBarTextPacket(bar));
            if (sound != null) p.playNotifySound(sound, SoundSource.MASTER, a.volume(), a.pitch());
        }
        if (a.countdown() > 0) {
            String text = !a.countdownText().isBlank() ? a.countdownText() : !a.title().isBlank() ? a.title() + " &7{time}" : a.chat() + " &7{time}";
            ServerBossEvent b = new ServerBossEvent(Announcement.text(text.replace("{time}", Schedule.span(Duration.ofSeconds(a.countdown())))),
                    a.color(), BossEvent.BossBarOverlay.PROGRESS);
            b.setProgress(1f);
            for (ServerPlayer p : players) b.addPlayer(p);
            COUNTDOWNS.add(new Countdown(b, text, System.currentTimeMillis() + a.countdown() * 1000L, a.countdown(), everyone));
        }
        // one shown to everyone goes in the log; one for some players (a rule's welcome, a tip) only at debug level
        if (everyone) Camafy.LOGGER.info("[Camafy] Announcement: {}", firstText(a));
        else Camafy.LOGGER.debug("[Camafy] Announcement to {} player(s): {}", players.size(), firstText(a));
        for (java.util.function.Consumer<Announcement> l : SHOWN) {
            try {
                l.accept(a);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] An announcement listener failed: {}", e.toString());
            }
        }
    }

    /** Hears every announcement shown on this server (a chat bridge, a log, tests). Server thread. */
    public static void onShown(java.util.function.Consumer<Announcement> listener) {
        if (listener != null) SHOWN.add(listener);
    }

    private static String firstText(Announcement a) {
        String t = !a.chat().isBlank() ? a.chat() : !a.title().isBlank() ? a.title() : !a.actionbar().isBlank() ? a.actionbar() : a.countdownText();
        return t.replaceAll("&[0-9a-fk-orA-FK-OR]", "");
    }

    @Nullable
    private static SoundEvent sound(@Nullable ResourceLocation id) {
        ResourceLocation rl = id != null ? id : AnnounceConfig.defaultSound();
        if (rl == null || rl.equals(Announcement.NO_SOUND)) return null;
        SoundEvent known = ForgeRegistries.SOUND_EVENTS.getValue(rl);
        return known != null ? known : SoundEvent.createVariableRangeEvent(rl);
    }

    private static void tickCountdowns() {
        if (COUNTDOWNS.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Countdown c : COUNTDOWNS) {
            long left = c.endMillis() - now;
            if (left <= 0) {
                c.bar().removeAllPlayers();
                COUNTDOWNS.remove(c);
                continue;
            }
            c.bar().setProgress(Math.max(0f, Math.min(1f, left / (c.total() * 1000f))));
            c.bar().setName(Announcement.text(c.text().replace("{time}", Schedule.span(Duration.ofMillis(left + 999)))));
        }
    }

    /** How many countdowns are showing (for tests). */
    public static int countdowns() {
        return COUNTDOWNS.size();
    }

    // ------------------------------------------------------------------ the file

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Reads {@code config/camafy-announcements.json} again; the problems found (empty when it read clean). */
    public static List<String> reload() {
        List<String> found = new ArrayList<>();
        Map<String, Scheduled> read = new LinkedHashMap<>();
        List<AnnounceRule> rules = new ArrayList<>();
        AnnounceRules.ServerList serverList = null;
        String serverName = "";
        writeExample();
        Path f = file();
        if (Files.isRegularFile(f)) {
            try {
                JsonElement root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
                JsonArray list = root.isJsonObject() && root.getAsJsonObject().has("announcements") && root.getAsJsonObject().get("announcements").isJsonArray()
                        ? root.getAsJsonObject().getAsJsonArray("announcements") : root.isJsonArray() ? root.getAsJsonArray() : null;
                if (root.isJsonObject()) {
                    JsonObject top = root.getAsJsonObject();
                    serverName = AnnounceRule.str(top, "serverName", "").trim();
                    if (top.has("serverList")) serverList = serverList(top.get("serverList"), found);
                    for (String key : top.keySet()) {
                        if (!key.startsWith("_") && !List.of("announcements", "serverName", "serverList").contains(key)) {
                            found.add(FILE + ": \"" + key + "\" means nothing at the top (announcements, serverName, serverList; _ starts a comment)");
                        }
                    }
                }
                if (list == null) found.add(FILE + ": {\"announcements\": [...]}");
                else {
                    int n = 0;
                    for (JsonElement el : list) {
                        n++;
                        if (!el.isJsonObject()) {
                            found.add("announcement " + n + " is not an object");
                            continue;
                        }
                        JsonObject o = el.getAsJsonObject();
                        String id = o.has("id") ? o.get("id").getAsString().trim().toLowerCase(java.util.Locale.ROOT) : "announcement_" + n;
                        if (!id.matches("[a-z0-9_-]{1,40}")) {
                            found.add("announcement " + n + ": an id is lower case letters, digits, _ and -");
                            continue;
                        }
                        if (o.has("when")) {
                            // 0.1.111: an announcement that follows what a player does (AnnounceRule)
                            List<String> p = new ArrayList<>();
                            if (o.has("schedule")) p.add("an entry has \"when\" or \"schedule\", not both (the schedule is left out)");
                            AnnounceRule rule = AnnounceRule.parse(id, o, p);
                            for (String x : p) found.add(id + ": " + x);
                            if (rule == null) continue;
                            if (read.containsKey(id) || rules.stream().anyMatch(r -> r.id().equals(id))) found.add(id + ": the id is used twice");
                            rules.add(rule);
                            continue;
                        }
                        List<String> p = new ArrayList<>();
                        Schedule s = Schedule.parse(o.get("schedule"), p);
                        Announcement a = Announcement.fromJson(o, p);
                        for (String x : p) found.add(id + ": " + x);
                        if (a == null) {
                            found.add(id + ": it says nothing (give chat, title, subtitle, actionbar or countdown)");
                            continue;
                        }
                        if (read.containsKey(id) || rules.stream().anyMatch(r -> r.id().equals(id))) found.add(id + ": the id is used twice");
                        read.put(id, new Scheduled(id, s, a));
                    }
                }
            } catch (IOException | RuntimeException e) {
                found.add(FILE + " can't be read: " + e.getMessage());
            }
        }
        scheduled = Collections.unmodifiableMap(read);
        AnnounceRules.set(rules, serverList, serverName);
        problems = List.copyOf(found);
        for (String p : found) Camafy.LOGGER.warn("[Camafy] {}: {}", FILE, p);
        if (!rules.isEmpty() || serverList != null) {
            Camafy.LOGGER.info("[Camafy] {}: {} scheduled announcement(s), {} rule(s){}", FILE, read.size(), rules.size(),
                    serverList != null ? ", the server list's text" : "");
        }
        return problems;
    }

    /** {@code "serverList"}: a text, a list of texts, or {@code {"motd": ..., "pick": "day|cycle|random", "every": seconds}}. */
    @Nullable
    private static AnnounceRules.ServerList serverList(JsonElement el, List<String> found) {
        List<String> motds;
        AnnounceRule.Pick pick = AnnounceRule.Pick.DAY;
        int every = 300;
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            motds = AnnounceRule.strings(o.get("motd"));
            String p = AnnounceRule.str(o, "pick", "");
            if (!p.isEmpty()) {
                AnnounceRule.Pick parsed = AnnounceRule.Pick.byId(p);
                if (parsed == null) found.add("serverList: \"pick\" is day, cycle or random, not \"" + p + "\"");
                else pick = parsed;
            }
            every = (int) Math.max(10, Math.min(86_400, AnnounceRule.num(o, "every", 300)));
        } else {
            motds = AnnounceRule.strings(el);
        }
        if (motds.isEmpty()) {
            found.add("serverList: no text (\"motd\": a text or a list; \\n starts its second line)");
            return null;
        }
        // 0.1.134: placeholders, filled every second
        for (String m : motds) {
            for (String ph : AnnounceRule.placeholders(m)) {
                if (!AnnounceRule.SERVER_LIST_PLACEHOLDERS.contains(ph)) {
                    found.add("serverList: {" + ph + "} is no placeholder of the server list (they are "
                            + AnnounceRule.SERVER_LIST_PLACEHOLDERS.stream().sorted().toList() + ")");
                }
            }
        }
        return new AnnounceRules.ServerList(List.copyOf(motds), pick, every);
    }

    /** The commented example file, written beside the real one when it is missing (never read, never overwritten). */
    private static void writeExample() {
        Path example = FMLPaths.CONFIGDIR.get().resolve("camafy-announcements.example.json");
        if (Files.exists(example)) return;
        try (java.io.InputStream in = Announcements.class.getResourceAsStream("/camafy/camafy-announcements.example.json")) {
            if (in == null) return;
            Path tmp = example.resolveSibling(example.getFileName() + ".tmp");
            Files.write(tmp, in.readAllBytes());
            Files.move(tmp, example, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.debug("[Camafy] couldn't write the announcements example: {}", e.toString());
        }
    }

    public static Map<String, Scheduled> scheduled() {
        return scheduled;
    }

    public static List<String> problems() {
        return problems;
    }

    /** Fires the file's announcements whose moment came since the last look (once a second). */
    private static void fireDue(MinecraftServer server) {
        if (!AnnounceConfig.enabled() || scheduled.isEmpty()) {
            lastCheck = Instant.now();
            return;
        }
        Instant now = Instant.now();
        Instant from = lastCheck == null ? now : lastCheck;
        lastCheck = now;
        if (!now.isAfter(from)) return;
        for (Scheduled s : scheduled.values()) {
            if (s.schedule().always()) continue;
            for (Schedule.Rule r : s.schedule().rules()) {
                for (Instant at : Schedule.starts(r, from.plusMillis(1), now, ScheduleConfig.zone())) fire(server, s, at);
            }
        }
        if (FIRED.size() > 4096) FIRED.clear();
    }

    /** Sends a scheduled announcement for its moment {@code at}, once: once here, and once across the network when it is a network one. */
    static void fire(MinecraftServer server, Scheduled s, Instant at) {
        String key = s.id() + "." + at.getEpochSecond() / 60;
        if (!FIRED.add(key)) return;
        if (!s.announcement().network() || !Storage.enabled() || !ServerNetwork.connected()) {
            send(server, s.announcement());
            return;
        }
        // the first server of the network that reaches the moment sends it; the others find the claim taken
        String token = UUID.randomUUID().toString();
        Storage.update(NAMESPACE, key, v -> v == null ? claim(token) : null).whenComplete((r, e) -> {
            boolean mine = r != null && r.ok() && token.equals(r.record().getString("claim", ""));
            if (mine || (r == null || !r.ok())) server.execute(() -> send(server, s.announcement()));
        });
    }

    private static JsonObject claim(String token) {
        JsonObject o = new JsonObject();
        o.addProperty("claim", token);
        o.addProperty("server", ServerNetwork.thisServer());
        return o;
    }

    /** A scheduled announcement by its id, now (staff). */
    @Nullable
    public static Announcement byId(String id) {
        Scheduled s = scheduled.get(id);
        return s == null ? null : s.announcement();
    }

    /** Ends every countdown (tests). */
    public static void clearCountdowns() {
        for (Iterator<Countdown> it = COUNTDOWNS.iterator(); it.hasNext(); ) {
            Countdown c = it.next();
            c.bar().removeAllPlayers();
        }
        COUNTDOWNS.clear();
    }
}
