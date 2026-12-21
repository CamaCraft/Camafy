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
    private static final ForgeConfigSpec.BooleanValue MUFFLE_REVERB;
    private static final ForgeConfigSpec.DoubleValue WEATHER_LOOP_BUDGET;
    private static final ForgeConfigSpec.BooleanValue SHIP_SHADOWS;
    private static final ForgeConfigSpec.BooleanValue STREAMS_SPLASHES_END_IN_SOLID_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue JEI_LEFT_CLICK_DELETES_CARRIED_ITEM;
    private static final ForgeConfigSpec.BooleanValue PRONE_LOOKS_ALONG_THE_VIEW;
    private static final ForgeConfigSpec.DoubleValue SHIP_SHADOW_STRENGTH;
    private static final ForgeConfigSpec.BooleanValue SHIP_SHADOWS_UNDER_SHADER_PACKS;
    private static final ForgeConfigSpec.BooleanValue ENTITY_SHADOWS_ON_SHIPS;
    private static final ForgeConfigSpec.BooleanValue ENTITY_SHADOWS_ACROSS_SHIPS;
    private static final ForgeConfigSpec.BooleanValue SEATED_SHADOWS_FROM_SEAT;
    private static final ForgeConfigSpec.BooleanValue FLYWHEEL_FAST_LIGHT_SECTIONS;
    private static final ForgeConfigSpec.BooleanValue STORM_CLOUDS;
    private static final ForgeConfigSpec.BooleanValue STORM_CLOUDS_WHITE_FROM_ABOVE;
    private static final ForgeConfigSpec.BooleanValue CLOUDS_IN_WEATHER_FOG;
    private static final ForgeConfigSpec.BooleanValue WEATHER_FOG_WITH_DISTANT_HORIZONS;
    private static final ForgeConfigSpec.BooleanValue WEATHER_FOG_YIELDS_TO_VANILLA_FOG;
    private static final ForgeConfigSpec.BooleanValue BEDROCK_FOG;
    private static final ForgeConfigSpec.BooleanValue WEATHER_EFFECTS_BEHIND_DISTANT_HORIZONS;
    private static final ForgeConfigSpec.BooleanValue DISTANT_HORIZONS_LODS_FOLLOW_THE_SEASON;
    private static final ForgeConfigSpec.BooleanValue DISTANT_HORIZONS_LODS_TAKE_BLOCK_COLORS;
    private static final ForgeConfigSpec.BooleanValue SERENE_SEASONS_COLOR_CACHE;
    private static final ForgeConfigSpec.BooleanValue DISTANT_HORIZONS_LODS_START_AT_VANILLA_FADE;
    private static final ForgeConfigSpec.BooleanValue DISTANT_HORIZONS_LODS_HIDDEN_IN_FLUIDS;
    private static final ForgeConfigSpec.BooleanValue CHUNKS_FADE_IN_LOD_UNIFORMS_ON_DH_PROGRAM_ONLY;
    private static final ForgeConfigSpec.BooleanValue FLUID_IN_CAMERA_ONCE_PER_FRAME;
    private static final ForgeConfigSpec.BooleanValue RETRY_SKIN_LOOKUPS;
    private static final ForgeConfigSpec.BooleanValue PARTICLES_DRIFT_WITH_WIND;
    private static final ForgeConfigSpec.DoubleValue PARTICLE_DRIFT_STRENGTH;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> PARTICLE_DRIFT_EXCLUDED;
    private static final ForgeConfigSpec.BooleanValue SMOOTH_KINETIC_SPEED_CHANGES;
    private static final ForgeConfigSpec.BooleanValue FAST_SHIP_CHUNK_LOOKUPS;
    private static final ForgeConfigSpec.BooleanValue INSTANCED_SHIPS;
    private static final ForgeConfigSpec.BooleanValue BLOCK_ENTITY_VISUALS_USE_THE_RENDER_ORIGIN;
    private static final ForgeConfigSpec.IntValue INSTANCED_SHIPS_MIN_FAMILY;
    private static final ForgeConfigSpec.BooleanValue INSTANCED_SHIPS_BIOME_TINT;
    private static final ForgeConfigSpec.BooleanValue INSTANCED_SHIPS_OWN_LIGHT_ONLY;
    private static final ForgeConfigSpec.BooleanValue SHIPS_TAKE_WORLD_BIOME;
    private static final ForgeConfigSpec.BooleanValue VMOD_SCHEMATIC_PREVIEW_ATLAS;
    private static final ForgeConfigSpec.BooleanValue GENESIS_PLANET_TEXTURE_FALLBACK;
    private static final ForgeConfigSpec.BooleanValue STELLAR_VIEW_VIEW_CENTER_BY_KIND;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Audio effects: the low-pass muffling mods ask Camafy for (Full Stop's drowning and g-force,",
                "More Weathers' distant thunder).").push("audio");
        FOREIGN_MUFFLED_DIMENSIONS = b.comment(
                        "Dimensions where another mod muffles every sound itself. Camafy's muffling stands down there rather",
                        "than fight it: two mods writing one sound's filter take turns on it, heard as clicks and bursts of",
                        "unmuffled sound. VS Genesis muffles its space (the Great Unknown).")
                .defineListAllowEmpty(List.of("foreignMuffledDimensions"), () -> List.of(GENESIS_SPACE), o -> o instanceof String s && s.contains(":"));
        MUFFLE_REVERB = b.comment(
                        "While a mod's request muffles all sound (Full Stop's drowning and g-force), the reverb every sound",
                        "sends to OpenAL's auxiliary effect slots (Sound Physics' reverb) goes down with it: each slot's gain is",
                        "scaled by the muffle's gain times its treble gain and put back when the muffle lifts. The low-pass sits",
                        "on a source's direct path only, so without this the echoes of sounds were heard through a full blackout.",
                        "Off: the reverb plays on unmuffled.")
                .define("muffleReverb", true);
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
        SHIP_SHADOWS_UNDER_SHADER_PACKS = b.comment(
                        "A shader pack that draws shadows of its own (most do) shades the ground under a ship already, so the",
                        "round shadow above is left out while such a pack is on, as the game's own entity shadows are.",
                        "On: draw it under such a pack as well (two shadows under each ship).")
                .define("shipShadowsUnderShaderPacks", false);
        ENTITY_SHADOWS_ON_SHIPS = b.comment(
                        "An entity standing on a ship casts its shadow on the deck. Vanilla samples the world under the",
                        "entity, and a ship's deck lives in the shipyard, so it found nothing to shade.")
                .define("entityShadowsOnShips", true);
        ENTITY_SHADOWS_ACROSS_SHIPS = b.comment(
                        "An entity's shadow falls on everything under it at once: the ground and every ship there, on every face",
                        "of them that faces up (both faces of a tilted ship's edge, four one-block ships round the feet), laid",
                        "straight down so it is one seamless round shadow. Off: the deck of the one ship the entity stands on,",
                        "along that ship's own nearest axis (0.1.18 to 0.1.35).")
                .define("entityShadowsAcrossShips", true);
        SEATED_SHADOWS_FROM_SEAT = b.comment(
                        "An entity seated on a ship (a VS seat, a chair turned into a ship) casts its shadow straight down from",
                        "where it is drawn. Valkyrien Skies turns the seated body with the ship, and vanilla's shadow with it:",
                        "under a seat on its side the shadow stood on its edge, off to one side. Off: vanilla's shadow.")
                .define("seatedShadowsFromSeat", true);
        FLYWHEEL_FAST_LIGHT_SECTIONS = b.comment(
                        "Flywheel 1.0 (Create's renderer) recollects the light of every section it tracks round a contraption",
                        "whenever light changes within a section of it, reading every block there one world lookup at a time;",
                        "a moving light (a held torch from a dynamic-lighting mod) by a contraption did that many times a",
                        "second and lagged the game. On: those block reads go a section at a time, the same result. Off:",
                        "Flywheel's own reading.")
                .define("flywheelFastLightSections", true);
        STORM_CLOUDS = b.comment(
                        "Clouds darken over the local weather: above a storm cell the clouds are dark (tinted for some weathers,",
                        "as a weather mod declares), fading into the plain clouds round it, so a storm shows from as far as",
                        "clouds are drawn and the dark patch drifts with it. Vanilla's clouds, Backported Clouds and",
                        "Embeddium's clouds; not under a shader pack (the pack draws its own). Off: clouds take one colour,",
                        "the weather's at the camera, as vanilla's do.")
                .define("stormClouds", true);
        STORM_CLOUDS_WHITE_FROM_ABOVE = b.comment(
                        "From above, the clouds over rain or a thunderstorm are white: the dark is a storm's shaded base, seen from under",
                        "it. A storm's clouds go white as you climb past them (within 24 blocks) and stay as thick. Smog, dust and ash",
                        "keep their colour from anywhere. Off: a storm's clouds are dark from every side.")
                .define("stormCloudsWhiteFromAbove", true);
        CLOUDS_IN_WEATHER_FOG = b.comment(
                        "Clouds fade into the fog a weather pulls in (fog, smog, a sandstorm, a blizzard, rain fog...), by their real",
                        "distance from you: in heavy fog the clouds overhead are gone, in a storm's downpour the sky is grey. Without it",
                        "Embeddium's and Backported Clouds' clouds keep their own long fog and show through any weather fog. Only fog a",
                        "weather made; vanilla's, Embeddium's and Backported Clouds' clouds; not under a shader pack.")
                .define("cloudsInWeatherFog", true);
        WEATHER_FOG_WITH_DISTANT_HORIZONS = b.comment(
                        "The fog a weather pulls in (fog, smog, ash fall, a sandstorm, rain fog...) holds with Distant Horizons.",
                        "DH turns vanilla's fog off after every fog setup (its enableVanillaFog option, off by default), which",
                        "wiped the weather's fog with it; and its LOD terrain kept DH's own far fog, so hills showed through a",
                        "weather that had closed the view to 64 blocks. On: the weather fog is put back after DH, and DH's LOD",
                        "fog is told to close in to the same distance for the frame (DH's before-fog event; DH 2.3+ with API 7).",
                        "Only fog a weather made; without DH nothing changes. Since 0.1.42 the fog closes in with the weather: DH's",
                        "own LOD fog is blended toward the weather's by how far the weather is into its pull (a cell's edge, its",
                        "fade), and vanilla's fog within the render distance gets the same blend, so entering a raining cell no",
                        "longer fogs every LOD out at once.")
                .define("weatherFogWithDistantHorizons", true);
        WEATHER_FOG_YIELDS_TO_VANILLA_FOG = b.comment(
                        "Where vanilla's own fog takes over (the camera in water, lava or powder snow, or blinded or in darkness),",
                        "the local weather leaves the fog and its colour alone: no weather pulls the fog in or tints it, and Distant",
                        "Horizons keeps its own fog (fully thick under water, which hides the LODs). Off: weathers fog and tint there",
                        "too, as before 0.1.64 (a storm over a lake thinned DH's underwater fog and its LODs showed through the water).")
                .define("weatherFogYieldsToVanillaFog", true);
        BEDROCK_FOG = b.comment(
                        "Bedrock fog (patch bedrock_fog): deep down near the bottom of an overworld-kind world, away from the sky",
                        "light, a dark fog closes the view in, as the old void fog did: from about 28 blocks above the bottom, to some",
                        "11 blocks standing on the bedrock. A shaft or ravine open to the sky thins it. Not in creative or spectator,",
                        "not on a superflat world. Off: none (the patch off does the same).")
                .define("bedrockFog", true);
        WEATHER_EFFECTS_BEHIND_DISTANT_HORIZONS = b.comment(
                        "Weather drawn in the world past the render distance (More Weathers' distant lightning and the glow it",
                        "lights the cloud with) is hidden behind Distant Horizons' LOD terrain that is nearer. DH keeps its LODs'",
                        "depth to itself, so such things drew over LOD mountains. On: the LODs' depth is written into the depth",
                        "buffer round those draws and taken out again after (the same pass Backported Clouds makes round the",
                        "clouds). Not under a shader pack; without DH nothing changes.")
                .define("weatherEffectsBehindDistantHorizons", true);
        DISTANT_HORIZONS_LODS_FOLLOW_THE_SEASON = b.comment(
                        "With Serene Seasons and Distant Horizons both installed, DH's LOD terrain is rebuilt two seconds after the",
                        "sub-season changes (and once after a join), so its grass and leaves take the season's colours. DH keeps each",
                        "block's tint and its built meshes until something rebuilds them, so the LODs stayed in the season they were",
                        "built in. Client only; nothing is sent or needed on the server.")
                .define("distantHorizonsLodsFollowTheSeason", true);
        DISTANT_HORIZONS_LODS_TAKE_BLOCK_COLORS = b.comment(
                        "Distant Horizons 3.3 and 3.4 ask the game's block colours for a tinted block only once per block and biome and",
                        "then keeps the biome's raw colour, so anything a mod wraps round a block's colour (Quark's Greener Grass,",
                        "on grass, ferns and leaves) reached the chunks near you and not the LODs: a duller, redder green beyond",
                        "the render distance in every season. On: every LOD point asks the block colours as the chunks do. Only",
                        "with DH 3.x; -Dcamafy.dhLodsTakeBlockColors=false leaves DH as it is.")
                .define("distantHorizonsLodsTakeBlockColors", true);
        SERENE_SEASONS_COLOR_CACHE = b.comment(
                        "Serene Seasons works a grass or leaf colour out afresh for every call (the biome's registry entry looked up,",
                        "its tags checked, the season's overlay and saturation applied), and the game's biome blend asks for it 25",
                        "times per block, Xaero's World Map for every map pixel it writes, the chunk builders for every tinted face:",
                        "7% of the owner's render thread in one profile (2026-11-03), half of it tag checks. On: the answer is cached",
                        "per biome, original colour and season (cleared the moment the season changes, when the world changes, and",
                        "once a minute), and Serene Seasons is asked only for colours not seen yet. Only with Serene Seasons 9.x;",
                        "-Dcamafy.sereneSeasonsColorCache=false leaves it as it is.")
                .define("sereneSeasonsColorCache", true);
        DISTANT_HORIZONS_LODS_START_AT_VANILLA_FADE = b.comment(
                        "Distant Horizons draws its LODs under the vanilla terrain from its near clip on, about half the render",
                        "distance (65 blocks at 8 chunks on a 21:9 window), and an LOD is always a whole block, so through the air",
                        "of a carpet, a slab, a fence or iron bars out there the LOD's full cube showed. On: the LODs start where DH",
                        "starts fading the vanilla terrain into them ((near clip + 16) x 1.5, 98 blocks there), clipped rather than",
                        "dithered (with Chunks Fade In: only where it has drawn the vanilla section). Only with DH 3.3 and 3.4;",
                        "-Dcamafy.dhLodsStartAtVanillaFade=false leaves DH as it is.")
                .define("distantHorizonsLodsStartAtVanillaFade", true);
        DISTANT_HORIZONS_LODS_HIDDEN_IN_FLUIDS = b.comment(
                        "While the camera is in water, lava or powder snow (or blind), Distant Horizons paints every LOD in the fog",
                        "colour, but the sky behind them is not that colour (in this pack the sky is drawn without the water's fog),",
                        "so far LOD land showed through the water as pale shapes. On: no LOD is drawn then, as vanilla has no terrain",
                        "past its fog either. Only with DH 3.3 and 3.4; -Dcamafy.dhLodsHiddenInFluids=false leaves DH as it is.")
                .define("distantHorizonsLodsHiddenInFluids", true);
        CHUNKS_FADE_IN_LOD_UNIFORMS_ON_DH_PROGRAM_ONLY = b.comment(
                        "Chunks Fade In fades every Distant Horizons LOD section in with a uniform it sets for each LOD buffer at a",
                        "place in DH's own LOD program, but DH draws with another program whenever one replaces DH's (Colorful",
                        "Lighting's colored LODs, on by default; a shader pack's), and there every LOD buffer raised an OpenGL error",
                        "that DH then parsed and ignored: thousands a frame, about 3 ms of every frame at a 256-chunk LOD distance.",
                        "On: Chunks Fade In's uniform is held back while another program draws the LODs (its fade only ever existed",
                        "in DH's own program). Read live; with any Chunks Fade In beside Distant Horizons (patch chunksfadein_lod_uniform);",
                        "-Dcamafy.chunksFadeInLodUniformsOnDhProgramOnly=false leaves it as shipped.")
                .define("chunksFadeInLodUniformsOnDhProgramOnly", true);
        FLUID_IN_CAMERA_ONCE_PER_FRAME = b.comment(
                        "Which fluid the camera is in (water, lava, powder snow) is asked about fifteen times a frame by the fog",
                        "code of vanilla and of many mods, and each answer reads up to eleven blocks round the camera (through",
                        "Valkyrien Skies' ship lookups in this pack). On: it is worked out once for each camera state while the",
                        "world is drawn and kept until the camera moves or a block changes; the answer is exactly the same.",
                        "-Dcamafy.fluidInCameraOncePerFrame=false leaves it out.")
                .define("fluidInCameraOncePerFrame", true);
        RETRY_SKIN_LOOKUPS = b.comment(
                        "Vanilla asks Mojang for a player's skin once; when that one lookup fails (the session server not answering",
                        "within 15 s at world load, as happened to the owner on 2026-10-31) the player wears the default skin for the",
                        "whole session. On: a skin whose lookup brought nothing is asked for again 20 s later, then 60 s, then 180 s",
                        "later (three tries; Mojang allows one lookup of a profile a minute), for this client's own skin and other",
                        "players' alike. A profile Mojang does not know gets the same three tries and then stays as it is.",
                        "Read live; -Dcamafy.retrySkinLookups=false overrides it.")
                .define("retrySkinLookups", true);
        SMOOTH_KINETIC_SPEED_CHANGES = b.comment(
                        "Create draws its shafts, gears and cogs at an angle that is the time since the client started times their",
                        "speed, so every speed change (a motor scrolled, a real flywheel slowing its network) turned all of them to",
                        "unrelated angles at once: a twitch. On: they go on from the angle they were at, meshing gears still",
                        "meshing. To and from rest and without Flywheel's backend Create's own drawing. Create 6.0.x only.")
                .define("smoothKineticSpeedChanges", true);
        b.pop();
        b.comment("Other mods.").push("compat");
        STREAMS_SPLASHES_END_IN_SOLID_BLOCKS = b.comment(
                        "Streams Reflowing's splash particles end when they have fallen into a solid block. The splash has gravity and",
                        "no collision, so after a dozen ticks it sits inside the ground or the riverbed, where any particle is lit black",
                        "(the black squares at a cascade). Off: Streams Reflowing's own behaviour.")
                .define("streamsSplashesEndInSolidBlocks", true);
        JEI_LEFT_CLICK_DELETES_CARRIED_ITEM = b.comment(
                        "JEI 15 up to 15.62 asks its cheat handler before the item list's delete handler: with",
                        "cheat mode on and an item on the cursor the list says \"Click to delete item\" but a left click gives the",
                        "clicked item instead (under the Mouse Pickup give mode it replaces what the cursor held). On: the cheat",
                        "handler stands down when JEI's own delete would act, so the click deletes as the tooltip says. Read live;",
                        "only on such JEI builds; -Dcamafy.jeiDeleteClick=false leaves the mixin out.")
                .define("jeiLeftClickDeletesCarriedItem", true);
        PRONE_LOOKS_ALONG_THE_VIEW = b.comment(
                        "A player lying on land (Go Prone, or crawling under a block) looks and aims where their view points when",
                        "seen from outside: the game lays the body flat and then sets the head and arms as for a body that stands,",
                        "so the face was fixed 45 degrees toward the ground, and with a Vic's Point Blank gun the face and the gun",
                        "pointed straight into the ground. On: the head follows the view, and the arms of a held Point Blank gun,",
                        "a drawn bow or a loaded crossbow point along the aim. Swimming is not touched. Read live;",
                        "-Dcamafy.proneLooksAlongTheView=false leaves the mixin out.")
                .define("proneLooksAlongTheView", true);
        b.pop();
        b.comment("The local weather on this client.").push("weather");
        PARTICLES_DRIFT_WITH_WIND = b.comment(
                        "Particles drift with the wind (More Weathers' breeze and every storm's wind): smoke, campfire smoke, dust,",
                        "falling leaves, snowflakes, rain splashes, flames, most mods' particles. Each tick a particle's velocity",
                        "eases toward the wind's by its weight (fully for what has none, less the harder it falls), only out",
                        "under the sky (nothing drifts indoors or underground). Particles that steer themselves (portal and",
                        "enchantment particles, vibrations) are never touched, nor is anything placed rather than thrown (no",
                        "motion of its own and no gravity when it first moves: a barrier's or a light block's marker).")
                .define("particlesDriftWithWind", true);
        PARTICLE_DRIFT_STRENGTH = b.comment("How readily particles follow the wind (1: as described; 2: twice as fast; 0: not at all).")
                .defineInRange("particleDriftStrength", 1.0, 0.0, 4.0);
        PARTICLE_DRIFT_EXCLUDED = b.comment(
                        "Particle classes that never drift, by the start of their class name",
                        "(e.g. \"net.minecraft.client.particle.FlameParticle\", \"com.example.mod.particle.\").")
                .defineListAllowEmpty(List.of("particleDriftExcluded"), List::of, o -> o instanceof String);
        b.pop();
        b.comment("Valkyrien Skies.").push("valkyrienSkies");
        BLOCK_ENTITY_VISUALS_USE_THE_RENDER_ORIGIN = b.comment(
                        "Valkyrien Skies tests Flywheel's block entity visuals against the view in world coordinates, but that view is",
                        "relative to Flywheel's render origin, so away from the world's origin every such visual counted as out of",
                        "view and stopped moving: chests stayed shut when opened with a Flywheel backend on. On: the test is made from",
                        "the render origin, ships included. Off: Valkyrien Skies' own test. Read live; only with VS 2.4.11;",
                        "-Dcamafy.blockEntityVisualRenderOrigin=false leaves the mixin out.")
                .define("blockEntityVisualsUseTheRenderOrigin", true);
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
                        "an error, and ships draw as Valkyrien Skies draws them. Such ships are lit as Valkyrien Skies lights",
                        "them, each by its own light in the shipyard; block entities draw as before; a ship whose blocks",
                        "change goes back to Valkyrien Skies' drawing at once and is looked at again a second later.",
                        "Applies at once, no restart.")
                .define("instancedShips", true);
        INSTANCED_SHIPS_MIN_FAMILY = b.comment(
                        "How many identical ships it takes before they are drawn as instances. Each ship drawn that way saves",
                        "about 0.016 ms a frame, so a pair or a handful gain nothing and keep Valkyrien Skies' exact look.")
                .defineInRange("instancedShipsMinFamily", 8, 2, 4096);
        INSTANCED_SHIPS_BIOME_TINT = b.comment(
                        "Instanced ships: grass, leaves, vines, water and every other block tinted by its biome take the",
                        "colours of the biome each ship is in, looked up once a second and faded in over about two seconds",
                        "when the ship moves into another. Off: the colours of the ship's place in the shipyard, as Valkyrien",
                        "Skies draws it (a ship out of its family, drawn by Valkyrien Skies, always has those).",
                        "Applies at once, no restart.")
                .define("instancedShipsBiomeTint", true);
        INSTANCED_SHIPS_OWN_LIGHT_ONLY = b.comment(
                        "Instanced ships: when light changes by them (a held light walked past), Flywheel collects the light",
                        "of only the cells round each ship's blocks, the ones its drawing reads, not of every block of the",
                        "16-block sections the ship touches. A ship with any entity in or by it in the shipyard (a Create",
                        "contraption on its deck reads the same sections) keeps whole sections. Off: whole sections, as",
                        "before (a torch walked among 32 instanced ships cost 700 ms a second of collecting with Starlight).",
                        "Applies at once, no restart.")
                .define("instancedShipsOwnLightOnly", true);
        SHIPS_TAKE_WORLD_BIOME = b.comment(
                        "Ships drawn by Valkyrien Skies (not instanced) take the colours of the biome they are in: grass, leaves,",
                        "vines and water on a ship flown into a swamp turn swamp-coloured, sweeping across the ship over about a",
                        "second, once the biome under the ship changes (looked at once a second). This client's copy of the",
                        "ship's shipyard chunks gets that biome; the server's is untouched. Off: the biome of the ship's place in",
                        "the shipyard, as Valkyrien Skies draws it. Applies at once, no restart.")
                .define("shipsTakeWorldBiome", true);
        b.pop();
        b.comment("VMod.").push("vmod");
        VMOD_SCHEMATIC_PREVIEW_ATLAS = b.comment(
                        "VMod 1.9's schematic preview (the toolgun's Schem mode) draws its blocks with a render type that binds",
                        "no texture, so they took whatever texture was drawn just before: a flat black or lavender preview,",
                        "depending on what else was on screen. On: the type gets the block atlas, as vanilla's block types have.",
                        "Read when VMod builds the type (at startup).")
                .define("schematicPreviewAtlas", true);
        b.pop();
        b.comment("VS Genesis.").push("genesis");
        GENESIS_PLANET_TEXTURE_FALLBACK = b.comment(
                        "VS Genesis draws a planet with the picture named after its dimension, and a world made while the server",
                        "ran (Multiworld's, a Genesis planet through Camafy's genesis.runtimeWorldPlanets) has none: it was the",
                        "missing-texture checkerboard. On: such a planet is drawn with the overworld's picture (the moon's when its",
                        "atmosphere isn't Earth's). A resource pack's picture at genesis:textures/planets/<namespace>/<path>.png wins.")
                .define("planetTextureFallback", true);
        b.pop();
        b.comment("Stellar View.").push("stellarView");
        STELLAR_VIEW_VIEW_CENTER_BY_KIND = b.comment(
                        "Stellar View draws its stars and galaxy from a view center named after the dimension, and has them for the",
                        "overworld, the End, the Aether and the Twilight Forest only: a world made while the server ran (Multiworld's)",
                        "had a bare sky (no Stellar View stars, under VS Genesis' sky too). On: a world with no view center of its",
                        "own shows the one of its kind (an overworld-type world the overworld's, an End-type world the End's, a VS",
                        "Genesis planet or moon of another type the overworld's: the same sky over every body). A resource pack's own",
                        "view center for it wins.")
                .define("viewCenterByKind", true);
        b.pop();
        net.camacraft.camafy.client.voicechat.VoiceClientConfig.define(b); // [voice] the team voice key (0.1.65)
        net.camacraft.camafy.client.gui.TabListRule.define(b); // [playerList] vanilla's tab-list rule in single player (0.1.66)
        net.camacraft.camafy.client.field.FieldClientConfig.define(b); // [fields] how fields are drawn (0.1.100)
        net.camacraft.camafy.client.tooltip.TooltipConfig.define(b); // [tooltips] plain items, lines taken out of every tooltip (0.1.132)
        net.camacraft.camafy.client.compat.ironsspellbooks.ManaHudConfig.define(b); // [manaHud] Iron's Spells' mana on the HUD (0.1.139, patch irons_mana_hud)
        net.camacraft.camafy.client.screen.ScreenClientConfig.define(b); // [screens] pictures from links in server screens (0.1.139)
        net.camacraft.camafy.client.chat.ChatView.define(b); // [chat] the chat's history and smooth scrolling (0.1.143, patches chat_history, chat_smooth_scroll)
        net.camacraft.camafy.client.browser.BrowserSettings.define(b); // [browser] the in-game browser and the links it opens (0.1.147, patch browser_links)
        net.camacraft.camafy.client.updatenotice.UpdateNotices.define(b); // [updateNotices] other mods' update lines kept out of the chat (0.1.152, patch update_notices_hidden)
        SPEC = b.build();
    }

    /**
     * Whether VMod's schematic preview type gets the block atlas ({@code vmod.schematicPreviewAtlas};
     * {@code -Dcamafy.vmodSchematicPreviewAtlas} overrides it). Read once, when VMod builds the type.
     *
     * @since 0.1.37
     */
    public static boolean vmodSchematicPreviewAtlas() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vmod_fixes")) return false;
        String forced = System.getProperty("camafy.vmodSchematicPreviewAtlas");
        if (forced != null) return Boolean.parseBoolean(forced);
        return ConfigUtil.getOr(VMOD_SCHEMATIC_PREVIEW_ATLAS, true);
    }

    /** {@code stellarView.viewCenterByKind} (default true). @since 0.1.47 */
    public static boolean stellarViewViewCenterByKind() {
        if (!net.camacraft.camafy.patch.Patches.isOn("stellar_view_skies")) return false;
        return ConfigUtil.getOr(STELLAR_VIEW_VIEW_CENTER_BY_KIND, true);
    }

    /** {@code genesis.planetTextureFallback} (default true). @since 0.1.46 */
    public static boolean genesisPlanetTextureFallback() {
        return ConfigUtil.getOr(GENESIS_PLANET_TEXTURE_FALLBACK, true);
    }

    /** {@code compat.streamsSplashesEndInSolidBlocks} (default on). @since 0.1.75 */
    public static boolean streamsSplashesEndInSolidBlocks() {
        if (!net.camacraft.camafy.patch.Patches.isOn("stream_splashes")) return false;
        return net.camacraft.camafy.config.ConfigUtil.getOr(STREAMS_SPLASHES_END_IN_SOLID_BLOCKS, true);
    }

    /** JEI 15's cheat handler stands down for a left click that JEI's own delete handler would take (0.1.76). */
    public static boolean jeiLeftClickDeletesCarriedItem() {
        if (!net.camacraft.camafy.patch.Patches.isOn("jei_delete_click")) return false;
        return net.camacraft.camafy.config.ConfigUtil.getOr(JEI_LEFT_CLICK_DELETES_CARRIED_ITEM, true);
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
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_shadows")) return false;
        return ConfigUtil.getOr(SHIP_SHADOWS, true);
    }

    /**
     * Whether a player lying on land is drawn looking and aiming along their view ({@code compat.proneLooksAlongTheView}).
     *
     * @since 0.1.106
     */
    public static boolean proneLooksAlongTheView() {
        if (!net.camacraft.camafy.patch.Patches.isOn("prone_view_pose")) return false;
        return ConfigUtil.getOr(PRONE_LOOKS_ALONG_THE_VIEW, true);
    }

    /**
     * Whether ships keep their blob shadow under a shader pack that draws shadows of its own
     * ({@code render.shipShadowsUnderShaderPacks}).
     *
     * @since 0.1.104
     */
    public static boolean shipShadowsUnderShaderPacks() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_shadows")) return false;
        return ConfigUtil.getOr(SHIP_SHADOWS_UNDER_SHADER_PACKS, false);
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
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_shadows")) return false;
        return ConfigUtil.getOr(ENTITY_SHADOWS_ON_SHIPS, true);
    }

    /**
     * Whether an entity's shadow falls on the ground and every ship and up-facing face under it at once
     * ({@code render.entityShadowsAcrossShips}; {@code -Dcamafy.entityShadowsAcrossShips} overrides it, read live).
     *
     * @since 0.1.36
     */
    public static boolean entityShadowsAcrossShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_shadows")) return false;
        String forced = System.getProperty("camafy.entityShadowsAcrossShips");
        if (forced != null) return Boolean.parseBoolean(forced);
        return ConfigUtil.getOr(ENTITY_SHADOWS_ACROSS_SHIPS, true);
    }

    /**
     * Whether an entity seated on a ship casts its shadow straight down from where it is drawn
     * ({@code render.seatedShadowsFromSeat}; {@code -Dcamafy.seatedShadowsFromSeat} overrides it, read live).
     *
     * @since 0.1.36
     */
    public static boolean seatedShadowsFromSeat() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_shadows")) return false;
        String forced = System.getProperty("camafy.seatedShadowsFromSeat");
        if (forced != null) return Boolean.parseBoolean(forced);
        return ConfigUtil.getOr(SEATED_SHADOWS_FROM_SEAT, true);
    }

    /**
     * Whether Flywheel's light sections are read a section at a time ({@code render.flywheelFastLightSections}).
     *
     * @since 0.1.25
     */
    public static boolean flywheelFastLightSections() {
        if (!net.camacraft.camafy.patch.Patches.isOn("flywheel_light_sections")) return false;
        return ConfigUtil.getOr(FLYWHEEL_FAST_LIGHT_SECTIONS, true);
    }

    /**
     * Whether clouds darken over local weather cells ({@code render.stormClouds}).
     *
     * @since 0.1.36
     */
    public static boolean stormClouds() {
        return ConfigUtil.getOr(STORM_CLOUDS, true);
    }

    /**
     * Whether a rain cloud is white from above ({@code render.stormCloudsWhiteFromAbove}).
     *
     * @since 0.1.78
     */
    public static boolean stormCloudsWhiteFromAbove() {
        return ConfigUtil.getOr(STORM_CLOUDS_WHITE_FROM_ABOVE, true);
    }

    /**
     * Whether clouds fade into the fog a weather pulls in ({@code render.cloudsInWeatherFog}).
     *
     * @since 0.1.37
     */
    public static boolean cloudsInWeatherFog() {
        return ConfigUtil.getOr(CLOUDS_IN_WEATHER_FOG, true);
    }

    /**
     * Whether the fog a weather pulls in holds with Distant Horizons ({@code render.weatherFogWithDistantHorizons}).
     *
     * @since 0.1.41
     */
    public static boolean weatherFogWithDistantHorizons() {
        return ConfigUtil.getOr(WEATHER_FOG_WITH_DISTANT_HORIZONS, true);
    }

    /** Bedrock fog: the patch {@code bedrock_fog} on and {@code render.bedrockFog} (default true). @since 0.1.142 */
    public static boolean bedrockFog() {
        if (!net.camacraft.camafy.patch.Patches.isOn("bedrock_fog")) return false;
        return ConfigUtil.getOr(BEDROCK_FOG, true);
    }

    /** {@code render.weatherFogYieldsToVanillaFog} (default true). @since 0.1.64 */
    public static boolean weatherFogYieldsToVanillaFog() {
        return ConfigUtil.getOr(WEATHER_FOG_YIELDS_TO_VANILLA_FOG, true);
    }

    /**
     * Whether weather drawn past the render distance is hidden behind Distant Horizons' nearer LODs
     * ({@code render.weatherEffectsBehindDistantHorizons}).
     *
     * @since 0.1.42
     */
    public static boolean weatherEffectsBehindDistantHorizons() {
        return ConfigUtil.getOr(WEATHER_EFFECTS_BEHIND_DISTANT_HORIZONS, true);
    }

    /**
     * Whether Distant Horizons' LODs are rebuilt after a sub-season change so they take Serene Seasons' colours
     * ({@code render.distantHorizonsLodsFollowTheSeason}).
     *
     * @since 0.1.59
     */
    public static boolean distantHorizonsLodsFollowTheSeason() {
        if (!net.camacraft.camafy.patch.Patches.isOn("dh_season_colors")) return false;
        return ConfigUtil.getOr(DISTANT_HORIZONS_LODS_FOLLOW_THE_SEASON, true);
    }

    /**
     * Whether Distant Horizons' LODs take the game's block colours for every point ({@code render.distantHorizonsLodsTakeBlockColors}).
     *
     * @since 0.1.63
     */
    public static boolean distantHorizonsLodsTakeBlockColors() {
        if (!net.camacraft.camafy.patch.Patches.isOn("dh_lod_block_colors")) return false;
        return ConfigUtil.getOr(DISTANT_HORIZONS_LODS_TAKE_BLOCK_COLORS, true);
    }

    /**
     * Whether Serene Seasons' grass and foliage colours are cached per biome, colour and season
     * ({@code render.sereneSeasonsColorCache}; {@code client.sereneseasons.SeasonColorCache}).
     *
     * @since 0.1.72
     */
    public static boolean sereneSeasonsColorCache() {
        if (!net.camacraft.camafy.patch.Patches.isOn("serene_seasons_color_cache")) return false;
        return ConfigUtil.getOr(SERENE_SEASONS_COLOR_CACHE, true);
    }

    /**
     * Whether Distant Horizons' LODs start at its vanilla fade rather than its near clip
     * ({@code render.distantHorizonsLodsStartAtVanillaFade}; {@code client.render.DhLodNearClip}).
     *
     * @since 0.1.63
     */
    public static boolean distantHorizonsLodsStartAtVanillaFade() {
        if (!net.camacraft.camafy.patch.Patches.isOn("dh_lod_near_clip")) return false;
        return ConfigUtil.getOr(DISTANT_HORIZONS_LODS_START_AT_VANILLA_FADE, true);
    }

    /**
     * Whether no Distant Horizons LOD is drawn while the camera is in a fluid or blind
     * ({@code render.distantHorizonsLodsHiddenInFluids}; {@code client.render.DhLodNearClip}).
     *
     * @since 0.1.64
     */
    public static boolean distantHorizonsLodsHiddenInFluids() {
        if (!net.camacraft.camafy.patch.Patches.isOn("dh_lod_near_clip")) return false;
        return ConfigUtil.getOr(DISTANT_HORIZONS_LODS_HIDDEN_IN_FLUIDS, true);
    }

    /**
     * Whether Chunks Fade In's per-LOD uniform is held back while a program other than Distant Horizons' own draws the
     * LODs ({@code render.chunksFadeInLodUniformsOnDhProgramOnly}; {@code compat.chunksfadein.ChunksFadeInDhUniforms}).
     *
     * @since 0.1.67
     */
    public static boolean chunksFadeInLodUniformsOnDhProgramOnly() {
        if (!net.camacraft.camafy.patch.Patches.isOn("chunksfadein_lod_uniform")) return false;
        return ConfigUtil.getOr(CHUNKS_FADE_IN_LOD_UNIFORMS_ON_DH_PROGRAM_ONLY, true);
    }

    /**
     * Whether the camera's fluid is worked out once per camera state while the world is drawn
     * ({@code render.fluidInCameraOncePerFrame}; {@code client.camera.FluidInCamera}).
     *
     * @since 0.1.64
     */
    public static boolean fluidInCameraOncePerFrame() {
        if (!net.camacraft.camafy.patch.Patches.isOn("camera_fluid_cache")) return false;
        return ConfigUtil.getOr(FLUID_IN_CAMERA_ONCE_PER_FRAME, true);
    }

    /**
     * Whether a skin lookup that brought nothing is asked for again ({@code render.retrySkinLookups};
     * {@code -Dcamafy.retrySkinLookups} overrides it, read live; {@code client.skin.SkinLookupRetries}).
     *
     * @since 0.1.68
     */
    public static boolean retrySkinLookups() {
        if (!net.camacraft.camafy.patch.Patches.isOn("skin_lookup_retries")) return false;
        String forced = System.getProperty("camafy.retrySkinLookups");
        if (forced != null) return Boolean.parseBoolean(forced);
        return ConfigUtil.getOr(RETRY_SKIN_LOOKUPS, true);
    }

    /** Whether particles drift with the wind ({@code weather.particlesDriftWithWind}). @since 0.1.42 */
    public static boolean particlesDriftWithWind() {
        return ConfigUtil.getOr(PARTICLES_DRIFT_WITH_WIND, true);
    }

    /** How readily particles follow the wind ({@code weather.particleDriftStrength}). @since 0.1.42 */
    public static double particleDriftStrength() {
        return ConfigUtil.getOr(PARTICLE_DRIFT_STRENGTH, 1.0);
    }

    /** Particle classes that never drift, by name prefix ({@code weather.particleDriftExcluded}). @since 0.1.42 */
    public static List<? extends String> particleDriftExcluded() {
        return ConfigUtil.getOr(PARTICLE_DRIFT_EXCLUDED, List.of());
    }

    /**
     * Whether Valkyrien Skies' client ship chunk lookups skip chunks outside the shipyard
     * ({@code valkyrienSkies.fastShipChunkLookups}).
     *
     * @since 0.1.26
     */
    public static boolean fastShipChunkLookups() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_client_ships")) return false;
        return ConfigUtil.getOr(FAST_SHIP_CHUNK_LOOKUPS, true);
    }

    /**
     * Whether identical ships are drawn as Flywheel instances ({@code valkyrienSkies.instancedShips}, experimental).
     *
     * @since 0.1.31
     */
    /** Flywheel's block entity visuals are tested from its render origin (0.1.77). */
    public static boolean blockEntityVisualsUseTheRenderOrigin() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_client_ships")) return false;
        return ConfigUtil.getOr(BLOCK_ENTITY_VISUALS_USE_THE_RENDER_ORIGIN, true);
    }

    public static boolean instancedShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_instanced_ships")) return false;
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

    /**
     * Whether instanced ships take their biome's grass, foliage and water colours ({@code valkyrienSkies.instancedShipsBiomeTint}).
     *
     * @since 0.1.36
     */
    public static boolean instancedShipsBiomeTint() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_instanced_ships")) return false;
        return ConfigUtil.getOr(INSTANCED_SHIPS_BIOME_TINT, true);
    }

    /**
     * Whether Flywheel collects only the light round instanced ships' blocks ({@code valkyrienSkies.instancedShipsOwnLightOnly}).
     *
     * @since 0.1.37
     */
    public static boolean instancedShipsOwnLightOnly() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_instanced_ships")) return false;
        return ConfigUtil.getOr(INSTANCED_SHIPS_OWN_LIGHT_ONLY, true);
    }

    /**
     * Whether ships drawn by Valkyrien Skies take the biome of their place in the world ({@code valkyrienSkies.shipsTakeWorldBiome}).
     *
     * @since 0.1.38
     */
    public static boolean shipsTakeWorldBiome() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_client_ships")) return false;
        return ConfigUtil.getOr(SHIPS_TAKE_WORLD_BIOME, true);
    }

    /**
     * Whether Create's turning parts keep their angle through a speed change ({@code render.smoothKineticSpeedChanges}).
     *
     * @since 0.1.36
     */
    public static boolean smoothKineticSpeedChanges() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_smooth_speeds")) return false;
        return ConfigUtil.getOr(SMOOTH_KINETIC_SPEED_CHANGES, true);
    }

    /** Whether another mod's muffle owns this dimension ({@code audio.foreignMuffledDimensions}). */
    public static boolean foreignMuffledDimension(ResourceLocation dimension) {
        List<? extends String> list = ConfigUtil.getOr(FOREIGN_MUFFLED_DIMENSIONS, null);
        String id = dimension.toString();
        return list == null ? id.equals(GENESIS_SPACE) : list.contains(id);
    }

    /** {@code audio.muffleReverb} (default true). @since 0.1.81 */
    public static boolean muffleReverb() {
        return ConfigUtil.getOr(MUFFLE_REVERB, true);
    }
}
