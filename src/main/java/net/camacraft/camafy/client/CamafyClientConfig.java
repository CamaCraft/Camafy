package net.camacraft.camafy.client;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.util.List;

/**
 * Camafy's client settings, in {@code config/camafy-client.toml}.
 *
 * @since 0.1.15
 */
public final class CamafyClientConfig {
    private CamafyClientConfig() {}

    public static final String FILE_NAME = "camafy-client.toml";
    private static final String GENESIS_SPACE = "genesis:great_unknown";

    static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> FOREIGN_MUFFLED_DIMENSIONS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Audio effects: the low-pass muffling mods ask Camafy for (Full Stop's drowning and g-force,",
                "More Weathers' distant thunder).").push("audio");
        FOREIGN_MUFFLED_DIMENSIONS = b.comment(
                        "Dimensions where another mod muffles every sound itself. Camafy's muffling stands down there rather",
                        "than fight it: two mods writing one sound's filter take turns on it, heard as clicks and bursts of",
                        "unmuffled sound. VS Genesis muffles its space (the Great Unknown).")
                .defineListAllowEmpty(List.of("foreignMuffledDimensions"), () -> List.of(GENESIS_SPACE), o -> o instanceof String s && s.contains(":"));
        b.pop();
        SPEC = b.build();
    }

    /** Registers the file. Called once from {@code CamafyClient.init}. */
    static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.CLIENT, SPEC, FILE_NAME);
    }

    /** Whether another mod's muffle owns this dimension ({@code audio.foreignMuffledDimensions}). */
    public static boolean foreignMuffledDimension(ResourceLocation dimension) {
        List<? extends String> list = ConfigUtil.getOr(FOREIGN_MUFFLED_DIMENSIONS, null);
        String id = dimension.toString();
        return list == null ? id.equals(GENESIS_SPACE) : list.contains(id);
    }
}
