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
    private static final ForgeConfigSpec.DoubleValue WEATHER_LOOP_BUDGET;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Audio effects: the low-pass muffling mods ask Camafy for (Full Stop's drowning and g-force,",
                "More Weathers' distant thunder).").push("audio");
        FOREIGN_MUFFLED_DIMENSIONS = b.comment(
                        "Dimensions where another mod muffles every sound itself. Camafy's muffling stands down there rather",
                        "than fight it: two mods writing one sound's filter take turns on it, heard as clicks and bursts of",
                        "unmuffled sound. VS Genesis muffles its space (the Great Unknown).")
                .defineListAllowEmpty(List.of("foreignMuffledDimensions"), () -> List.of(GENESIS_SPACE), o -> o instanceof String s && s.contains(":"));
        WEATHER_LOOP_BUDGET = b.comment(
                        "The weather loops (a weather mod's rain, hail, wind, blizzard...) never add up louder than this, in",
                        "units of one loop at full volume: when the weathers around you would, every loop is scaled down by",
                        "the same amount, so several storms at once are no louder than one. 4: no cap.")
                .defineInRange("weatherLoopBudget", 1.25, 0.25, 4.0);
        b.pop();
        SPEC = b.build();
    }

    /** Registers the file. Called once from {@code CamafyClient.init}. */
    static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.CLIENT, SPEC, FILE_NAME);
    }

    /**
     * The loudness the weather loops may add up to ({@code audio.weatherLoopBudget}), in units of one
     * loop at full volume.
     *
     * @since 0.1.16
     */
    public static float weatherLoopBudget() {
        return (float) (double) ConfigUtil.getOr(WEATHER_LOOP_BUDGET, 1.25);
    }

    /** Whether another mod's muffle owns this dimension ({@code audio.foreignMuffledDimensions}). */
    public static boolean foreignMuffledDimension(ResourceLocation dimension) {
        List<? extends String> list = ConfigUtil.getOr(FOREIGN_MUFFLED_DIMENSIONS, null);
        String id = dimension.toString();
        return list == null ? id.equals(GENESIS_SPACE) : list.contains(id);
    }
}
