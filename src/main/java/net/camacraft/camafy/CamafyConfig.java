package net.camacraft.camafy;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Camafy's own settings, in {@code config/camafy-common.toml} (the weight model has its own
 * {@code camafy-weight.toml}). COMMON rather than per-world SERVER, because the one setting
 * acts when a server starts, before any world's server config is read.
 *
 * @since 0.1.8
 */
public final class CamafyConfig {
    private CamafyConfig() {}

    public static final String FILE_NAME = "camafy-common.toml";

    static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue AD_ASTRA_SHIP_GRAVITY;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Valkyrien Skies").push("valkyrienSkies");
        AD_ASTRA_SHIP_GRAVITY = b.comment(
                        "Valkyrien Skies ships fall at Ad Astra's gravity: none in its orbits, 1.622 m/s^2 on the Moon, and so on",
                        "for every planet in Ad Astra's data, addon planets included. Without this, Valkyrien Skies gives every",
                        "dimension without a vs_dimension_parameters datapack entry Earth's gravity, and Ad Astra ships none.",
                        "Set when the server starts. A dimension that already has a vs_dimension_parameters entry (from any",
                        "datapack), VS Genesis's space and dimensions VLib has settings for are left alone. The server log lists",
                        "what was set. Takes effect on the next server start.")
                .define("adAstraShipGravity", true);
        b.pop();
        SPEC = b.build();
    }

    /** Registers the file. Called once from the mod constructor (only with Valkyrien Skies, its only user). */
    public static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, SPEC, FILE_NAME);
    }

    /** Whether ships follow Ad Astra's gravity ({@code valkyrienSkies.adAstraShipGravity}, default true). */
    public static boolean adAstraShipGravity() {
        return ConfigUtil.getOr(AD_ASTRA_SHIP_GRAVITY, true);
    }
}
