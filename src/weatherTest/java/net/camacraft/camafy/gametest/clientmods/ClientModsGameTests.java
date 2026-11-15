package net.camacraft.camafy.gametest.clientmods;

import io.netty.buffer.Unpooled;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.clientmods.ClientMods;
import net.camacraft.camafy.clientmods.ClientModsConfig;
import net.camacraft.camafy.clientmods.DarknessSync;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Camafy 0.1.74's required client mods and True Darkness settings: the missing-mods check, the refusal text, the
 * settings' trip over the wire, and the server's own settings from the config's defaults; 0.1.77's forbidden mods,
 * allow list, refusal reasons and the log line.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class ClientModsGameTests {
    private static final String FLOOR = "weather_floor";

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void missingListsTheRequiredModsAClientLacks(GameTestHelper h) {
        List<String> client = List.of("minecraft", "forge", "camafy", "quark");
        List<String> missing = ClientMods.missing(client, List.of("darkness", "quark", "darkness", "jei"));
        if (!missing.equals(List.of("darkness", "jei"))) h.fail("missing should be [darkness, jei], not " + missing);
        if (!ClientMods.missing(List.of("darkness", "camafy"), List.of("darkness")).isEmpty()) h.fail("a client with the mod lacks nothing");
        if (!ClientMods.missing(List.of(), List.of()).isEmpty()) h.fail("nothing required, nothing missing");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void forbiddenModsMatchByGlob(GameTestHelper h) {
        List<String> client = List.of("minecraft", "forge", "camafy", "advancedxray", "FreeCam", "xaeroworldmap");
        List<String> has = ClientMods.matching(client, List.of("*xray*", "freecam", " Xaero? "));
        if (!has.equals(List.of("advancedxray", "freecam"))) h.fail("forbidden should match [advancedxray, freecam], not " + has);
        if (!ClientMods.matching(client, List.of("xray")).isEmpty()) h.fail("a bare id matches whole ids only");
        if (!ClientMods.matching(client, List.of("xaero????????")).equals(List.of("xaeroworldmap"))) h.fail("? stands for one character");
        if (!ClientMods.matching(client, List.of("a.b")).isEmpty()) h.fail("a dot is literal, not a regex");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void theAllowListRefusesWhatTheServerDoesntRun(GameTestHelper h) {
        List<String> server = List.of("minecraft", "forge", "camafy", "jei");
        List<String> client = List.of("minecraft", "forge", "camafy", "jei", "darkness", "xaerominimap", "oculus", "wurst");
        List<String> extra = ClientMods.notAllowed(client, List.of("darkness"), server, List.of("xaero*", "oculus"));
        if (!extra.equals(List.of("wurst"))) h.fail("not allowed should be [wurst], not " + extra);
        if (!ClientMods.notAllowed(server, List.of(), server, List.of()).isEmpty()) h.fail("the server's own mods are always allowed");
        h.succeed();
    }

    /** A list no Forge client sends is told apart before any rule is held against it, and what is kept of it is short and clean (0.1.88). */
    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void aListNoClientSendsIsUnreadable(GameTestHelper h) {
        if (ClientMods.unreadable(List.of("minecraft", "forge", "camafy", "Xaero-Minimap.2")) != null) h.fail("a real list reads");
        if (ClientMods.unreadable(null) == null) h.fail("no list is unreadable");
        if (ClientMods.unreadable(List.of("camafy", "")) == null) h.fail("an empty id is unreadable");
        if (ClientMods.unreadable(List.of("camafy", "a\nb")) == null) h.fail("an id with a line break is unreadable");
        if (ClientMods.unreadable(List.of("x".repeat(ClientMods.MAX_ID_LENGTH + 1))) == null) h.fail("an overlong id is unreadable");
        java.util.List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i <= ClientMods.MAX_MODS; i++) many.add("junk" + i);
        if (ClientMods.unreadable(many) == null) h.fail("more ids than any pack has are unreadable");
        // a quarter of a million ids are judged at once (the checks compared each with all before it)
        java.util.List<String> flood = new java.util.ArrayList<>();
        for (int i = 0; i < 250_000; i++) flood.add("junk" + i);
        long start = System.nanoTime();
        List<String> extra = ClientMods.notAllowed(flood, List.of(), List.of("minecraft"), List.of());
        List<String> none = ClientMods.matching(flood, List.of("*xray*"));
        long ms = (System.nanoTime() - start) / 1_000_000L;
        if (extra.size() != flood.size() || !none.isEmpty()) h.fail("the flood is judged as before: " + extra.size() + ", " + none.size());
        if (ms > 5_000) h.fail("250,000 ids took " + ms + " ms");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void checkAnswersTheFirstBrokenRule(GameTestHelper h) {
        List<String> server = List.of("minecraft", "forge", "camafy");
        List<String> client = List.of("minecraft", "forge", "camafy", "advancedxray", "oculus");
        ClientMods.Refusal r = ClientMods.check(client, List.of("darkness"), List.of("*xray*"), true, server, List.of());
        if (r == null || r.reason() != ClientMods.Refusal.Reason.MISSING || !r.mods().equals(List.of("darkness"))) h.fail("missing first: " + r);
        r = ClientMods.check(client, List.of(), List.of("*xray*"), true, server, List.of());
        if (r == null || r.reason() != ClientMods.Refusal.Reason.FORBIDDEN || !r.mods().equals(List.of("advancedxray"))) h.fail("then forbidden: " + r);
        r = ClientMods.check(client, List.of(), List.of(), true, server, List.of());
        if (r == null || r.reason() != ClientMods.Refusal.Reason.NOT_ALLOWED || !r.mods().equals(List.of("advancedxray", "oculus"))) h.fail("then the allow list: " + r);
        if (ClientMods.check(client, List.of(), List.of(), false, server, List.of()) != null) h.fail("allowedOnly off: extras may join");
        if (ClientMods.check(client, List.of(), List.of(), true, server, List.of("advancedxray", "oculus")) != null) h.fail("allowed extras may join");
        String text = ClientMods.refusal(new ClientMods.Refusal(ClientMods.Refusal.Reason.FORBIDDEN, List.of("advancedxray"))).getString();
        if (!text.contains("advancedxray") || !text.contains("allow")) h.fail("the forbidden message names the mod: " + text);
        text = ClientMods.refusal(new ClientMods.Refusal(ClientMods.Refusal.Reason.NOT_ALLOWED, List.of("oculus"))).getString();
        if (!text.contains("oculus") || !text.contains("only")) h.fail("the allow-list message names the mod: " + text);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void theLogLineHoldsEverything(GameTestHelper h) {
        List<String> client = List.of("advancedxray", "minecraft");
        net.camacraft.camafy.clientmods.RefusalLog.Entry e = new net.camacraft.camafy.clientmods.RefusalLog.Entry(
                java.time.Instant.parse("2026-11-06T03:40:12.500Z"), "Steve", java.util.UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"),
                "/1.2.3.4:50000", new ClientMods.Refusal(ClientMods.Refusal.Reason.FORBIDDEN, List.of("advancedxray")), client);
        String line = e.line();
        String expected = "2026-11-06T03:40:12Z\tname=Steve\tuuid=069a79f4-44e9-4726-a5be-fca90e38aaf5\taddress=/1.2.3.4:50000"
                + "\treason=forbidden\tmods=advancedxray\tclient=advancedxray,minecraft";
        if (!line.equals(expected)) h.fail("line should be [" + expected + "], not [" + line + "]");
        if (!e.summary().equals("Steve refused (forbidden): advancedxray")) h.fail("summary: " + e.summary());
        net.camacraft.camafy.clientmods.RefusalLog.clear();
        net.camacraft.camafy.clientmods.RefusalLog.record(null, e);
        if (net.camacraft.camafy.clientmods.RefusalLog.recent(5).size() != 1) h.fail("one recent entry after one record");
        net.camacraft.camafy.clientmods.RefusalLog.clear();
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void refusalNamesTheMods(GameTestHelper h) {
        String text = ClientMods.refusal(List.of("darkness", "jei")).getString();
        if (!text.contains("darkness, jei")) h.fail("the refusal should name the mods: " + text);
        if (text.contains("{mods}")) h.fail("the placeholder wasn't replaced: " + text);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void settingsCrossTheWireUnchanged(GameTestHelper h) throws Exception {
        DarknessSync.Settings s = new DarknessSync.Settings(false, true, false, 0.25, true, 0.75, false, true, true);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        Method encode = DarknessSync.Settings.class.getDeclaredMethod("encode", DarknessSync.Settings.class, FriendlyByteBuf.class);
        Method decode = DarknessSync.Settings.class.getDeclaredMethod("decode", FriendlyByteBuf.class);
        encode.setAccessible(true);
        decode.setAccessible(true);
        encode.invoke(null, s, buf);
        DarknessSync.Settings back = (DarknessSync.Settings) decode.invoke(null, buf);
        if (!s.equals(back)) h.fail("decoded " + back + " from " + s);
        if (buf.readableBytes() != 0) h.fail(buf.readableBytes() + " bytes left over");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_clientmods")
    public static void theServersSettingsComeFromTheConfig(GameTestHelper h) {
        DarknessSync.Settings s = ClientModsConfig.darknessSettings();
        DarknessSync.Settings defaults = new DarknessSync.Settings(true, true, true, 0.5, true, 0.0, true, false, false);
        if (!s.equals(defaults)) h.fail("the defaults should be True Darkness's own: " + s);
        if (!ClientModsConfig.enabled()) h.fail("the module should be on by default");
        if (ClientModsConfig.darknessRequired()) h.fail("darkness.required should be off by default");
        if (!ClientModsConfig.darknessEnforceSettings()) h.fail("darkness.enforceSettings should be on by default");
        h.succeed();
    }
}
