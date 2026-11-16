package net.camacraft.camafy.gametest.announce;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.announce.AnnounceRule;
import net.camacraft.camafy.announce.AnnounceRules;
import net.camacraft.camafy.announce.Announcement;
import net.camacraft.camafy.announce.Announcements;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Camafy 0.1.111's announcement rules ({@link AnnounceRule}, {@link AnnounceRules}): the file's form, placeholders and
 * filters, a rule firing for its event only, once per player (through the shared storage), cooldowns, a delay, picks,
 * first joins and the server list's text. Each test puts its own rules in place and the file's back after, so each has a
 * batch of its own (tests of one batch run at the same time).
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class AnnounceGameTests {
    private static final String FLOOR = "weather_floor";

    /** A player never seen before (once-rules and first joins are kept in the run folder's world between runs). */
    private static FakePlayer fresh(ServerLevel level) {
        UUID id = UUID.randomUUID();
        return FakePlayerFactory.get(level, new GameProfile(id, "ann_" + id.toString().substring(0, 8)));
    }

    private static AnnounceRule rule(String json, List<String> problems) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        String id = o.has("id") ? o.get("id").getAsString() : "test";
        return AnnounceRule.parse(id, o, problems);
    }

    private static AnnounceRule rule(GameTestHelper h, String json) {
        List<String> problems = new ArrayList<>();
        AnnounceRule r = rule(json, problems);
        if (r == null || !problems.isEmpty()) throw new IllegalStateException("the rule didn't read: " + problems);
        return r;
    }

    /** Counts what each rule showed, by rule id. */
    private static final class Seen implements AnnounceRules.Listener {
        final Map<String, AtomicInteger> count = new java.util.concurrent.ConcurrentHashMap<>();
        final List<String> texts = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<List<ServerPlayer>> to = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public void shown(AnnounceRule rule, Announcement a, List<ServerPlayer> players, List<String> commands) {
            count.computeIfAbsent(rule.id(), k -> new AtomicInteger()).incrementAndGet();
            if (a != null) texts.add(a.chat());
            to.add(players);
        }

        int of(String id) {
            AtomicInteger n = count.get(id);
            return n == null ? 0 : n.get();
        }
    }

    private static void restore(Seen seen) {
        AnnounceRules.removeListener(seen);
        AnnounceRules.clock = System::currentTimeMillis;
        Announcements.reload();
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_rules")
    public static void aRuleReadsFromTheFileForm(GameTestHelper h) {
        List<String> p = new ArrayList<>();
        AnnounceRule r = rule("{\"id\": \"tip\", \"when\": \"advancement\", \"advancement\": [\"minecraft:story/*\"], \"to\": \"everyone\","
                + " \"permission\": \"!vip\", \"dimension\": \"minecraft:overworld\", \"once\": true, \"cooldown\": 30, \"chance\": 0.5,"
                + " \"delay\": 1.5, \"pick\": \"cycle\", \"chat\": \"&6{player} earned {advancement}\", \"variants\": [\"second\"],"
                + " \"commands\": [\"/give {player} minecraft:bread\", \"say {death}\"], \"_note\": \"a comment\"}", p);
        if (r == null) {
            h.fail("a full rule didn't read: " + p);
            return;
        }
        if (r.event() != AnnounceRule.Event.ADVANCEMENT || r.to() != AnnounceRule.Target.EVERYONE || !"vip".equals(r.permission()) || !r.permissionNegated()
                || !r.once() || r.cooldownSeconds() != 30 || r.chance() != 0.5 || r.delayTicks() != 30 || r.pick() != AnnounceRule.Pick.CYCLE
                || r.variants().size() != 2 || !r.dimensions().equals(List.of("minecraft:overworld"))) {
            h.fail("the rule read wrong: " + r);
            return;
        }
        // a command may not take {death} (a player chooses that text); the slash is dropped
        if (!r.commands().equals(List.of("give {player} minecraft:bread"))) h.fail("commands: " + r.commands());
        if (p.size() != 1 || !p.get(0).contains("{death}")) h.fail("the unsafe command wasn't named as a problem: " + p);
        if (r.variants().get(0).network() || !r.variants().get(1).chat().equals("second")) h.fail("variants: " + r.variants());

        List<String> bad = new ArrayList<>();
        if (rule("{\"when\": \"sunrise\", \"chat\": \"x\"}", bad) != null || bad.isEmpty()) h.fail("an unknown event read as a rule: " + bad);
        bad.clear();
        rule("{\"when\": \"leave\", \"chat\": \"bye\", \"colour\": \"red\"}", bad);
        if (bad.stream().noneMatch(s -> s.contains("never seen")) || bad.stream().noneMatch(s -> s.contains("\"colour\""))) {
            h.fail("a leave rule to the player and an unknown key weren't named: " + bad);
        }
        bad.clear();
        if (rule("{\"when\": \"join\"}", bad) != null) h.fail("a rule that shows nothing read");
        AnnounceRule net = rule(h, "{\"when\": \"join\", \"to\": \"network\", \"chat\": \"hi\"}");
        if (!net.variants().get(0).network()) h.fail("a network rule's announcement isn't a network one");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_rules")
    public static void placeholdersAndFiltersMatch(GameTestHelper h) {
        String filled = AnnounceRule.fill("{player} has {online}/{max}, {unknown} stays", Map.of("player", "Alex", "online", "3", "max", "20"));
        if (!filled.equals("Alex has 3/20, {unknown} stays")) h.fail("fill: " + filled);
        if (!AnnounceRule.fill("$1 \\ {player}", Map.of("player", "a$b")).equals("$1 \\ a$b")) h.fail("fill took $ or \\ as special");

        AnnounceRule adv = rule(h, "{\"when\": \"advancement\", \"advancement\": [\"minecraft:story/*\", \"twilightforest:progress_lich\"], \"chat\": \"x\"}");
        if (!adv.filterMatches("minecraft:story/mine_diamond", null)) h.fail("story/* didn't match story/mine_diamond");
        if (adv.filterMatches("minecraft:nether/root", null)) h.fail("story/* matched nether/root");
        if (!adv.filterMatches("twilightforest:progress_lich", null)) h.fail("an exact id didn't match");
        AnnounceRule kill = rule(h, "{\"when\": \"kill\", \"entity\": [\"player\", \"#minecraft:raiders\"], \"chat\": \"x\"}");
        if (!kill.filterMatches("minecraft:player", null)) h.fail("'player' didn't match minecraft:player");
        if (!kill.filterMatches("minecraft:pillager", t -> t.equals("minecraft:raiders"))) h.fail("a #tag didn't match");
        if (kill.filterMatches("minecraft:cow", t -> false)) h.fail("a cow matched");
        AnnounceRule cmd = rule(h, "{\"when\": \"command\", \"command\": \"/spawn\", \"chat\": \"x\"}");
        if (!cmd.filterMatches("spawn", null) || cmd.filterMatches("spawnpoint", null)) h.fail("the command filter is wrong");
        AnnounceRule any = rule(h, "{\"when\": \"advancement\", \"chat\": \"x\"}");
        if (!any.filterMatches("anything:at_all", null)) h.fail("no filter didn't match everything");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_fire")
    public static void aRuleFiresForItsEventAndShowsFilledText(GameTestHelper h) {
        FakePlayer p = fresh(h.getLevel());
        Seen seen = new Seen();
        AnnounceRules.onShown(seen);
        try {
            AnnounceRules.set(List.of(rule(h, "{\"id\": \"j\", \"when\": \"join\", \"chat\": \"&6Hello {player} on {server}\"}"),
                    rule(h, "{\"id\": \"d\", \"when\": \"death\", \"chat\": \"{death}\"}"),
                    rule(h, "{\"id\": \"cmd\", \"when\": \"command\", \"command\": \"spawn\", \"chat\": \"{command}\"}")), null, "Testland");
            AnnounceRules.fire(AnnounceRule.Event.JOIN, p, null, null, Map.of());
            AnnounceRules.fire(AnnounceRule.Event.COMMAND, p, "spawnpoint", null, Map.of("command", "/spawnpoint"));
            if (seen.of("j") != 1 || seen.of("d") != 0 || seen.of("cmd") != 0) h.fail("fired: " + seen.count);
            else if (!seen.texts.get(0).equals("&6Hello " + p.getGameProfile().getName() + " on Testland")) h.fail("text: " + seen.texts);
            else if (seen.to.get(0).size() != 1 || seen.to.get(0).get(0) != p) h.fail("not shown to the player alone: " + seen.to);
            else h.succeed();
        } finally {
            restore(seen);
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_once", timeoutTicks = 200)
    public static void aOnceRuleShowsOncePerPlayer(GameTestHelper h) {
        FakePlayer a = fresh(h.getLevel()), b = fresh(h.getLevel());
        String id = "once_" + UUID.randomUUID().toString().substring(0, 6);
        Seen seen = new Seen();
        AnnounceRules.onShown(seen);
        AnnounceRules.set(List.of(rule(h, "{\"id\": \"" + id + "\", \"when\": \"dimension\", \"once\": true, \"chat\": \"first time\"}")), null, "");
        for (int i = 0; i < 3; i++) {
            AnnounceRules.fire(AnnounceRule.Event.DIMENSION, a, null, null, Map.of());
            AnnounceRules.fire(AnnounceRule.Event.DIMENSION, b, null, null, Map.of());
        }
        h.runAfterDelay(60, () -> {
            try {
                // the shared storage's claim answers on another thread; by now it has
                if (seen.of(id) != 2) h.fail("shown " + seen.of(id) + " times to two players, want 2 (once each)");
                else h.succeed();
            } finally {
                restore(seen);
            }
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_cooldown")
    public static void cooldownsHoldPerPlayerAndShared(GameTestHelper h) {
        FakePlayer a = fresh(h.getLevel()), b = fresh(h.getLevel());
        AtomicLong now = new AtomicLong(1_000_000);
        Seen seen = new Seen();
        AnnounceRules.onShown(seen);
        try {
            AnnounceRules.clock = now::get;
            AnnounceRules.set(List.of(rule(h, "{\"id\": \"own\", \"when\": \"death\", \"cooldown\": 5, \"chat\": \"x\"}"),
                    rule(h, "{\"id\": \"all\", \"when\": \"death\", \"sharedCooldown\": 5, \"chat\": \"y\"}")), null, "");
            AnnounceRules.fire(AnnounceRule.Event.DEATH, a, null, null, Map.of());
            AnnounceRules.fire(AnnounceRule.Event.DEATH, b, null, null, Map.of());   // own: b has none yet; all: held
            now.addAndGet(1000);
            AnnounceRules.fire(AnnounceRule.Event.DEATH, a, null, null, Map.of());   // both held
            int ownEarly = seen.of("own"), allEarly = seen.of("all");
            now.addAndGet(5000);
            AnnounceRules.fire(AnnounceRule.Event.DEATH, a, null, null, Map.of());   // both again
            if (ownEarly != 2 || allEarly != 1) h.fail("within the cooldown: own " + ownEarly + " (want 2), shared " + allEarly + " (want 1)");
            else if (seen.of("own") != 3 || seen.of("all") != 2) h.fail("after it: own " + seen.of("own") + " (want 3), shared " + seen.of("all") + " (want 2)");
            else h.succeed();
        } finally {
            restore(seen);
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_delay", timeoutTicks = 100)
    public static void aDelayedRuleWaitsAndCyclesItsVariants(GameTestHelper h) {
        FakePlayer p = fresh(h.getLevel());
        Seen seen = new Seen();
        AnnounceRules.onShown(seen);
        AnnounceRules.set(List.of(rule(h, "{\"id\": \"later\", \"when\": \"join\", \"delay\": 1, \"pick\": \"cycle\", \"variants\": [\"one\", \"two\"]}")), null, "");
        AnnounceRules.fire(AnnounceRule.Event.JOIN, p, null, null, Map.of());
        AnnounceRules.fire(AnnounceRule.Event.JOIN, p, null, null, Map.of());
        AnnounceRules.fire(AnnounceRule.Event.JOIN, p, null, null, Map.of());
        boolean waited = seen.of("later") == 0 && AnnounceRules.pending() == 3;
        h.runAfterDelay(40, () -> {
            try {
                if (!waited) h.fail("a rule with a delay showed at once");
                else if (!seen.texts.equals(List.of("one", "two", "one"))) h.fail("cycled " + seen.texts + ", want [one, two, one]");
                else h.succeed();
            } finally {
                restore(seen);
            }
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_first", timeoutTicks = 200)
    public static void aFirstJoinIsFirstOnce(GameTestHelper h) {
        UUID newcomer = UUID.randomUUID(), regular = UUID.randomUUID();
        List<Boolean> answers = new java.util.concurrent.CopyOnWriteArrayList<>();
        AtomicBoolean asked = new AtomicBoolean();
        AnnounceRules.firstJoin(newcomer, false).thenCompose(first -> {
            answers.add(first);
            return AnnounceRules.firstJoin(newcomer, false);
        }).thenCompose(again -> {
            answers.add(again);
            // a player this server knows (play time here) is never new, record or not
            return AnnounceRules.firstJoin(regular, true);
        }).thenAccept(known -> {
            answers.add(known);
            asked.set(true);
        });
        h.succeedWhen(() -> {
            if (!asked.get()) throw new net.minecraft.gametest.framework.GameTestAssertException("waiting for the storage");
            if (!answers.equals(List.of(true, false, false))) h.fail("first joins: " + answers + ", want [true, false, false]");
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_announce_motd", timeoutTicks = 200)
    public static void theServerListTakesTheFilesText(GameTestHelper h) {
        var server = h.getLevel().getServer();
        String before = server.getMotd();
        AnnounceRules.set(List.of(), new AnnounceRules.ServerList(List.of("&6CamaCraft\\n&7test"), AnnounceRule.Pick.DAY, 300), "");
        h.runAfterDelay(30, () -> {
            String shown = server.getMotd();
            Announcements.reload();
            h.runAfterDelay(30, () -> {
                String after = server.getMotd();
                if (!"§6CamaCraft\n§7test".equals(shown)) h.fail("the server list showed " + shown);
                else if (!java.util.Objects.equals(before, after)) h.fail("server.properties' text didn't come back: " + after + " (was " + before + ")");
                else h.succeed();
            });
        });
    }
}
