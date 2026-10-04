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
    private static final ForgeConfigSpec.BooleanValue SHIP_SHADOWS;
    private static final ForgeConfigSpec.DoubleValue SHIP_SHADOW_STRENGTH;
    private static final ForgeConfigSpec.BooleanValue ENTITY_SHADOWS_ON_SHIPS;
    private static final ForgeConfigSpec.BooleanValue FLYWHEEL_FAST_LIGHT_SECTIONS;
    private static final ForgeConfigSpec.BooleanValue FAST_SHIP_CHUNK_LOOKUPS;
    private static final ForgeConfigSpec.BooleanValue INSTANCED_SHIPS;
    private static final ForgeConfigSpec.IntValue INSTANCED_SHIPS_MIN_FAMILY;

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
        b.comment("Rendering.").push("render");
        SHIP_SHADOWS = b.comment(
                        "Valkyrien Skies ships cast a shadow on the ground under them, in the style of entities' shadows:",
                        "shaped by the hull's own blocks (see-through ones like glass, light blocks and barriers cast none),",
                        "fading with each part's height over the ground and with the camera's distance from the ship.",
                        "Vanilla's own entity-shadows option turns these off as well.")
                .define("shipShadows", true);
        SHIP_SHADOW_STRENGTH = b.comment("How dark a ship's shadow is at its darkest (vanilla's entity shadows are 1).")
                .defineInRange("shipShadowStrength", 0.9, 0.0, 2.0);
        ENTITY_SHADOWS_ON_SHIPS = b.comment(
                        "An entity standing on a ship casts its shadow on the deck. Vanilla samples the world under the",
                        "entity, and a ship's deck lives in the shipyard, so it found nothing to shade.")
                .define("entityShadowsOnShips", true);
        FLYWHEEL_FAST_LIGHT_SECTIONS = b.comment(
                        "Flywheel 1.0 (Create's renderer) recollects the light of every section it tracks round a contraption",
                        "whenever light changes within a section of it, reading every block there one world lookup at a time;",
                        "a moving light (a held torch from a dynamic-lighting mod) by a contraption did that many times a",
                        "second and lagged the game. On: those block reads go a section at a time, the same result. Off:",
                        "Flywheel's own reading.")
                .define("flywheelFastLightSections", true);
        b.pop();
        b.comment("Valkyrien Skies.").push("valkyrienSkies");
        FAST_SHIP_CHUNK_LOOKUPS = b.comment(
                        "Valkyrien Skies 2.4.11 looks every chunk the client reads up in its table of ship chunks first, a",
                        "table that hashes chunk positions so badly that with a few ships loaded each lookup walks dozens of",
                        "slots; light engines, Flywheel and renderers read chunks millions of times a second. On: lookups of",
                        "chunks outside the area ships live in skip that table (the same answer). Off: VS's own lookup.",
                        "Applies to worlds joined after the change.")
                .define("fastShipChunkLookups", true);
        INSTANCED_SHIPS = b.comment(
                        "EXPERIMENTAL. Valkyrien Skies ships made of exactly the same blocks are drawn as instances of one",
                        "Flywheel model (one draw for all of them) instead of each ship's own chunk meshes. Needs Flywheel 1.0",
                        "with its backend on (not under a shader pack), Embeddium and Valkyrien Skies 2.4.11; anything else, or",
                        "an error, and ships draw as Valkyrien Skies draws them. Such ships are lit by the world around them",
                        "(not by the shipyard) plus their own light sources; block entities draw as before; a ship whose blocks",
                        "change goes back to Valkyrien Skies' drawing at once and is looked at again a second later.",
                        "Applies at once, no restart.")
                .define("instancedShips", true);
        INSTANCED_SHIPS_MIN_FAMILY = b.comment(
                        "How many identical ships it takes before they are drawn as instances. Each ship drawn that way saves",
                        "about 0.016 ms a frame, so a pair or a handful gain nothing and keep Valkyrien Skies' exact look.")
                .defineInRange("instancedShipsMinFamily", 8, 2, 4096);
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

    /**
     * Whether ships cast a shadow ({@code render.shipShadows}).
     *
     * @since 0.1.18
     */
    public static boolean shipShadows() {
        return ConfigUtil.getOr(SHIP_SHADOWS, true);
    }

    /**
     * How dark a ship's shadow is ({@code render.shipShadowStrength}).
     *
     * @since 0.1.18
     */
    public static float shipShadowStrength() {
        return (float) (double) ConfigUtil.getOr(SHIP_SHADOW_STRENGTH, 0.9);
    }

    /**
     * Whether an entity on a ship casts its shadow on the deck ({@code render.entityShadowsOnShips}).
     *
     * @since 0.1.18
     */
    public static boolean entityShadowsOnShips() {
        return ConfigUtil.getOr(ENTITY_SHADOWS_ON_SHIPS, true);
    }

    /**
     * Whether Flywheel's light sections are read a section at a time ({@code render.flywheelFastLightSections}).
     *
     * @since 0.1.25
     */
    public static boolean flywheelFastLightSections() {
        return ConfigUtil.getOr(FLYWHEEL_FAST_LIGHT_SECTIONS, true);
    }

    /**
     * Whether Valkyrien Skies' client ship chunk lookups skip chunks outside the shipyard
     * ({@code valkyrienSkies.fastShipChunkLookups}).
     *
     * @since 0.1.26
     */
    public static boolean fastShipChunkLookups() {
        return ConfigUtil.getOr(FAST_SHIP_CHUNK_LOOKUPS, true);
    }

    /**
     * Whether identical ships are drawn as Flywheel instances ({@code valkyrienSkies.instancedShips}, experimental).
     *
     * @since 0.1.31
     */
    public static boolean instancedShips() {
        return ConfigUtil.getOr(INSTANCED_SHIPS, true);
    }

    /**
     * How many identical ships make a family that is instanced ({@code valkyrienSkies.instancedShipsMinFamily}).
     *
     * @since 0.1.31
     */
    public static int instancedShipsMinFamily() {
        return ConfigUtil.getOr(INSTANCED_SHIPS_MIN_FAMILY, 8);
    }

    /** Whether another mod's muffle owns this dimension ({@code audio.foreignMuffledDimensions}). */
    public static boolean foreignMuffledDimension(ResourceLocation dimension) {
        List<? extends String> list = ConfigUtil.getOr(FOREIGN_MUFFLED_DIMENSIONS, null);
        String id = dimension.toString();
        return list == null ? id.equals(GENESIS_SPACE) : list.contains(id);
    }
}
