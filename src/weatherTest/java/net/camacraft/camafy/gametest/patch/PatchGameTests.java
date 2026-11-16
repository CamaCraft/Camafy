package net.camacraft.camafy.gametest.patch;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Camafy 0.1.110's patches ({@link Patches}): every mixin a patch names is in camafy.mixins.json, ids are unique and
 * plain, the [patches] reader takes what Forge writes (comments, arrays over several lines, either quote), and the dev
 * runs' -Dcamafy.disablePatches decides the master switch.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class PatchGameTests {
    private static final String FLOOR = "weather_floor";

    @GameTest(template = FLOOR, batch = "camafy_patches")
    public static void everyPatchMixinIsInTheMixinConfig(GameTestHelper h) {
        Set<String> listed = new HashSet<>();
        try (InputStream in = Camafy.class.getClassLoader().getResourceAsStream("camafy.mixins.json")) {
            if (in == null) {
                h.fail("camafy.mixins.json isn't on the classpath");
                return;
            }
            JsonObject config = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String side : new String[] {"mixins", "client", "server"}) {
                JsonArray array = config.getAsJsonArray(side);
                if (array == null) continue;
                for (JsonElement e : array) listed.add(e.getAsString());
            }
        } catch (Exception e) {
            h.fail("couldn't read camafy.mixins.json: " + e);
            return;
        }
        List<String> missing = new ArrayList<>();
        for (Patches.Patch patch : Patches.all()) {
            for (String m : patch.mixins()) {
                boolean found = m.endsWith(".") ? listed.stream().anyMatch(l -> l.startsWith(m)) : listed.contains(m);
                if (!found) missing.add(patch.id() + ": " + m);
            }
        }
        if (!missing.isEmpty()) h.fail("patch mixins not in camafy.mixins.json: " + missing);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_patches")
    public static void idsAreUniqueAndPlain(GameTestHelper h) {
        Set<String> seen = new HashSet<>();
        for (Patches.Patch patch : Patches.all()) {
            if (!seen.add(patch.id())) h.fail("two patches named " + patch.id());
            if (!patch.id().matches("[a-z0-9_]+")) h.fail("patch id isn't lower-case snake: " + patch.id());
            if (patch.description().isBlank() || patch.targets().isEmpty()) h.fail(patch.id() + " lacks a description or a target");
        }
        if (seen.size() < 40) h.fail("only " + seen.size() + " patches");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_patches")
    public static void theReaderTakesWhatForgeWrites(GameTestHelper h) {
        String text = String.join("\n",
                "configVersion = 3",
                "#Patches for other mods",
                "[patches]",
                "\t#true (the default): every patch is off",
                "\tdisablePatches = false # trailing comment",
                "\tenabledPatches = [\"ship_redstone\", 'jei_delete_click']",
                "\tdisabledPatches = [",
                "\t\t\"local_chat\",",
                "\t\t\"combat_logging\" # a # inside a comment",
                "\t]",
                "",
                "[valkyrienSkies]",
                "\tdisablePatches = true");
        Map<String, String> section = Patches.parseSection(text, "patches");
        if (!"false".equals(section.get("disablePatches"))) h.fail("disablePatches read as " + section.get("disablePatches"));
        List<String> enabled = Patches.parseList(section.get("enabledPatches"));
        if (!enabled.equals(List.of("ship_redstone", "jei_delete_click"))) h.fail("enabledPatches read as " + enabled);
        List<String> disabled = Patches.parseList(section.get("disabledPatches"));
        if (!disabled.equals(List.of("local_chat", "combat_logging"))) h.fail("disabledPatches read as " + disabled);
        if (!Patches.parseSection("[other]\ndisablePatches = false", "patches").isEmpty()) h.fail("another table's key was taken");
        if (!Patches.parseList("[]").isEmpty() || !Patches.parseList(null).isEmpty()) h.fail("an empty list isn't empty");
        if (!Patches.parseList("a, b").equals(List.of("a", "b"))) h.fail("a comma list (a system property) isn't read");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_patches")
    public static void theMasterSwitchDecides(GameTestHelper h) {
        boolean off = !"false".equalsIgnoreCase(System.getProperty("camafy.disablePatches", "true"));
        if (Patches.patchesDisabled() != off) h.fail("the master switch reads " + Patches.patchesDisabled() + ", the run asked " + off);
        for (Patches.Patch patch : Patches.all()) {
            Patches.Decision d = Patches.decision(patch.id());
            if (!off && !d.on()) h.fail(patch.id() + " is off with disablePatches = false: " + d.reason());
            if (off && d.on() && !d.reason().contains("needed by") && !d.reason().contains("enabledPatches"))
                h.fail(patch.id() + " is on with disablePatches = true: " + d.reason());
        }
        if (Patches.isOn("no_such_patch")) h.fail("an unknown patch is on");
        h.succeed();
    }
}
