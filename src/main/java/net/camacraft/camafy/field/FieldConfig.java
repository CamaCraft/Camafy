package net.camacraft.camafy.field;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code [fields]} in camafy-common.toml: the one switch of fields (0.1.100). {@code -Dcamafy.fields=false} does the
 * same without the file, on a server (nothing is sent) and on a client (nothing is drawn).
 */
public final class FieldConfig {
    private static ForgeConfigSpec.BooleanValue ENABLED;

    private FieldConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Fields (field.Fields): areas a server shows players as an animated wall, such as the shrinking zone of a",
                "last-one-standing game. Drawn by the client, no collision, no effect on the world.").push("fields");
        ENABLED = b.comment("Off: no field is sent to any client, and a client with this off draws none it is sent.",
                        "-Dcamafy.fields=false does the same without the file.")
                .define("enabled", true);
        b.pop();
    }

    /** Whether fields are shown at all (the property, then the config; on before the config loads). */
    public static boolean enabled() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.fields", ""))) return false;
        return ENABLED == null || ConfigUtil.getOr(ENABLED, true);
    }
}
