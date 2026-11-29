package net.camacraft.camafy.announce;

import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.camacraft.camafy.schedule.ScheduleConfig;
import net.camacraft.camafy.servers.ServerNetwork;
import net.camacraft.camafy.storage.Storage;
import net.camacraft.camafy.storage.StorageResult;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AdvancementEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Announcements that follow what players do (0.1.111): the {@link AnnounceRule}s of
 * {@code config/camafy-announcements.json}, fired by the game's events (join, first join, leave, an advancement, a
 * death, a kill, a dimension entered, a command), plus the multiplayer server list's text ({@code "serverList"}). Inert
 * without rules in the file: no event does anything then, and the server list keeps server.properties' motd.
 *
 * <ul>
 * <li><b>First join</b> is a player's first join of the network when the servers share Camafy's storage
 * ({@code [storage]}, CamaCraft Networking): the first server to record the player in {@code camafy.announce.players}
 * fires it, every later join anywhere finds the record. A player this server already knows (their play time here is
 * not zero) never counts as new, so turning the rule on for a server with players welcomes nobody old. Without shared
 * storage it is the first join of this server.</li>
 * <li><b>Once per player</b> ({@code "once": true}) is kept in the same storage record (network-wide) and in the
 * player's own saved data (this server), so it holds through restarts, deaths and server hops.</li>
 * <li><b>Cooldowns</b> are kept while the server runs (a restart forgets them).</li>
 * <li><b>Commands</b> run as the server (operator level 4) with their output kept out of chat; they take only
 * placeholders a player can't write ({@link AnnounceRule#COMMAND_SAFE}). Only people who can edit the server's config
 * folder can write them; {@code /announce test} runs them only for staff with {@code camafy.command.announce.commands}.</li>
 * </ul>
 */
public final class AnnounceRules {
    /** Per-player records: when they first joined (and where), which once-rules they have seen. */
    public static final String PLAYERS = "camafy.announce.players";
    private static final String SAVED = "camafy_announce_once";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    /** The server list's text from the file: one or several (picked by day, in turn or at random every {@code everySeconds}). */
    public record ServerList(List<String> motds, AnnounceRule.Pick pick, int everySeconds) {
    }

    /** Hears every rule shown or run (tests, logs): the rule, what was shown (null when it only ran commands), to whom, the commands run. */
    public interface Listener {
        void shown(AnnounceRule rule, @Nullable Announcement announcement, List<ServerPlayer> to, List<String> commands);
    }

    /** {@code ref}: the player as the event had them (a fake player is in no player list), looked up again by {@code player} when shown. */
    private record Pending(long due, AnnounceRule rule, ServerPlayer ref, UUID player, Map<String, String> values, boolean runCommands) {
    }

    private static volatile List<AnnounceRule> rules = List.of();
    private static volatile ServerList serverList;
    private static volatile String serverName = "";
    private static final List<Pending> PENDING = new ArrayList<>();
    private static final Map<UUID, Map<String, Long>> COOLDOWNS = new HashMap<>();
    private static final Map<String, Long> SHARED = new HashMap<>();
    private static final Map<String, Integer> CYCLES = new HashMap<>();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    /** Milliseconds now (tests set their own). */
    public static volatile LongSupplier clock = System::currentTimeMillis;
    private static long ticks;
    private static boolean motdCaptured;
    @Nullable
    private static String originalMotd;
    private static String shownMotd;
    private static long motdChangedAt;
    /** The text of a cycled or random server list now shown (its placeholders are filled again every second). */
    private static int motdIndex = -1;

    private AnnounceRules() {}

