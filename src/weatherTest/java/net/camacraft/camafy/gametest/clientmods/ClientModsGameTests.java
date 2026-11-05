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
 * settings' trip over the wire, and the server's own settings from the config's defaults.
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
