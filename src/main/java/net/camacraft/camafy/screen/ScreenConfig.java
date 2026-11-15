package net.camacraft.camafy.screen;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/** {@code [screens]} in camafy-common.toml: the one switch of server-sent screens (0.1.95). */
public final class ScreenConfig {
    private static ForgeConfigSpec.BooleanValue SERVER_SCREENS;

    private ScreenConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Screens the server defines and sends to clients that have Camafy (screen.ServerScreens, /screen,",
                "config/camafy/screens/). A client without Camafy is shown a chest menu where the screen holds only texts,",
                "buttons and items, which is what a host such as Game Start shows such clients anyway.").push("screens");
        SERVER_SCREENS = b.comment("Off: no screen is sent to any client. Every host gets the chest menu (or its own fallback) for every",
                        "player, as for a client without Camafy. -Dcamafy.serverScreens=false does the same without the file.")
                .define("serverScreens", true);
        b.pop();
    }

    /** Whether real screens are sent at all. */
    public static boolean serverScreens() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.serverScreens", ""))) return false;
        return SERVER_SCREENS == null || ConfigUtil.getOr(SERVER_SCREENS, true);
    }
}