    static void init(IEventBus forge) {
        Storage.namespace(PLAYERS);
        Permissions.entry(Camafy.MODID, "command.announce.commands", 4);
        forge.addListener(EventPriority.LOW, (PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) onJoin(p);
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) fire(AnnounceRule.Event.LEAVE, p, null, null, Map.of());
        });
        forge.addListener((AdvancementEvent.AdvancementEarnEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p)) return;
            Advancement adv = e.getAdvancement();
            // recipe unlocks and other advancements without a display are no achievement anyone would announce
            if (adv.getDisplay() == null) return;
            fire(AnnounceRule.Event.ADVANCEMENT, p, adv.getId().toString(), null, Map.of("advancement", adv.getDisplay().getTitle().getString()));
        });
        forge.addListener(EventPriority.LOWEST, (LivingDeathEvent e) -> onDeath(e));
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) fire(AnnounceRule.Event.DIMENSION, p, e.getTo().location().toString(), null, Map.of());
        });
        forge.addListener(EventPriority.LOWEST, (CommandEvent e) -> onCommand(e));
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END) return;
            ticks++;
            runDue(e.getServer());
            if (ticks % 20 == 0) {
                NetworkCount.tick(e.getServer()); // 0.1.134: this server's count for the network's {network_online}
                updateMotd(e.getServer());
            }
        });
        forge.addListener((ServerStoppedEvent e) -> {
            synchronized (PENDING) {
                PENDING.clear();
            }
            COOLDOWNS.clear();
            SHARED.clear();
            CYCLES.clear();
            motdCaptured = false;
            originalMotd = null;
            shownMotd = null;
            motdIndex = -1;
            NetworkCount.stopped();
        });
    }

    // ------------------------------------------------------------------ the file's rules

    /**
     * The rules and the server list in use, as {@link Announcements#reload} read them from the file (tests put their
     * own; the next reload puts the file's back).
     */
    public static void set(List<AnnounceRule> read, @Nullable ServerList list, String name) {
        rules = List.copyOf(read);
        serverList = list;
        serverName = name == null ? "" : name;
        // a rule's permission is made known before Forge collects them (the first read is as the server is about to start)
        for (AnnounceRule r : read) if (r.permission() != null) Permissions.entry(Camafy.MODID, "announce." + r.permission(), 4);
        motdChangedAt = 0;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && server.isRunning()) server.execute(() -> updateMotd(server));
    }

    public static List<AnnounceRule> rules() {
        return rules;
    }

    @Nullable
    public static AnnounceRule byId(String id) {
        for (AnnounceRule r : rules) if (r.id().equals(id)) return r;
        return null;
    }

    @Nullable
    public static ServerList serverList() {
        return serverList;
    }

    private static boolean any(AnnounceRule.Event event) {
        for (AnnounceRule r : rules) if (r.event() == event) return true;
        return false;
    }

    // ------------------------------------------------------------------ events

    private static void onJoin(ServerPlayer p) {
        if (!AnnounceConfig.enabled() || rules.isEmpty()) return;
        if (!any(AnnounceRule.Event.FIRST_JOIN) && !any(AnnounceRule.Event.FIRST_SERVER_JOIN)) {
            fire(AnnounceRule.Event.JOIN, p, null, null, Map.of());
            return;
        }
        MinecraftServer server = p.server;
        UUID id = p.getUUID();
        // play time is counted from the player's first tick here: zero at the login event of their first join
        boolean knownHere = p.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) > 0
                || p.getStats().getValue(Stats.CUSTOM.get(Stats.LEAVE_GAME)) > 0;
        firstJoin(id, knownHere).thenAccept(first -> server.execute(() -> {
            ServerPlayer now = server.getPlayerList().getPlayer(id);
            if (now == null) return;
            if (first) fire(AnnounceRule.Event.FIRST_JOIN, now, null, null, Map.of());
            if (!knownHere) fire(AnnounceRule.Event.FIRST_SERVER_JOIN, now, null, null, Map.of());
            fire(AnnounceRule.Event.JOIN, now, null, null, Map.of());
        }));
    }

    /**
     * Whether this join is the player's first (of the network with shared storage, else of this server); records it.
     * {@code knownHere}: the player has played on this server before, so it is never their first.
     */
    public static java.util.concurrent.CompletableFuture<Boolean> firstJoin(UUID player, boolean knownHere) {
        if (!Storage.enabled()) return java.util.concurrent.CompletableFuture.completedFuture(!knownHere);
        String token = UUID.randomUUID().toString();
        return Storage.update(PLAYERS, player, v -> {
            if (v != null && v.has("firstJoin")) return null;
            JsonObject o = v == null ? new JsonObject() : v;
            o.addProperty("firstJoin", token);
            o.addProperty("firstJoinAt", clock.getAsLong() / 1000);
            String here = ServerNetwork.thisServer();
            if (!here.isEmpty()) o.addProperty("firstServer", here);
            return o;
        }).thenApply(r -> {
            if (r == null || !r.ok()) return !knownHere;  // the storage couldn't say: this server's own knowledge
            return token.equals(r.record().getString("firstJoin", "")) && !knownHere;
        });
    }

    private static void onDeath(LivingDeathEvent e) {
        if (rules.isEmpty() || e.getEntity().level().isClientSide()) return;
        Entity killer = e.getSource().getEntity();
        if (e.getEntity() instanceof ServerPlayer dead) {
            fire(AnnounceRule.Event.DEATH, dead, null, null, Map.of("death", e.getSource().getLocalizedDeathMessage(dead).getString(),
                    "killer", killer == null ? "" : killer.getName().getString()));
        }
        if (killer instanceof ServerPlayer p && killer != e.getEntity()) {
            EntityType<?> type = e.getEntity().getType();
            ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(type);
            Predicate<String> hasTag = tag -> {
                ResourceLocation rl = ResourceLocation.tryParse(tag);
                return rl != null && type.is(TagKey.create(Registries.ENTITY_TYPE, rl));
            };
            fire(AnnounceRule.Event.KILL, p, id == null ? null : id.toString(), hasTag,
                    Map.of("entity", id == null ? "" : id.toString(), "victim", e.getEntity().getName().getString()));
        }
    }

    private static void onCommand(CommandEvent e) {
        if (rules.isEmpty() || e.isCanceled() || !any(AnnounceRule.Event.COMMAND)) return;
        var results = e.getParseResults();
        if (!(results.getContext().getSource().getEntity() instanceof ServerPlayer p) || p != results.getContext().getSource().source) return;
        // only a command that read in full (a typo or a command the player may not use is no command run)
        if (!results.getExceptions().isEmpty() || results.getReader().canRead()) return;
        String line = results.getReader().getString().trim();
        if (line.startsWith("/")) line = line.substring(1);
        int space = line.indexOf(' ');
        String first = (space < 0 ? line : line.substring(0, space)).toLowerCase(java.util.Locale.ROOT);
        fire(AnnounceRule.Event.COMMAND, p, first, null, Map.of("command", "/" + line));
    }

    // ------------------------------------------------------------------ firing

    /**
     * Fires every rule of {@code event} for the player: {@code subject} is what the event's filter looks at (an
     * advancement's id, the type of what was killed, a command's first word), {@code hasTag} answers its {@code #tag}
     * entries, {@code extra} the event's own placeholders. Server thread.
     */
    public static void fire(AnnounceRule.Event event, ServerPlayer player, @Nullable String subject, @Nullable Predicate<String> hasTag,
                            Map<String, String> extra) {
        if (!AnnounceConfig.enabled()) return;
        for (AnnounceRule rule : rules) {
            if (rule.event() == event) consider(rule, player, subject, hasTag, extra);
        }
    }

    private static void consider(AnnounceRule rule, ServerPlayer player, @Nullable String subject, @Nullable Predicate<String> hasTag,
                                 Map<String, String> extra) {
        if (!rule.filterMatches(subject, hasTag)) return;
        // 0.1.134: what a vanished player does (a login, a leave, a death, an advancement) is told to nobody else; a rule to the player alone still shows
        if (rule.to() != AnnounceRule.Target.PLAYER && net.camacraft.camafy.social.Vanish.isVanished(player.getUUID())) return;
        if (rule.level() > 0 && !player.hasPermissions(rule.level())) return;
        if (rule.permission() != null && Permissions.has(player, Camafy.MODID, "announce." + rule.permission(), 4) == rule.permissionNegated()) return;
        if (!rule.dimensions().isEmpty() && !Dimensions.matches(player.level(), rule.dimensions())) return;
        if (rule.chance() < 1 && ThreadLocalRandom.current().nextDouble() >= rule.chance()) return;
        long now = clock.getAsLong();
        if (rule.sharedCooldownSeconds() > 0) {
            Long last = SHARED.get(rule.id());
            if (last != null && now - last < rule.sharedCooldownSeconds() * 1000L) return;
        }
        if (rule.cooldownSeconds() > 0) {
            Long last = COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new HashMap<>()).get(rule.id());
            if (last != null && now - last < rule.cooldownSeconds() * 1000L) return;
        }
        if (rule.sharedCooldownSeconds() > 0) SHARED.put(rule.id(), now);
        if (rule.cooldownSeconds() > 0) COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new HashMap<>()).put(rule.id(), now);
        Map<String, String> values = values(player, extra);
        if (!rule.once()) {
            schedule(player.server, rule, player, values, true);
            return;
        }
        MinecraftServer server = player.server;
        claimOnce(player, rule.id()).thenAccept(mine -> {
            if (mine) server.execute(() -> schedule(server, rule, player, values, true));
        });
    }

    /**
     * Records that the player has had the once-rule {@code ruleId}; true when this call is the one that did (it has not
     * been shown to them on this server or, with shared storage, anywhere on the network).
     */
    public static java.util.concurrent.CompletableFuture<Boolean> claimOnce(ServerPlayer player, String ruleId) {
        CompoundTag data = player.getPersistentData();
        CompoundTag kept = data.getCompound(Player.PERSISTED_NBT_TAG);
        CompoundTag seen = kept.getCompound(SAVED);
        if (seen.contains(ruleId)) return java.util.concurrent.CompletableFuture.completedFuture(false);
        seen.putLong(ruleId, clock.getAsLong() / 1000);
        kept.put(SAVED, seen);
        data.put(Player.PERSISTED_NBT_TAG, kept);
        if (!Storage.enabled()) return java.util.concurrent.CompletableFuture.completedFuture(true);
        String token = UUID.randomUUID().toString();
        return Storage.update(PLAYERS, player.getUUID(), v -> {
            JsonObject o = v == null ? new JsonObject() : v;
            JsonObject once = o.has("once") && o.get("once").isJsonObject() ? o.getAsJsonObject("once") : new JsonObject();
            if (once.has(ruleId)) return null;
            once.addProperty(ruleId, token);
            o.add("once", once);
            return o;
        }).thenApply(r -> {
            if (r == null || !r.ok()) return true;  // the storage couldn't say: this server's own record decided
            JsonObject once = r.record().getObject("once");
            return once != null && once.has(ruleId) && token.equals(once.get(ruleId).getAsString());
        });
    }

    /** Forgets which once-rules the player has had (here and in the shared storage); null {@code ruleId}: all of them. */
    public static java.util.concurrent.CompletableFuture<StorageResult> resetOnce(ServerPlayer player, @Nullable String ruleId) {
        CompoundTag data = player.getPersistentData();
        CompoundTag kept = data.getCompound(Player.PERSISTED_NBT_TAG);
        if (ruleId == null) kept.remove(SAVED);
        else {
            CompoundTag seen = kept.getCompound(SAVED);
            seen.remove(ruleId);
            kept.put(SAVED, seen);
        }
        data.put(Player.PERSISTED_NBT_TAG, kept);
        return Storage.update(PLAYERS, player.getUUID(), v -> {
            if (v == null || !v.has("once")) return null;
            if (ruleId == null) v.remove("once");
            else if (v.get("once").isJsonObject()) v.getAsJsonObject("once").remove(ruleId);
            return v;
        });
    }

    /**
     * Shows a rule to a player now as if its event had happened, whatever its conditions (staff's {@code /announce test});
     * a network rule shows on this server only.
     */
    public static void test(AnnounceRule rule, ServerPlayer player, boolean runCommands) {
        Map<String, String> extra = new HashMap<>();
        extra.put("advancement", "Stone Age");
        extra.put("death", player.getName().getString() + " fell from a high place");
        extra.put("killer", "");
        extra.put("entity", "minecraft:zombie");
        extra.put("victim", "Zombie");
        extra.put("command", "/spawn");
        show(player.server, rule, player, values(player, extra), runCommands, true);
    }

    private static void schedule(MinecraftServer server, AnnounceRule rule, ServerPlayer player, Map<String, String> values, boolean runCommands) {
        if (rule.delayTicks() <= 0) {
            show(server, rule, player, values, runCommands, false);
            return;
        }
        synchronized (PENDING) {
            PENDING.add(new Pending(ticks + rule.delayTicks(), rule, player, player.getUUID(), values, runCommands));
        }
    }

    private static void runDue(MinecraftServer server) {
        List<Pending> due = null;
        synchronized (PENDING) {
            if (PENDING.isEmpty()) return;
            for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
                Pending p = it.next();
                if (p.due() > ticks) continue;
                if (due == null) due = new ArrayList<>();
                due.add(p);
                it.remove();
            }
        }
        if (due != null) for (Pending p : due) {
            ServerPlayer now = server.getPlayerList().getPlayer(p.player());
            show(server, p.rule(), now != null ? now : p.ref(), p.values(), p.runCommands(), false);
        }
    }

    /** How many rule firings wait for their delay (tests). */
    public static int pending() {
        synchronized (PENDING) {
            return PENDING.size();
        }
    }

    private static void show(MinecraftServer server, AnnounceRule rule, @Nullable ServerPlayer target, Map<String, String> values, boolean runCommands,
                             boolean testing) {
        // a player who left meanwhile is no one to show it to (a leave rule's others still see it)
        ServerPlayer player = target != null && !target.hasDisconnected() && !target.isRemoved() ? target : null;
        Announcement a = pick(rule);
        AnnounceRule.Target to0 = testing && rule.to() == AnnounceRule.Target.NETWORK ? AnnounceRule.Target.EVERYONE : rule.to();
        List<ServerPlayer> to = List.of();
        if (a != null) {
            // one pass over each text: a value holding "{...}" (a name tag) is never filled in again
            a = new Announcement(AnnounceRule.fill(a.chat(), values), AnnounceRule.fill(a.title(), values), AnnounceRule.fill(a.subtitle(), values),
                    AnnounceRule.fill(a.actionbar(), values), a.countdown(), AnnounceRule.fill(a.countdownText(), values), a.color(), a.sound(),
                    a.volume(), a.pitch(), a.network());
            switch (to0) {
                case PLAYER -> to = player == null ? List.of() : List.of(player);
                case EVERYONE -> to = List.copyOf(server.getPlayerList().getPlayers());
                case OTHERS -> {
                    List<ServerPlayer> others = new ArrayList<>(server.getPlayerList().getPlayers());
                    // the player it happened to, even one leaving (still listed while the leave event runs)
                    others.remove(target);
                    to = others;
                }
                case NETWORK -> to = List.copyOf(server.getPlayerList().getPlayers());
            }
            if (to0 == AnnounceRule.Target.NETWORK) Announcements.send(server, a);
            else if (!to.isEmpty()) Announcements.showTo(server, to, a);
        }
        List<String> ran = new ArrayList<>();
        if (runCommands) {
            for (String c : rule.commands()) {
                String cmd = AnnounceRule.fill(c, values);
                try {
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
                    ran.add(cmd);
                } catch (RuntimeException e) {
                    Camafy.LOGGER.warn("[Camafy] {}: the command \"{}\" of {} failed: {}", Announcements.FILE, cmd, rule.id(), e.toString());
                }
            }
        }
        for (Listener l : LISTENERS) {
            try {
                l.shown(rule, a, to, ran);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] An announcement rule listener failed: {}", e.toString());
            }
        }
    }

    @Nullable
    private static Announcement pick(AnnounceRule rule) {
        List<Announcement> v = rule.variants();
        if (v.isEmpty()) return null;
        if (v.size() == 1) return v.get(0);
        int i = switch (rule.pick()) {
            case DAY -> (int) Math.floorMod(LocalDate.now(ScheduleConfig.zone()).toEpochDay(), (long) v.size());
            case CYCLE -> {
                int n = CYCLES.merge(rule.id(), 1, Integer::sum) - 1;
                yield Math.floorMod(n, v.size());
            }
            case RANDOM -> ThreadLocalRandom.current().nextInt(v.size());
        };
        return v.get(i);
    }

    /** Hears every rule shown or run on this server. */
    public static void onShown(Listener listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    // ------------------------------------------------------------------ placeholders

    /** The placeholders every rule has, for {@code player}, with the event's own over them. */
    public static Map<String, String> values(ServerPlayer player, Map<String, String> extra) {
        Map<String, String> v = new LinkedHashMap<>();
        MinecraftServer server = player.server;
        v.put("player", player.getGameProfile().getName());
        v.put("uuid", player.getUUID().toString());
        v.put("online", String.valueOf(NetworkCount.visibleOnline(server))); // 0.1.134: vanished players not counted
        v.put("network_online", String.valueOf(NetworkCount.networkOnline(server)));
        v.put("max", String.valueOf(server.getMaxPlayers()));
        v.put("server", serverName());
        v.put("dimension", player.level().dimension().location().toString());
        v.put("x", String.valueOf(player.getBlockX()));
        v.put("y", String.valueOf(player.getBlockY()));
        v.put("z", String.valueOf(player.getBlockZ()));
        ZonedDateTime now = ZonedDateTime.now(ScheduleConfig.zone());
        v.put("date", DATE.format(now));
        v.put("time", TIME.format(now));
        if (extra != null) v.putAll(extra);
        return v;
    }

    /** The server's name for {@code {server}}: the file's {@code "serverName"}, else its name in the network, else "the server". */
    public static String serverName() {
        if (!serverName.isBlank()) return serverName;
        String net = ServerNetwork.thisServer();
        return net.isEmpty() ? "the server" : net;
    }

    // ------------------------------------------------------------------ the server list

    /**
     * The placeholders of the server list's text (0.1.134; {@link AnnounceRule#SERVER_LIST_PLACEHOLDERS}): the players
     * here and on the whole network ({@link NetworkCount}), the room here, the server's name, the date and time.
     */
    static Map<String, String> serverListValues(MinecraftServer server) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("online", String.valueOf(NetworkCount.visibleOnline(server)));
        v.put("max", String.valueOf(server.getMaxPlayers()));
        v.put("server", serverName());
        v.put("network_online", String.valueOf(NetworkCount.networkOnline(server)));
        ZonedDateTime now = ZonedDateTime.now(ScheduleConfig.zone());
        v.put("date", DATE.format(now));
        v.put("time", TIME.format(now));
        return v;
    }

    /** Puts the file's server-list text in place (or server.properties' back when the file has none). Server thread. */
    static void updateMotd(MinecraftServer server) {
        ServerList list = serverList;
        if (!motdCaptured) {
            motdCaptured = true;
            originalMotd = server.getMotd();
        }
        String want;
        if (list == null || list.motds().isEmpty() || !AnnounceConfig.enabled()) {
            want = originalMotd;
        } else {
            long now = clock.getAsLong();
            int n = list.motds().size();
            int i;
            if (n == 1) i = 0;
            else if (list.pick() == AnnounceRule.Pick.DAY) i = (int) Math.floorMod(LocalDate.now(ScheduleConfig.zone()).toEpochDay(), (long) n);
            else {
                // 0.1.134: the text picked stays until its time is up, but its placeholders are filled again every second
                if (motdIndex < 0 || motdIndex >= n || motdChangedAt == 0 || now - motdChangedAt >= list.everySeconds() * 1000L) {
                    motdChangedAt = now;
                    motdIndex = list.pick() == AnnounceRule.Pick.CYCLE ? Math.floorMod(CYCLES.merge("serverList", 1, Integer::sum) - 1, n)
                            : ThreadLocalRandom.current().nextInt(n);
                }
                i = motdIndex;
            }
            want = AnnounceRule.fill(list.motds().get(i), serverListValues(server)).replaceAll("&([0-9a-fk-orA-FK-OR])", "§$1").replace("\\n", "\n");
        }
        if (!java.util.Objects.equals(want, server.getMotd())) {
            server.setMotd(want);
            shownMotd = want;
        }
    }
}
