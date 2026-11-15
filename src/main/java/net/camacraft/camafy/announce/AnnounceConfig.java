package net.camacraft.camafy.announce;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;

import javax.annotation.Nullable;

/**
 * {@code [announce]} in camafy-common.toml (0.1.108): server announcements ({@link Announcements}, {@code /announce},
 * {@code config/camafy-announcements.json}). {@code -Dcamafy.announce=false} switches them off for a run.
 */
public final class AnnounceConfig {
    private static ForgeConfigSpec.BooleanValue ENABLED;
    private static ForgeConfigSpec.ConfigValue<String> SOUND;

    private AnnounceConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Server announcements: /announce, config/camafy-announcements.json (announcements at set times) and the ones",
                "other mods send (a shop that opens). Shown on this server and, for network ones, on every server CamaCraft",
                "Networking links to it.").push("announce");
        ENABLED = b.comment("Off: no announcement is shown or sent, and /announce says so.").define("enabled", true);
        SOUND = b.comment("The sound of an announcement that names none (none: silent).").define("sound", "minecraft:block.note_block.bell");
        b.pop();
    }

    public static boolean enabled() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.announce", ""))) return false;
        return ENABLED == null || ConfigUtil.getOr(ENABLED, true);
    }

    @Nullable
    public static ResourceLocation defaultSound() {
        String s = SOUND == null ? "minecraft:block.note_block.bell" : ConfigUtil.getOr(SOUND, "minecraft:block.note_block.bell").trim();
        if (s.isEmpty() || s.equalsIgnoreCase("none")) return Announcement.NO_SOUND;
        return ResourceLocation.tryParse(s);
    }
}
