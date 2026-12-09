package net.camacraft.camafy;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.util.List;

/**
 * Camafy's own settings, in {@code config/camafy-common.toml} (the weight model has its own
 * {@code camafy-weight.toml}): Valkyrien Skies, since 0.1.21 Thirst Was Taken and since 0.1.22 liquids. COMMON rather
 * than per-world SERVER, because some settings act when a server starts, before any world's server
 * config is read, and the client reads the drinking ones too.
 *
 * @since 0.1.8
 */
public final class CamafyConfig {
    private CamafyConfig() {}

    public static final String FILE_NAME = "camafy-common.toml";

    static final ForgeConfigSpec SPEC;
    /** The file's version, for {@link net.camacraft.camafy.config.ConfigMigrator}: 0 in a file that predates it. @since 0.1.50 */
    private static final ForgeConfigSpec.IntValue CONFIG_VERSION;
    /** The version this Camafy writes. 1: genesis.runtimeWorldPlanets no longer makes planets by itself (0.1.50). */
    private static final int CURRENT_VERSION = 1;
    private static final ForgeConfigSpec.BooleanValue AD_ASTRA_SHIP_GRAVITY;
    private static final ForgeConfigSpec.BooleanValue SCALED_SHIP_FIXES;
    private static final ForgeConfigSpec.BooleanValue CLOCKWORK_CONTROLLERS_OFF_SMALL_SHIPS;
    private static final ForgeConfigSpec.BooleanValue CONTACT_GOVERNOR;
    private static final ForgeConfigSpec.DoubleValue CONTACT_GOVERNOR_MARGIN;
    private static final ForgeConfigSpec.BooleanValue MOVING_PISTONS_PASS_THROUGH;
    private static final ForgeConfigSpec.BooleanValue REDSTONE_BRIDGE;
    private static final ForgeConfigSpec.DoubleValue REDSTONE_BRIDGE_HYSTERESIS;
    private static final ForgeConfigSpec.BooleanValue WEIGHTLESS_LIGHT_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_READS_DONT_LOAD;
    private static final ForgeConfigSpec.BooleanValue C2ME_STORAGE_THREADS_ALWAYS_WAKE;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_CHUNKS_GENERATE_ALONE;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_CHUNKS_WITHOUT_HALO;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_BORDER_LIGHT;
    private static final ForgeConfigSpec.BooleanValue SHIPS_SMOTHER_FIRE;
    private static final ForgeConfigSpec.BooleanValue SHIPS_CATCH_FIRE;
    private static final ForgeConfigSpec.BooleanValue FIRE_SPREADS_ACROSS_SHIPS;
    private static final ForgeConfigSpec.BooleanValue LOADING_SHIPS_HOLD_ONLY_AT_THEIR_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue SHIP_CARRY_FOLLOWS_THE_DECK;
    private static final ForgeConfigSpec.BooleanValue RUNTIME_DIMENSIONS;
    private static final ForgeConfigSpec.BooleanValue SHIP_TERRAIN_MOVES_SAVED;
    private static final ForgeConfigSpec.BooleanValue SHIP_CARRY_KEEPS_THE_SPIN;
    private static final ForgeConfigSpec.IntValue SHIP_CARRY_SPIN_TICKS;
    private static final ForgeConfigSpec.BooleanValue DECKS_DONT_MAKE_MOBS_JUMP;
    private static final ForgeConfigSpec.BooleanValue CARRIED_STEPS_TURN_WITH_THE_DECK;
    private static final ForgeConfigSpec.BooleanValue JUKEBOXES_FOLLOW_SHIPS;
    private static final ForgeConfigSpec.BooleanValue WAKE_UNFROZEN_SHIPS;
    private static final ForgeConfigSpec.BooleanValue UNFROZEN_SHIPS_START_AT_REST;
    private static final ForgeConfigSpec.BooleanValue WALL_CONTACT_FINISHES_THE_MOVE;
    private static final ForgeConfigSpec.BooleanValue SHIPS_DRIFT_IN_CURRENTS;
    private static final ForgeConfigSpec.BooleanValue SHIP_PATHS;
    private static final ForgeConfigSpec.DoubleValue CURRENT_DRAG;
    private static final ForgeConfigSpec.DoubleValue CURRENT_SPEED;
    private static final ForgeConfigSpec.BooleanValue VMOD_PASTES_ALL_LET_GO;
    private static final ForgeConfigSpec.BooleanValue SHIP_CHUNKS_STAY_IN_THEIR_DIMENSION;
    private static final ForgeConfigSpec.BooleanValue RESENT_SHIPS_REPLACE_LOADED_ONES;
    private static final ForgeConfigSpec.BooleanValue RESPAWNED_PLAYERS_KEEP_THEIR_SHIPS;
    private static final ForgeConfigSpec.BooleanValue SHIPS_IGNORE_SPECTATORS;
    private static final ForgeConfigSpec.BooleanValue LIQUID_COATINGS;
    private static final ForgeConfigSpec.BooleanValue HAND_DRINKING;
    private static final ForgeConfigSpec.BooleanValue HAND_DRINKING_WITHOUT_THIRST;
    private static final ForgeConfigSpec.IntValue HAND_DRINKING_COOLDOWN;
    private static final ForgeConfigSpec.BooleanValue HAND_DRINKING_FOLLOWS_THIRST;
    private static final ForgeConfigSpec.BooleanValue FLUID_LOGGING;
    private static final ForgeConfigSpec.IntValue WEATHER_CLOUD_SYNC_RANGE;
    private static final ForgeConfigSpec.BooleanValue WEATHER_SNOW_LINES;
    private static final ForgeConfigSpec.BooleanValue WEATHER_NATURAL_DIMENSIONS_ONLY;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> WEATHER_ALSO_IN, WEATHER_NEVER_IN;
    private static final ForgeConfigSpec.BooleanValue GENESIS_PRECISE_SKY_CLOCK;
    private static final ForgeConfigSpec.BooleanValue GENESIS_NEAREST_STAR_CACHE;
    private static final ForgeConfigSpec.BooleanValue GENESIS_TIME_COMMAND_SHOWS_TIME_OF_DAY;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> GENESIS_RUNTIME_WORLD_PLANETS;
    private static final ForgeConfigSpec.BooleanValue GENESIS_LOCAL_TIME_ON_PLANETS;
    private static final ForgeConfigSpec.BooleanValue GENESIS_TRAVEL_KEEPS_MOTION;
    private static final ForgeConfigSpec.BooleanValue GENESIS_GROUND_FACE_AGREES;
    private static final ForgeConfigSpec.BooleanValue GENESIS_ENTRY_MATCHES_THE_VIEW;
    private static final ForgeConfigSpec.BooleanValue GENESIS_TRAVEL_CARRIES_PHYSGUN_HOLDS;
    private static final ForgeConfigSpec.DoubleValue GENESIS_RUNTIME_PLANET_SPACING;
    private static final ForgeConfigSpec.BooleanValue GENESIS_STAR_HEAT;
    private static final ForgeConfigSpec.BooleanValue FANTASY_WORLD_EVENTS;
    private static final ForgeConfigSpec.BooleanValue FANTASY_WORLDS_TICK;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> CLOSED_DIMENSIONS;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> REDIRECTED_DIMENSIONS;
    /**
     * {@code worlds.redirectedDimensions}' default: Ad Astra's orbits into Genesis' space beside their bodies, Ad Astra's moon
     * folded into Genesis' (0.1.107; until then Earth orbit alone).
     */
    private static final List<String> DEFAULT_REDIRECTS = List.of(
            "ad_astra:earth_orbit -> genesis:great_unknown near minecraft:overworld if genesis",
            "ad_astra:moon -> genesis:moon if genesis_ad_astra",
            "ad_astra:moon_orbit -> genesis:great_unknown near genesis:moon if genesis",
            "ad_astra:mars_orbit -> genesis:great_unknown near ad_astra:mars if genesis_ad_astra",
            "ad_astra:venus_orbit -> genesis:great_unknown near ad_astra:venus if genesis_ad_astra",
            "ad_astra:mercury_orbit -> genesis:great_unknown near ad_astra:mercury if genesis_ad_astra",
            "ad_astra:glacio_orbit -> genesis:great_unknown near ad_astra:glacio if genesis_ad_astra");

    private static final ForgeConfigSpec.BooleanValue MULTIWORLD_LIST_PER_SAVE;
    private static final ForgeConfigSpec.BooleanValue FANTASY_WORLDS_KEEP_THEIR_DATA;
    private static final ForgeConfigSpec.BooleanValue GENESIS_ENTITIES_LAND_ON_BODIES;
    private static final ForgeConfigSpec.BooleanValue GENESIS_ROCKETS_REACH_BODIES;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> GENESIS_ROCKET_TIERS;
    private static final ForgeConfigSpec.BooleanValue CREATE_FLYWHEELS_STORE_ENERGY;
    private static final ForgeConfigSpec.DoubleValue CREATE_FLYWHEEL_ENERGY;
    private static final ForgeConfigSpec.DoubleValue CREATE_FLYWHEEL_TORQUE;
    private static final ForgeConfigSpec.DoubleValue CREATE_FLYWHEEL_COAST_SECONDS;
    private static final ForgeConfigSpec.DoubleValue CREATE_FLYWHEEL_LAG_SECONDS;
    private static final ForgeConfigSpec.BooleanValue CREATE_FLYWHEEL_SPIN_UP_OVERSTRESSES;
    private static final ForgeConfigSpec.BooleanValue CREATE_FLYWHEEL_FAR_SIDE_FOLLOWS_WHEEL;
    private static final ForgeConfigSpec.BooleanValue CREATE_PROPAGATION_GUARD;
    private static final ForgeConfigSpec.BooleanValue CREATE_FLYWHEEL_REVERSAL;
    private static final ForgeConfigSpec.BooleanValue CREATE_FLYWHEELS_EXCHANGE_MOMENTUM;
    private static final ForgeConfigSpec.BooleanValue AIRLESS_PLACES;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> AIRLESS_DIMENSIONS;
    private static final ForgeConfigSpec.BooleanValue SUMMON_MULTIPLES;
    private static final ForgeConfigSpec.IntValue SUMMON_LIMIT;
    private static final ForgeConfigSpec.BooleanValue TICK_COMMAND;
    private static final ForgeConfigSpec.BooleanValue DISABLE_PATCHES;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ENABLED_PATCHES;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> DISABLED_PATCHES;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        CONFIG_VERSION = b.comment("Which Camafy last moved this file's defaults forward. Don't edit it.")
                .defineInRange("configVersion", 0, 0, Integer.MAX_VALUE);
        b.comment("Patches for other mods and for Minecraft (0.1.110; patch.Patches). Camafy carries repairs and tweaks of other",
                "mods and of the game, and gameplay features of its own (ship redstone, local chat, combat tags and more). They",
                "are all off unless they are switched on here, so a pack that adds Camafy for a mod built on it gets nothing it",
                "didn't ask for; a patch one of the pack's mods relies on is on anyway. /camafy patches lists every patch, what",
                "it does and why it is on or off; Camafy's README has the table. Read once at startup: a change takes a restart.",
                "The rest of this file only matters for a patch that is on, or for a mod that uses Camafy's library.").push("patches");
        DISABLE_PATCHES = b.comment("true (the default): every patch is off, except those enabledPatches names and those a loaded mod needs.",
                        "false: every patch is on, except those disabledPatches names.")
                .define("disablePatches", true);
        ENABLED_PATCHES = b.comment("Patches that are on while disablePatches is true, by id: [\"ship_redstone\", \"jei_delete_click\"].")
                .defineListAllowEmpty("enabledPatches", List.of(), o -> o instanceof String s && !s.isBlank());
        DISABLED_PATCHES = b.comment("Patches that stay off while disablePatches is false, by id, even one a loaded mod needs.")
                .defineListAllowEmpty("disabledPatches", List.of(), o -> o instanceof String s && !s.isBlank());
        b.pop();
        b.comment("Valkyrien Skies").push("valkyrienSkies");
        AD_ASTRA_SHIP_GRAVITY = b.comment(
                        "Valkyrien Skies ships fall at Ad Astra's gravity: none in its orbits, 1.622 m/s^2 on the Moon, and so on",
                        "for every planet in Ad Astra's data, addon planets included. Without this, Valkyrien Skies gives every",
                        "dimension without a vs_dimension_parameters datapack entry Earth's gravity, and Ad Astra ships none.",
                        "Set when the server starts. A dimension that already has a vs_dimension_parameters entry (from any",
                        "datapack), VS Genesis's space and dimensions VLib has settings for are left alone. The server log lists",
                        "what was set. Takes effect on the next server start.")
                .define("adAstraShipGravity", true);
        SCALED_SHIP_FIXES = b.comment(
                        "Corrections to Valkyrien Skies 2.4.11's physics for scaled ships (/vs scale, VS Genesis's space): below",
                        "scale 1 VS's air drag (computed for the ship at full size, which flings a small ship that spins or rolls)",
                        "is replaced by the drag of the scaled hull, and pushes Camafy applies at a point on a scaled ship act at the",
                        "scaled lever arm. Off: VS's own behaviour. Other VS builds are always left alone.")
                .define("scaledShipFixes", true);
        CLOCKWORK_CONTROLLERS_OFF_SMALL_SHIPS = b.comment(
                        "VS Clockwork's balloon and wander controllers come off a ship Valkyrien Skies has scaled below 1 (VS Genesis's",
                        "space, /vs scale) while they hold no balloon or wander block: holding nothing, they still turn the ship toward",
                        "upright with a torque sized for a full-size ship, which throws a ship at 1/16 into a tumble of hundreds of rad/s.",
                        "Off: the controllers stay.")
                .define("clockworkControllersOffSmallShips", true);
        CONTACT_GOVERNOR = b.comment(
                        "A physics step in which a ship touched terrain or another ship (or took a collision impulse) may not leave",
                        "it with more energy than it had, beyond the margin below: contacts only give back what met, so nothing",
                        "can fling a ship millions of blocks. Steps in free flight are never judged, whatever the speed.")
                .define("contactGovernor", true);
        CONTACT_GOVERNOR_MARGIN = b.comment(
                        "How much a ship's speed may still rise (m/s) in a contact step, and the energy of that rise: room for its",
                        "own thrust while it scrapes along or lifts off.")
                .defineInRange("contactGovernorMarginMps", 10.0, 0.0, 10000.0);
        MOVING_PISTONS_PASS_THROUGH = b.comment(
                        "A piston's head and the blocks it moves are, for the two ticks of their stroke, moving_piston blocks, and",
                        "Valkyrien Skies 2.4.11 takes those for full solid cubes: the moment a piston starts to extend, a whole block",
                        "appears inside the ship it pushes (or the wall a ship's piston pushes against) and VS flings the two apart.",
                        "On: moving pistons have no physics shape for their two ticks (ships go through them); the head and the",
                        "pushed blocks are ordinary blocks again when the stroke ends. Takes effect at the next game start.")
                .define("movingPistonsPassThrough", true);
        REDSTONE_BRIDGE = b.comment(
                        "Redstone between ships and the world, and between ships: for redstone, a ship block counts as if it stood",
                        "in the world cell its centre is in now (and a world block shows in the ship cell its centre is in), so a",
                        "ship carrying a redstone block lights the world's lamps, opens doors and fires pistons as it passes, a",
                        "lamp or piston on a ship turns on beside a world redstone block or lever, and two ships power each other.",
                        "Each turns off again when the ship moves on. Only empty cells pass a signal: a world block in a cell wins.")
                .define("redstoneBridge", true);
        REDSTONE_BRIDGE_HYSTERESIS = b.comment(
                        "How far (blocks) a ship block's centre must go past the face of the cell it counts in before it counts in",
                        "the next one: a ship resting on a cell boundary, or rocking on it, doesn't switch things on and off.")
                .defineInRange("redstoneBridgeHysteresis", 0.2, 0.0, 0.45);
        WEIGHTLESS_LIGHT_BLOCKS = b.comment(
                        "Light blocks (minecraft:light: the invisible debug light, and the lights Lively Lighting places, also on",
                        "ships) and structure voids are nothing to Valkyrien Skies 2.4.11's physics: no volume (VS took each for a",
                        "block of hull that displaces water, so lights under a ship's waterline lifted it out of the water) and no",
                        "mass (VS gives a block it has no mass for a ton). A waterlogged one is its water. Ships that already hold",
                        "such blocks have their mass worked out again once when they load. Off: Valkyrien Skies' own behaviour.",
                        "Takes effect at the next game start.")
                .define("weightlessLightBlocks", true);
        SHIPYARD_READS_DONT_LOAD = b.comment(
                        "Valkyrien Skies 2.4.11's checks between the world and nearby ships (fire spreading to a ship, lava,",
                        "explosions, ladders, mobs' paths) read the shipyard where a world position lands in a ship within a few",
                        "blocks. Where that's a shipyard chunk that isn't loaded (none of the ship's blocks in it, or a ship VS has",
                        "unloaded: past shipUnloadDistance, 196 blocks, while fire still ticks out to the simulation distance) each",
                        "check loaded the chunk on the server thread and waited for it, and the chunk unloaded again: a fire",
                        "burning beside such a ship stalled the server on every one of its ticks. On: such a read finds air",
                        "without loading anything. Off: Valkyrien Skies' own behaviour.")
                .define("shipyardReadsDontLoad", true);
        SHIPYARD_CHUNKS_GENERATE_ALONE = b.comment(
                        "Valkyrien Skies 2.4.11 keeps a ship's blocks in ordinary chunks far out in the world (the shipyard) and",
                        "loads each with the 24 empty chunks round it. Vanilla brings a chunk in by its neighbours out to 8",
                        "chunks, generated or read back from disk alike, so one ship chunk coming in pulled hundreds of chunks",
                        "with it. Several ships created or loaded at once (joining a world, flying up to a fleet) stalled the",
                        "server for seconds and could run the heap out. On: a shipyard chunk's terrain stages run alone, with no",
                        "neighbours, and those that only make terrain do nothing; its biomes, its light (lit with its eight",
                        "neighbours, as ever), saving and what it holds are unchanged. Off: Valkyrien Skies' own behaviour.",
                        "Read when a world starts.")
                .define("shipyardChunksGenerateAlone", true);
        SHIPYARD_CHUNKS_WITHOUT_HALO = b.comment(
                        "Round every ship chunk it loads, vanilla keeps a chunk holder for each chunk within 15 (about 1,150 for",
                        "a small ship): room for neighbours to be generated in, empty once shipyard chunks come in alone, and",
                        "walked every tick by vanilla's chunk ticking and by Valkyrien Skies' own search for newly loaded",
                        "chunks. On: in the shipyard only the 24 full chunks round a ship chunk and the ring of light-initialised",
                        "chunks those need are kept (about 100 holders for that small ship); a chunk that something asks for by",
                        "name gets its holder. Needs shipyardChunksGenerateAlone. Off: vanilla's halo. Read when a world starts.")
                .define("shipyardChunksWithoutHalo", true);
        SHIPYARD_BORDER_LIGHT = b.comment(
                        "Without Starlight, the shipyard cells next to a ship's blocks that lie in the next chunk could keep no",
                        "light at all, and the faces turned to them were drawn pitch black (one-block ships, chairs, a hull across",
                        "a chunk border), by Valkyrien Skies and instanced alike. On: once a ship's chunks are in (and again ten",
                        "seconds later), those cells' light is worked out again. Off: Valkyrien Skies' own behaviour.")
                .define("shipyardBorderLight", true);
        SHIPS_SMOTHER_FIRE = b.comment(
                        "Ships put out fire: a fire block whose cell a solid block of a ship covers (a hull set down on burning",
                        "ground, or sliding through a fire) goes out, as placing a block there would. Off: ships pass through fire.")
                .define("shipsSmotherFire", true);
        SHIPS_CATCH_FIRE = b.comment(
                        "Experimental. Ships catch fire like entities: a ship whose flammable blocks (wood, wool...) touch fire or lava",
                        "burns for 8 seconds (15 after lava) after it last touched it, drawn with the entity flames, and while it",
                        "burns sets its own flammable blocks on real fire (with doFireTick on). It goes out mostly under water or in",
                        "the rain. Stone, metal and obsidian ships never catch. Off: ships never catch fire.")
                .define("shipsCatchFire", true);
        FIRE_SPREADS_ACROSS_SHIPS = b.comment(
                        "Fire spreads between ships and the world, and from ship to ship, by vanilla's own rules: a fire block on a",
                        "ship can set the world's flammable blocks beside it alight and the other way round, a burning ship (and the",
                        "fire on it) can set a ship beside it alight, and none of it happens with doFireTick off. This replaces",
                        "Valkyrien Skies 2.4.11's own spread, which ignored doFireTick, never reached another ship and burned the",
                        "fire's own neighbours twice. Off: Valkyrien Skies' own spread (and no ship-to-ship fire from a burning ship).")
                .define("fireSpreadsAcrossShips", true);
        LOADING_SHIPS_HOLD_ONLY_AT_THEIR_BLOCKS = b.comment(
                        "Valkyrien Skies 2.4.11 stops every move of a body near a ship that isn't loaded for it yet, and its server",
                        "sends a player who moves anyway back: \"near\" was the whole chunk round the ship's blocks and 16 blocks",
                        "above and below, so making or deleting a ship froze everyone close by for a moment (the one who made it",
                        "above all). On: a body is held only at the ship's own blocks, where it could fall through a deck that",
                        "hasn't arrived. Off: Valkyrien Skies' own behaviour.")
                .define("loadingShipsHoldOnlyAtTheirBlocks", true);
        SHIP_CARRY_FOLLOWS_THE_DECK = b.comment(
                        "Valkyrien Skies 2.4.11 carries a body along with a ship (turning it too) for 25 ticks after it last counted",
                        "as standing on it, and counts a body beside a hull or up to 1.7 blocks over a deck as standing on it: a",
                        "player walking or flying past a moving ship was dragged along, and one walking off a fast spinning ship",
                        "was swung round with it. On: a body stands on a ship only where a block of the ship holds it up (never",
                        "flying in creative), and a carried body that has no block of the ship within two blocks under it is let",
                        "go of at once, with the ship's motion at that point (it flies off straight). Gravity Unbound's plating",
                        "riders, weightless bodies and passengers are left to Valkyrien Skies. Off: Valkyrien Skies' own behaviour.")
                .define("shipCarryFollowsTheDeck", true);
        SHIP_CARRY_KEEPS_THE_SPIN = b.comment(
                        "A body a turning ship lets go of with the ship's momentum (it jumped, walked or was knocked off the deck)",
                        "keeps turning as the deck turned it, like a body leaving a spinning platform: its facing goes on turning",
                        "at the ship's rate for shipCarrySpinTicks ticks (0: until it lands), easing out over the last few, and",
                        "stops when it lands, swims, climbs, glides or is carried by a ship again. Valkyrien Skies 2.4.11 turned a",
                        "leaving body for 25 ticks by carrying it on with the ship (dragging it along too); with the carry ending",
                        "at the deck's edge or on a jump, the turn ended with it. Off: a released body stops turning at once.")
                .define("shipCarryKeepsTheSpin", true);
        SHIP_CARRY_SPIN_TICKS = b.comment("How many ticks a released body keeps the ship's turn (0: until it lands).")
                .defineInRange("shipCarrySpinTicks", 25, 0, 1200);
        DECKS_DONT_MAKE_MOBS_JUMP = b.comment(
                        "Valkyrien Skies 2.4.11 makes a mob walking on a ship jump every few ticks: its movement control takes the",
                        "ship block the mob stands on for a block it is stuck in (the ship's block shape is read at the mob's whole",
                        "world block position, which lies inside the deck whenever the deck's top isn't at a whole world height),",
                        "and jumps to get out. On: a mob jumps out of a ship block only when its feet really are inside one, judged",
                        "in the ship's own frame. Off: Valkyrien Skies' own behaviour.")
                .define("decksDontMakeMobsJump", true);
        CARRIED_STEPS_TURN_WITH_THE_DECK = b.comment(
                        "Valkyrien Skies 2.4.11 carries a body with a turning ship by the motion of the deck where the body was at",
                        "the START of the tick, added to where it is now: the body's own step of that tick (walking, a jump, a push) is",
                        "never turned with the deck, so on a spinning ship a walk is pulled sideways by a tick of the turn every tick",
                        "(at 30 RPM 18 degrees off the way the player looks) and the drawn view steps sideways at every tick. On: the",
                        "step is turned with the deck too, as if the body had been standing on the deck all through the tick. Bodies",
                        "this side moves itself only (the local player on its client; mobs, items and the rest on the server), and",
                        "not Gravity Unbound's field riders or bodies another mod steers. Off: Valkyrien Skies' own carry.")
                .define("carriedStepsTurnWithTheDeck", true);
        RUNTIME_DIMENSIONS = b.comment(
                        "Valkyrien Skies 2.4.11 lets a dimension be added to or removed from its ship world only inside a server tick,",
                        "but a dimension made or deleted while the server runs (Multiworld's /mw create, any mod using Fantasy) comes",
                        "between ticks: the next tick crashed the server (\"Constraints failed\" in VS's setPlayers), and so did VS's own",
                        "removal of a dimension that went away. On: such a change waits for the start of the next tick, and VS keeps",
                        "a dimension whose level went away (/mw delete) until the server stops (it can't forget one safely while",
                        "running). Off: VS's own behaviour.")
                .define("runtimeDimensions", true);
        SHIP_TERRAIN_MOVES_SAVED = b.comment(
                        "Valkyrien Skies 2.4.11 copies a ship's chunks into the dimension it moves to (VS Genesis carrying it into",
                        "space and down onto a planet, a portal) and empties the old ones without marking either for saving: a copied",
                        "chunk that unloaded before a block in it changed came back as air, and the ship flew on invisible with its",
                        "riders thrown off (landing on a Multiworld world, where VS loads the ship a few ticks late). On: both are",
                        "saved like any changed chunk. Off: Valkyrien Skies' own behaviour.")
                .define("shipTerrainMovesSaved", true);
        JUKEBOXES_FOLLOW_SHIPS = b.comment(
                        "A jukebox made part of a ship while it plays: the song stops where the jukebox was and goes on from the",
                        "same point at the jukebox on the ship, following it (players without Camafy hear it from the start), and",
                        "taking the disc out on the ship stops it. Off: the song stays behind where the jukebox was.")
                .define("jukeboxesFollowShips", true);
        WAKE_UNFROZEN_SHIPS = b.comment(
                        "A ship set moving again after being static (VMod's pastes, /vs commands, any mod that freezes ships) is",
                        "woken in the physics engine with the smallest push, taken back the next tick. Valkyrien Skies 2.4.11 left",
                        "such a ship asleep, hanging where it was until something hit it. Off: Valkyrien Skies' own behaviour.")
                .define("wakeUnfrozenShips", true);
        UNFROZEN_SHIPS_START_AT_REST = b.comment(
                        "A ship let go of after being held static for half a second or more (VMod's physgun freeze, /vs commands,",
                        "any mod that freezes ships) starts at rest. Valkyrien Skies 2.4.11 keeps a static ship's last speed and spin",
                        "and gives them back the moment it moves again, so a ship frozen while it tumbled went on tumbling as soon as",
                        "it was let go (in VS Genesis' space, where nothing slows it, for good). Off: Valkyrien Skies' own behaviour.")
                .define("unfrozenShipsStartAtRest", true);
        SHIPS_DRIFT_IN_CURRENTS = b.comment(
                        "Ships drift with the water they float in: a hull in flowing water (a Streams Reflowing or Dynamic Waters",
                        "river, a vanilla stream: whatever the water's own flow says) is dragged toward the current's velocity.",
                        "Valkyrien Skies 2.4.11 drags a hull against the water as if it stood still. Off: Valkyrien Skies' own behaviour.")
                .define("shipsDriftInCurrents", true);
        SHIP_PATHS = b.comment(
                        "Ships follow paths of nodes set with /shippath (or by a mod: Game Start's arena ships): flown by force from",
                        "node to node at a set speed, held level and on heading, pausing where a node says. Off: no path moves a ship.")
                .define("shipPaths", true);
        CURRENT_DRAG = b.comment("Drag of the current on each hull block in the water, newtons per m/s of the hull's speed against the water.",
                        "1500: a plank raft settles at about 70% of a 1 m/s current (400: about 45%); more also slows a ship driven through a current more.")
                .defineInRange("currentDrag", 1500.0, 0.0, 100000.0);
        CURRENT_SPEED = b.comment("The current's speed in m/s for a flow of 1 (Streams Reflowing's river speeds run 0 to 2; vanilla's flowing water is 1).")
                .defineInRange("currentSpeed", 1.0, 0.0, 20.0);
        VMOD_PASTES_ALL_LET_GO = b.comment(
                        "VMod 1.9's toolgun pastes ships static and lets them go ten ticks later, but a second paste in those ten",
                        "ticks made it forget the first, whose ships stayed static until the physgun grabbed them. On: every",
                        "pasted ship is let go. Off: VMod's own behaviour.")
                .define("vmodPastesAllLetGo", true);
        SHIP_CHUNKS_STAY_IN_THEIR_DIMENSION = b.comment(
                        "Valkyrien Skies 2.4.11 sends a ship's chunks to the players watching that ship, but looks them up by the",
                        "chunk's position alone: when a ship moves to another dimension (VS Genesis carrying it to space) the new",
                        "dimension's chunks went to players still in the old one, whose client read them into the wrong world (an",
                        "\"Error executing task on Client\" or another world's blocks). On: a dimension's chunks only ever go to",
                        "players in that dimension. Off: Valkyrien Skies' own behaviour.")
                .define("shipChunksStayInTheirDimension", true);
        RESENT_SHIPS_REPLACE_LOADED_ONES = b.comment(
                        "Client side: when Valkyrien Skies 2.4.11's server sends a ship the client already has (a ship that just",
                        "changed dimension with the player on it), its client threw \"Received ship create packet for already",
                        "loaded ship\" and kept the old copy in the old dimension: the player was left at the ship's shipyard",
                        "position behind VS Genesis' transition screen. On: the new copy replaces the old one. Off: Valkyrien",
                        "Skies' own behaviour.")
                .define("resentShipsReplaceLoadedOnes", true);
        RESPAWNED_PLAYERS_KEEP_THEIR_SHIPS = b.comment(
                        "A player who respawns stays the same player to Valkyrien Skies 2.4.11. Its tables of who watches a ship's",
                        "chunks kept the dead player (until the garbage collector took it, and then nobody), so the ships round a",
                        "player who had died could stop reaching that player's client: invisible ships, rubber-banding where they",
                        "are. On: the dead player's place in those tables goes to the new player at once. Off: Valkyrien Skies' own",
                        "behaviour.")
                .define("respawnedPlayersKeepTheirShips", true);
        SHIPS_IGNORE_SPECTATORS = b.comment(
                        "Ships never carry or turn a player in spectator mode. Valkyrien Skies 2.4.11 counted a spectator over or",
                        "beside a ship as standing on it and dragged it along (and turned it with the ship).",
                        "Off: Valkyrien Skies' own behaviour.")
                .define("shipsIgnoreSpectators", true);
        WALL_CONTACT_FINISHES_THE_MOVE = b.comment(
                        "A move that ends against a wall still finishes. Valkyrien Skies 2.4.11 handles the horizontal collision",
                        "in Entity.move itself and then cancels the rest of the move, so a body touching a wall never reaches",
                        "the floor's zeroing of its vertical velocity (nor stepOn, the step sounds, the block speed factor or the",
                        "fire checks): standing against a wall, gravity piled up in its velocity every tick, and walking off an",
                        "edge it fell at that speed (a player 4 s against a wall left a hole at 64 m/s, Full Stop billed 13 to 20",
                        "damage; the owner's report of 2026-11-02). On: the rest of vanilla's move runs before VS's handler.",
                        "Off: Valkyrien Skies' own behaviour. -Dcamafy.wallContactFinishesTheMove=false also turns it off.")
                .define("wallContactFinishesTheMove", true);
        b.pop();
        b.comment("Thirst Was Taken").push("thirst");
        HAND_DRINKING = b.comment(
                        "Drinking mods' liquids straight from the world, the way Thirst Was Taken drinks water: crouch, empty hand",
                        "(both hands when Thirst Was Taken's own DrinkBothHandNeeded is on) and right-click the liquid. Which liquids",
                        "and what a mouthful does is up to the mod that adds them (Flow Fun!). Water is left to Thirst Was Taken,",
                        "whose own drinking by hand is its canDrinkByHand setting (off by default).")
                .define("handDrinking", true);
        HAND_DRINKING_WITHOUT_THIRST = b.comment("Allow drinking liquids by hand without Thirst Was Taken installed too (their effects only).")
                .define("handDrinkingWithoutThirst", false);
        HAND_DRINKING_FOLLOWS_THIRST = b.comment(
                        "With Thirst Was Taken installed, drinking liquids by hand follows its own canDrinkByHand (config/thirst/common.toml):",
                        "off there, no liquid is drunk by hand either (the owner, 2026-10-17: \"I should only be able to drink from hand when",
                        "the canDrinkByHand config option is enabled with thirst was taken\"). Off: handDrinking alone decides, as before 0.1.42.")
                .define("handDrinkingFollowsThirst", true);
        HAND_DRINKING_COOLDOWN = b.comment("Ticks between two mouthfuls.")
                .defineInRange("handDrinkingCooldownTicks", 16, 1, 200);
        b.pop();
        b.comment("Liquids").push("liquids");
        FLUID_LOGGING = b.comment(
                        "Fluid-logging: a mod's liquids (Flow Fun!'s) fill waterloggable blocks (slabs, stairs, fences, walls, panes,",
                        "trapdoors, lanterns, Gravity Unbound's plating...) the way water does: a bucket of one on an empty block,",
                        "or its source spreading next to one; an empty bucket takes it back out. Gases, hot liquids (600 K and",
                        "up: vanilla never lava-logs either) and liquids their mod keeps out stay out. Off: no new block takes",
                        "another liquid (blocks already holding one keep it).")
                .define("fluidLogging", true);
        LIQUID_COATINGS = b.comment(
                        "Coats: a living thing (or a Valkyrien Skies ship) that has been in a liquid stays covered in it for a",
                        "while, the liquid's own short status effect. A fuel's coat catches from any flame near it and burns",
                        "longer, water (and rain) leaves it wet: its fire goes out and it doesn't catch until it has dried; other",
                        "coats hold an effect. Which liquids coat and how is up to the mod that adds them (Flow Fun!). A coat grows",
                        "with how deep and how long the body was in, runs down afterwards and is washed off by another liquid.",
                        "Off: nothing is coated (coats there are go at once).")
                .define("coatings", true);
        b.pop();
        b.comment("Local weather").push("weather");
        WEATHER_CLOUD_SYNC_RANGE = b.comment(
                        "Clients learn of a weather cell that darkens the sky (a storm, rain, smog, a sandstorm...) this many blocks",
                        "past its edge, so its dark clouds show from afar (Camafy's storm clouds, camafy-client.toml",
                        "render.stormClouds; Backported Clouds draws clouds up to 2048 blocks away, so 2304 shows a storm's shade",
                        "as far as its clouds are drawn). Every other cell, and any cell when this is lower, is sent within the",
                        "server's view distance plus 64 blocks, as before. 0: as before. (0.1.36-0.1.38: cloudSyncRange, 1024; renamed in",
                        "0.1.39 so existing files take the new reach: the old key is dropped.)")
                .defineInRange("cloudShadeSyncRange", 2304, 0, 8192);
        WEATHER_SNOW_LINES = b.comment(
                        "A weather that forces rain or snow and has a snow line (More Weathers' acid rain, hail, blizzard and ice",
                        "storm) falls as snow where the season's temperature is below its line and as rain above it: rain in a Serene",
                        "Seasons winter becomes snow, a blizzard in summer becomes rain, on both sides (the sheet, splashes, sounds,",
                        "isRainingAt, snow layers). Off: a forced kind falls at every temperature, as before 0.1.64.")
                .define("forcedPrecipitationFollowsTheSnowLine", true);
        WEATHER_NATURAL_DIMENSIONS_ONLY = b.comment(
                        "Local weather (cells, and a weather mod's base wind) happens only in dimensions whose type is natural, has",
                        "sky light and no ceiling: the overworld and its kind, the Aether, the Twilight Forest, VS Genesis' and Ad",
                        "Astra's planets. A dimension type that is not natural (DimDoors' Limbo and its pockets, Genesis' space)",
                        "gets none, whatever its sky. Off: sky light and no ceiling alone decide, as before 0.1.115 (wind blew",
                        "through Limbo). alsoIn and neverIn below win either way; what was decided for a dimension is logged",
                        "once, when it is first asked.")
                .define("naturalDimensionsOnly", true);
        WEATHER_ALSO_IN = b.comment(
                        "Dimensions that get local weather whatever their type: ids, '*' wildcards (dimdoors:*), type:<dimension type",
                        "id> or kind:<overworld|nether|end|other>, as Camafy's Dimensions reads them. Empty: none added.")
                .defineListAllowEmpty("alsoIn", List.of(),
                        o -> o instanceof String s && net.camacraft.camafy.world.Dimensions.invalidEntries(List.of(s)).isEmpty());
        WEATHER_NEVER_IN = b.comment(
                        "Dimensions that never get local weather, in the same grammar; wins over alsoIn. Empty: none taken away.")
                .defineListAllowEmpty("neverIn", List.of(),
                        o -> o instanceof String s && net.camacraft.camafy.world.Dimensions.invalidEntries(List.of(s)).isEmpty());
        b.pop();
        b.comment("C2ME (Concurrent Chunk Management Engine)").push("c2me");
        C2ME_STORAGE_THREADS_ALWAYS_WAKE = b.comment(
                        "C2ME 0.2.0-alpha.13 reads and writes chunks on storage threads of its own, and wakes one only when its",
                        "queue looked empty before a request was added. When the thread empties the queue and falls asleep in",
                        "between, the request waits, and so does every chunk read after it, until something is written: chunks",
                        "that take a minute to load (C2ME logs 'Chunk read at pos ... took too long'), or a frozen game when",
                        "the server itself is waiting for the chunk. Loading many Valkyrien Skies ships at once (each in",
                        "regions of its own, read by several threads) made it likely. On: the thread is woken after every",
                        "request and sleeps a second at most. Off: C2ME's own behaviour. Only with that C2ME build.")
                .define("storageThreadsAlwaysWake", true);
        b.pop();
        b.comment("VS Genesis").push("genesis");
        GENESIS_PRECISE_SKY_CLOCK = b.comment(
                        "VS Genesis 0.7 turns its orbits and planets by its clock (the game time plus what /time moved it by)",
                        "converted to a float, which holds whole ticks only to about 700 days of that clock: past it the sun,",
                        "moon and planets move a tick at a time instead of every frame, and after a few /time add 10000d they",
                        "stood still for seconds and then jumped. On: the same turn worked out exactly. Off: Genesis' own.",
                        "Only with Genesis 0.7.")
                .define("preciseSkyClock", true);
        GENESIS_NEAREST_STAR_CACHE = b.comment(
                        "VS Genesis 0.7 works every getTimeOfDay out from the nearest star, searched through the whole celestial",
                        "registry on each call (a position, a pair and a boxed distance per body, a stream and an Optional): the sky,",
                        "the lightmap, the fog and the renderers ask dozens of times a frame, about 5% of everything the game",
                        "allocated in the owner's recording of 2026-11-04. On: the star found is kept per planet and tick and the",
                        "search runs once a tick; a new tick, another world or a body added to the registry searches again, so",
                        "nothing is approximated. Off: Genesis' own. Only with Genesis 0.7; -Dcamafy.genesisNearestStarCache=false",
                        "leaves the mixin out for a run.")
                .define("cacheNearestStar", true);
        GENESIS_TIME_COMMAND_SHOWS_TIME_OF_DAY = b.comment(
                        "VS Genesis 0.7 makes /time add, /time set and /time query daytime answer its whole clock, cut to the",
                        "largest int: past it every /time add said \"Set the time to 2147483647\". On: they answer the time",
                        "of day again, as vanilla does (the time itself moves the same either way). Only with Genesis 0.7.")
                .define("timeCommandShowsTimeOfDay", true);
        GENESIS_RUNTIME_WORLD_PLANETS = b.comment(
                        "Worlds made while the server runs (Multiworld, anything on Nucleoid's Fantasy) that become VS Genesis planets by",
                        "themselves. Empty by default since 0.1.50: a world is put in space with /planet (create, moon, or add for a",
                        "world that exists). A world listed here gets a body of its own in Genesis' solar system at once (its sky is Genesis', ships fly from it into",
                        "space and land on it from there), kept in a datapack in the world folder (datapacks/camafy_runtime_planets:",
                        "edit a planet's size, orbit or atmosphere there, it applies from the next start; disable the pack to keep",
                        "those worlds plain). Entries as Camafy's Dimensions reads them: ids, multiworld:*, type:...,",
                        "kind:overworld|nether|end. Empty: none. Only with Genesis 0.7.")
                .defineListAllowEmpty("runtimeWorldPlanets", List.of(),
                        o -> o instanceof String s && net.camacraft.camafy.world.Dimensions.invalidEntries(List.of(s)).isEmpty());
        GENESIS_LOCAL_TIME_ON_PLANETS = b.comment(
                        "VS Genesis 0.7 keeps one clock for every planet, and /time set sets that clock: the overworld's hour, and",
                        "on any other planet (a Multiworld world made a planet, Genesis' moon) whatever hour that clock is there",
                        "(/time set midnight on a Multiworld planet gave dawn); sleeping there didn't move the clock at all. On:",
                        "/time set run on such a planet sets its own time of day, and a night slept through there brings its",
                        "morning (the other planets' hours move with the one clock). Off: Genesis' own. Only with Genesis 0.7.")
                .define("localTimeOnPlanets", true);
        GENESIS_GROUND_FACE_AGREES = b.comment(
                        "VS Genesis lays a world's sky on one face of its planet, and draws the planet below you and lets a ship out",
                        "over the opposite one: a different continent under you on the way up, and at noon you came out over the night",
                        "side. On: the planet below and a ship's way out use the sky's face. Off: Genesis' own. Only with Genesis 0.7;",
                        "-Dcamafy.genesisGroundFace=false leaves the mixins out.")
                .define("groundFaceAgrees", true);
        GENESIS_ENTRY_MATCHES_THE_VIEW = b.comment(
                        "VS Genesis brings a ship in from space when it touches a planet, and from there the planet below looks far smaller",
                        "than it just did: arriving throws you back from it. On: ships and whatever falls alone come in further out, where",
                        "the planet looks as it will on arrival (46 blocks over Earth at 8 chunks). Off: when they touch it.",
                        "-Dcamafy.genesisEntryWindow=false forces it off.")
                .define("entryMatchesTheView", true);
        GENESIS_TRAVEL_KEEPS_MOTION = b.comment(
                        "VS Genesis 0.7 turns a ship flying out to space (or down to a planet) so the planet is under it, and turns",
                        "its velocity with it, but not its spin: a ship turning about its own up came out of the transition",
                        "tumbling about another axis. And what rode the ship (a mob, an item) kept its old velocity, unturned and",
                        "at the planet's scale, while the ship's went to space's 1/16. On: the spin turns with the ship, and what",
                        "Genesis carries keeps its motion as the ship's is carried (turned, and scaled as Genesis scales the ship's).",
                        "Off: Genesis' own. Only with Genesis 0.7.")
                .define("travelKeepsMotion", true);
        GENESIS_TRAVEL_CARRIES_PHYSGUN_HOLDS = b.comment(
                        "A ship held by VMod's physgun while VS Genesis 0.7 moves it to space (or down to a planet) kept the hold's",
                        "target as it was in the old world: the orientation from before Genesis turned the ship, and the distance at",
                        "the old world's scale. A moment after arriving the physgun whirled the ship round (14 rad/s, nearly two",
                        "turns, 2026-10-30) to the old orientation, and held it 16 times too far from the now 1/16-size player. On:",
                        "the hold is carried as the ship is (its orientation turned by Genesis' rotation, its distance scaled by the",
                        "travel's scale, the player's look taken afresh). Off: VMod's own. Only with Genesis 0.7 and VMod 1.9.")
                .define("travelCarriesPhysgunHolds", true);
        GENESIS_RUNTIME_PLANET_SPACING = b.comment(
                        "How far beyond the outermost planet a new runtime planet's orbit is (genesis.runtimeWorldPlanets and /planet",
                        "create without a distance), in space blocks. Earth orbits Genesis' sun at 15,000. Before 0.1.50: 6,000.")
                .defineInRange("runtimePlanetSpacing", 24000.0, 500.0, 10_000_000.0);
        GENESIS_STAR_HEAT = b.comment(
                        "Stars burn what comes close (genesis:star bodies in VS Genesis' space): within a star's heat range (2.5 of its",
                        "radii from its centre unless /planet set <star> heat says otherwise) living things are set alight and hurt,",
                        "more the closer they are, and a ship catches fire; inside the star it is fast. Fire Resistance, Fire",
                        "Protection and heat-resistant armour (#camafy:heat_resistant_armor, Ad Astra's space suits) protect. Off: no",
                        "heat. Only with Genesis 0.7.")
                .define("starHeat", true);
        GENESIS_ENTITIES_LAND_ON_BODIES = b.comment(
                        "What falls into a planet or moon in VS Genesis' space lands on it: Genesis lands ships (and what rides them)",
                        "that touch a body; a player, mob or item on its own went through the body's cube. On: within half the",
                        "body's size of its centre it is put on that world's surface, near its origin as Genesis lands a ship. Not",
                        "into a world in worlds.closedDimensions. Only with Genesis 0.7.")
                .define("entitiesLandOnBodies", true);
        GENESIS_ROCKETS_REACH_BODIES = b.comment(
                        "Ad Astra's rockets fly to VS Genesis' planets and moons: every Genesis body whose world exists here (its moon,",
                        "Malachite, worlds made with /planet create|moon|add) and isn't in worlds.closedDimensions is listed on Ad",
                        "Astra's planet screen, landed on with its lander, and a rocket can be launched from it. Off: only the planets",
                        "in Ad Astra's own data. Only with Genesis 0.7 and Ad Astra.")
                .define("rocketsReachGenesisBodies", true);
        GENESIS_ROCKET_TIERS = b.comment(
                        "The rocket tier a Genesis body needs, '<body id>=<tier>'. A body not listed: 1 for a moon of Earth, 2 for a",
                        "body of Earth's star at 0.6 to 1.6 times Earth's distance from it (or a moon of one), 3 for the rest of that",
                        "system, 4 round another star. Bodies in Ad Astra's own data keep their own tier.")
                .defineListAllowEmpty("rocketTiers", List.of(),
                        o -> o instanceof String s && s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+ *= *[0-9]+"));
        b.pop();
        b.comment("Worlds made while the server runs").push("worlds");
        FANTASY_WORLD_EVENTS = b.comment(
                        "Nucleoid's Fantasy (Multiworld's worlds) adds and deletes worlds without Forge's level load and unload events,",
                        "so mods that learn of worlds from them (Distant Horizons, ...) knew nothing of a world made while the server",
                        "ran until a restart (Distant Horizons threw on every change of world into one). On: the events are posted",
                        "when Fantasy adds or deletes a world. Only with Fantasy (Multiworld).")
                .define("fantasyWorldEvents", true);
        FANTASY_WORLDS_TICK = b.comment(
                        "Forge ticks the server's worlds from a list it rebuilds only when told the worlds changed, and Nucleoid's",
                        "Fantasy (Multiworld) never tells it: a world made while the server ran was never ticked until a restart (no",
                        "mobs, crops, block ticks, time or level tick events, so VS Genesis never lifted a ship out of it), and a",
                        "deleted one went on being ticked. On: Forge is told when Fantasy adds or deletes a world. Only with Fantasy.")
                .define("fantasyWorldsTick", true);
        MULTIWORLD_LIST_PER_SAVE = b.comment(
                        "Multiworld keeps its list of worlds in the instance's config folder, not in the save, and opens every world on",
                        "it in every save: worlds made while testing one save turned up in a brand new one. On: a world on the list is",
                        "opened only in a save that has it (its folder under the save's dimensions), so each save keeps its own worlds",
                        "and a new save starts with none. Off: Multiworld's own. Only with Multiworld.")
                .define("multiworldListPerSave", true);
        FANTASY_WORLDS_KEEP_THEIR_DATA = b.comment(
                        "A world Nucleoid's Fantasy makes (Multiworld's worlds) keeps its seed, time and weather in data of its own,",
                        "and Fantasy assumes nobody replaces it. The Sift puts its own wrapper round the data of every world but the",
                        "overworld, and Fantasy then threw while the world was made: /mw create and /planet create failed with an",
                        "InvocationTargetException. On: such a world gets its own data back. Only with Fantasy (Multiworld).")
                .define("fantasyWorldsKeepTheirData", true);
        CLOSED_DIMENSIONS = b.comment(
                        "Worlds nobody may travel into, while they stay registered and loaded: portals, rockets, /execute in ... tp,",
                        "VS Genesis' ships landing are all refused, and a player who logs in or respawns in one is sent to the",
                        "overworld's spawn. Entries as Camafy's Dimensions reads them (ids, * wildcards, type:..., kind:...), each",
                        "optionally followed by 'if <mod id>' (closed only while that mod is loaded). /dimensions close|open edits",
                        "this list. A world also in redirectedDimensions is redirected, not closed.")
                .defineListAllowEmpty("closedDimensions", List.of(),
                        o -> o instanceof String s && net.camacraft.camafy.world.ClosedDimensions.invalidEntries(List.of(s)).isEmpty());
        REDIRECTED_DIMENSIONS = b.comment(
                        "Worlds whose travellers go somewhere else: '<from> -> <to>', then optionally 'near <VS Genesis body>' (they",
                        "arrive where Genesis puts a ship leaving that body, and its pull leaves them be a while) and 'if <mod id>'",
                        "(only while that mod is loaded). <from> as Camafy's Dimensions reads it (ids, * wildcards, type:...), <to> a",
                        "world's id. Rockets, portals and /execute in ... tp into <from> go to <to> instead, with what rides them; a",
                        "player who logs in in <from> is sent on. A planet of Ad Astra's data redirected to a VS Genesis body's world gives",
                        "that body its place on Ad Astra's rocket screen (its tier, temperature and orbit; the body's world is where the",
                        "rocket lands) and is gone from the screen itself (since 0.1.107). The default makes one solar system of Ad Astra",
                        "and Genesis: every Ad Astra orbit leads into Genesis' space beside its body, and Ad Astra's moon is Genesis' moon",
                        "(Genesis-Ad Astra puts desh and cheese ore on it).")
                .defineListAllowEmpty("redirectedDimensions", DEFAULT_REDIRECTS,
                        o -> o instanceof String s && net.camacraft.camafy.world.DimensionRedirects.invalidEntries(List.of(s)).isEmpty());
        b.pop();
        b.comment("Create").push("create");
        CREATE_FLYWHEELS_STORE_ENERGY = b.comment(
                        "Create's flywheel works as a real flywheel (Create 6.0.x): it keeps its own spin, stores energy in it, and",
                        "when nothing else drives its network it drives it itself, at its own speed, slowing as the machines draw",
                        "on it (and the network's speed with it). Spinning it up loads the network driving it; driven slower than",
                        "it spins, it gives its surplus back. Off: Create's own flywheel, which only looks like it keeps spinning.")
                .define("flywheelsStoreEnergy", true);
        CREATE_FLYWHEEL_ENERGY = b.comment(
                        "The energy a flywheel stores at Create's top speed, 256 RPM, in stress-unit seconds (energy grows with the",
                        "square of the spin). The machines on a coasting flywheel's network draw it down by their stress, so this sets",
                        "how fast a load stops it: at the default, from 128 RPM, a fan (2 SU per RPM) about 13 s, a drill or mixer",
                        "(4) about 7 s, a press (8) about 4 s, four presses about 1 s, against a minute with nothing on it. Replaces",
                        "0.1.36's flywheelEnergy (32768, four times as much: loads hardly shortened the coast).")
                .defineInRange("flywheelStoredEnergy", 8192.0, 1.0, 1.0E9);
        CREATE_FLYWHEEL_TORQUE = b.comment(
                        "The most a flywheel takes from or gives to its shaft, in SU per RPM (as Create counts a machine's stress",
                        "impact): the most a wheel being spun up loads its network with (it takes in proportion to how far behind it",
                        "is, see flywheelLagSeconds), the most it gives back when driven slower than it spins, and its capacity while",
                        "it drives its network itself (every flywheel turning with it adds as much). A heavier network overstresses:",
                        "its machines stop and the wheels run down against them at this torque.")
                .defineInRange("flywheelTorque", 64.0, 1.0, 1.0E6);
        CREATE_FLYWHEEL_COAST_SECONDS = b.comment(
                        "How long a free flywheel (nothing on its network but shafts) coasts from 256 RPM to a stop, in seconds: its",
                        "bearing's friction. Machines on its network make it stop sooner, the more stress the sooner.")
                .defineInRange("flywheelCoastSeconds", 120.0, 1.0, 100000.0);
        CREATE_FLYWHEEL_LAG_SECONDS = b.comment(
                        "How far a flywheel lags what spins it up, as a time constant in seconds. Being spun up it loads its network",
                        "in proportion to how far it is behind the shaft (up to flywheelTorque), so a line of flywheels takes a lot",
                        "of stress at once, and a network pays more energy than the wheels store. Each wheel of a line speeds up",
                        "only as fast as the one before it lets it: a line spins up as a wave, every wheel about this much behind",
                        "the last, and settles at one speed. Flywheels turning together on one network share their energy and load.")
                .defineInRange("flywheelLagSeconds", 1.0, 0.05, 60.0);
        CREATE_FLYWHEEL_SPIN_UP_OVERSTRESSES = b.comment(
                        "On: a network too weak for the flywheels it spins up overstresses (its machines stop, the wheels take",
                        "everything) until they have caught up. Off: a flywheel takes only what its network can spare, so it never",
                        "overstresses one and a weak network just spins it up slowly.")
                .define("flywheelSpinUpOverstresses", true);
        CREATE_FLYWHEEL_FAR_SIDE_FOLLOWS_WHEEL = b.comment(
                        "On: what a flywheel drives (the shafts, gears and machines on its far side, away from what turns it) turns",
                        "at the wheel's own speed: still while the wheel hasn't started, rising as it spins up, slowing with it as it",
                        "coasts. Off: Create's way, the whole network at its source's speed at once while the wheel catches up.")
                .define("flywheelFarSideFollowsWheel", true);
        CREATE_PROPAGATION_GUARD = b.comment(
                        "On: Create's kinetic propagation (the speeds handed from block to block when a source starts, stops or",
                        "changes) is cut off, with a line in the log, when it recurses deeper than a thousand blocks or keeps",
                        "re-sourcing the same block, instead of overflowing the server's stack (a crash: Camafy 0.1.41 did that",
                        "with a coasting line of flywheels; the cause is fixed, this is the backstop). Only with Create 6.0.x.")
                .define("propagationGuard", true);
        CREATE_FLYWHEEL_REVERSAL = b.comment(
                        "On: a flywheel whose shaft starts turning the other way (its motor reversed, or a network turning the",
                        "other way joined to it) gives its far side nothing while it is braked: it is a load on the network at up to",
                        "flywheelTorque until it has stopped, then spins up the input's way, and only then drives what is past it",
                        "again; a far side meeting flywheels coasting the other way takes them over one by one the same way (each",
                        "braked as a load, then spun up). Off: 0.1.42's way (a braked wheel drove its far side the old way with its",
                        "stored energy, and a far side slipped against wheels coasting the other way for as long as they turned).")
                .define("flywheelReversal", true);
        CREATE_FLYWHEELS_EXCHANGE_MOMENTUM = b.comment(
                        "On: on a network a flywheel drives by itself, the wheels trade spin through their clutches as real",
                        "flywheels do: a wheel slower than its shaft takes up to flywheelTorque from it, a faster one gives as much",
                        "back, whatever its own far side draws comes out of that wheel, and the wheel driving the network pays only",
                        "for what it turns itself; nothing overstresses for it. So a line whose wheels turn at different speeds",
                        "(its motor removed half way through spinning up) ends up turning as one at about their average, less",
                        "friction. Off: 0.1.42's way (the driving wheel paid every wheel's take at the speed of whatever turned",
                        "that wheel, so such a line lost most of its energy in a few seconds). Lines driven by a motor are unchanged.")
                .define("flywheelsExchangeMomentum", true);
        b.pop();
        b.comment("Air (compat.space.Air)").push("air");
        AIRLESS_PLACES = b.comment(
                        "Camafy tells mods where there is no air of its own: VS Genesis's space (the Great Unknown, subspace), Ad",
                        "Astra's orbits and the dimensions listed below. Full Stop's sonic booms and shock cones don't form there.",
                        "A pocket of air an oxygen distributor keeps on a ship or base is breathable but doesn't make the place",
                        "airy (a ship flying through space moves through vacuum). Off: there is air everywhere.")
                .define("airlessPlaces", true);
        AIRLESS_DIMENSIONS = b.comment(
                        "More dimensions without air of their own, by id (Genesis's space and Ad Astra's orbits are found by themselves).")
                .defineListAllowEmpty("airlessDimensions", List.of("ad_astra:moon", "ad_astra:mercury"),
                        o -> o instanceof String s && !s.isBlank());
        b.pop();
        b.comment("Commands").push("commands");
        SUMMON_MULTIPLES = b.comment(
                        "/summon with counts and riding stacks (command.SummonMultiples): /summon pig*12 summons twelve pigs,",
                        "/summon zombie,spider a zombie riding a spider (the rider first, then what it rides; any length), and a",
                        "count anywhere in the list repeats the whole stack (zombie,spider*5; several counts multiply). Plain",
                        "/summon, its position and nbt and its tab completion stay vanilla's. Read when commands are registered",
                        "(a server start, /reload). Off: vanilla's /summon alone.")
                .define("summonMultiples", true);
        SUMMON_LIMIT = b.comment("The most entities one /summon may make (the stack times its counts).")
                .defineInRange("summonLimit", 1000, 1, 100000);
        TICK_COMMAND = b.comment(
                        "1.20.3's /tick command (command.TickCommand, tick.TickRates): /tick query, rate <1-10000>, freeze, unfreeze,",
                        "step [<time>|stop], sprint <time>|stop, with vanilla's messages, permission level 3 and vanilla's rules: a",
                        "frozen game ticks no entity but players and what they ride, no block entity, no scheduled, random or chunk",
                        "tick, no raid, weather, daylight or block event; a rate sets the server's tick length and every Camafy",
                        "client's; a sprint runs ticks as fast as they go. Valkyrien Skies' physics follows (synchronized, three",
                        "physics ticks a game tick, none while frozen) and Create's trains stand still frozen. Read when commands are",
                        "registered (a server start, /reload). Off: no /tick (the game runs at 20 a second as before).")
                .define("tickCommand", true);
        b.pop();
        net.camacraft.camafy.combat.CombatConfig.define(b); // [combat] (0.1.51)
        net.camacraft.camafy.season.SeasonConfig.define(b); // [seasons] (0.1.59)
        net.camacraft.camafy.compat.voicechat.VoiceConfig.define(b); // [voice] team voice over Simple Voice Chat (0.1.65)
        net.camacraft.camafy.chat.ChatConfig.define(b); // [chat] local text chat (0.1.65)
        net.camacraft.camafy.npc.NpcLooksConfig.define(b); // [npcLooks] shown entities out of the player list (0.1.66)
        net.camacraft.camafy.bans.BansConfig.define(b); // [bans] item bans, /itemban (0.1.70)
        net.camacraft.camafy.enchant.EnchantControl.defineConfig(b); // [enchantments] enchantment control, /enchantments (0.1.109)
        net.camacraft.camafy.clientmods.ClientModsConfig.define(b); // [clientMods] [darkness] mods every client must have, True Darkness held the same (0.1.74)
        net.camacraft.camafy.network.ServerboundLimits.define(b); // [network] what a client may send a server (0.1.89)
        net.camacraft.camafy.screen.ScreenConfig.define(b); // [screens] server-sent screens (0.1.95)
        net.camacraft.camafy.economy.EconomyConfig.define(b); // [economy] the economy hook and its stand-in (0.1.96)
        net.camacraft.camafy.storage.StorageConfig.define(b); // [storage] shared storage: its mode, folder and database (0.1.98)
        net.camacraft.camafy.field.FieldConfig.define(b); // [fields] areas shown as an animated wall (0.1.100)
        net.camacraft.camafy.compat.enigmaticgraves.GraveConfig.define(b); // [graves] Warzone graves, a host's graves rule (0.1.107)
        net.camacraft.camafy.schedule.ScheduleConfig.define(b); // [schedules] the time zone of every schedule (0.1.108)
        net.camacraft.camafy.announce.AnnounceConfig.define(b); // [announce] server announcements (0.1.108)
        net.camacraft.camafy.compat.champions.ChampionStagesConfig.define(b); // [champions] Champions by Majrusz's difficulty stage (0.1.109)
        net.camacraft.camafy.protection.LoginProtectionConfig.define(b); // [loginProtection] protected until in control after a login or a hop (0.1.129)
        net.camacraft.camafy.compat.pingwheel.PingCircleConfig.define(b); // [pingWheel] who sees a ping in Ping Wheel's default channel (0.1.139)
        net.camacraft.camafy.compat.waterframes.WaterFramesLinksConfig.define(b); // [waterframes] the sites WaterFrames 3's displays may show (0.1.144)
        net.camacraft.camafy.news.NewsConfig.define(b); // [news] news and patch notes from the website (0.1.147)
        SPEC = b.build();
    }

    /** Registers the file. Called once from the mod constructor. */
    public static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, SPEC, FILE_NAME);
        // a value still on an old default moves to the new one; a value someone set is left alone
        net.camacraft.camafy.config.ConfigMigrator.register(context.getModEventBus(), SPEC, CONFIG_VERSION, CURRENT_VERSION, from -> {
            if (from < 1) {
                net.camacraft.camafy.config.ConfigMigrator.move(GENESIS_RUNTIME_WORLD_PLANETS, List.of("kind:overworld"), List.of());
            }
        });
    }

    /** {@code valkyrienSkies.clockworkControllersOffSmallShips} (default true). @since 0.1.80 */
    public static boolean clockworkControllersOffSmallShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("clockwork_fixes")) return false;
        return ConfigUtil.getOr(CLOCKWORK_CONTROLLERS_OFF_SMALL_SHIPS, true);
    }

    /** {@code valkyrienSkies.scaledShipFixes} (default true). @since 0.1.18 */
    public static boolean scaledShipFixes() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(SCALED_SHIP_FIXES, true);
    }

    /** {@code valkyrienSkies.contactGovernor} (default true). @since 0.1.18 */
    public static boolean contactGovernor() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(CONTACT_GOVERNOR, true);
    }

    /** {@code valkyrienSkies.contactGovernorMarginMps} (default 10). @since 0.1.18 */
    public static double contactGovernorMarginMps() {
        return ConfigUtil.getOr(CONTACT_GOVERNOR_MARGIN, 10.0);
    }

    /** {@code valkyrienSkies.movingPistonsPassThrough} (default true). @since 0.1.19 */
    public static boolean movingPistonsPassThrough() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(MOVING_PISTONS_PASS_THROUGH, true);
    }

    /** {@code valkyrienSkies.redstoneBridge} (default true). @since 0.1.20 */
    public static boolean redstoneBridge() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_redstone")) return false;
        return ConfigUtil.getOr(REDSTONE_BRIDGE, true);
    }

    /** {@code valkyrienSkies.shipyardChunksGenerateAlone} (default true). @since 0.1.32 */
    public static boolean shipyardChunksGenerateAlone() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_shipyard_chunks")) return false;
        return ConfigUtil.getOr(SHIPYARD_CHUNKS_GENERATE_ALONE, true);
    }

    /** {@code valkyrienSkies.shipyardBorderLight} (default true). @since 0.1.36 */
    public static boolean shipyardBorderLight() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_shipyard_chunks")) return false;
        return ConfigUtil.getOr(SHIPYARD_BORDER_LIGHT, true);
    }

    /** {@code valkyrienSkies.shipyardChunksWithoutHalo} (default true; only with shipyardChunksGenerateAlone). @since 0.1.32 */
    public static boolean shipyardChunksWithoutHalo() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_shipyard_chunks")) return false;
        return ConfigUtil.getOr(SHIPYARD_CHUNKS_WITHOUT_HALO, true);
    }

    /** {@code genesis.preciseSkyClock} (default true). @since 0.1.36 */
    public static boolean genesisPreciseSkyClock() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_clock")) return false;
        return ConfigUtil.getOr(GENESIS_PRECISE_SKY_CLOCK, true);
    }

    /** {@code genesis.cacheNearestStar} (default true): Genesis' nearest star kept per planet and tick ({@code compat.genesis.NearestStarCache}). @since 0.1.73 */
    public static boolean genesisNearestStarCache() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_clock")) return false;
        return ConfigUtil.getOr(GENESIS_NEAREST_STAR_CACHE, true);
    }

    /** {@code create.flywheelsStoreEnergy} (default true). @since 0.1.36 */
    public static boolean createFlywheelsStoreEnergy() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_flywheels")) return false;
        return ConfigUtil.getOr(CREATE_FLYWHEELS_STORE_ENERGY, true);
    }

    /** {@code create.flywheelStoredEnergy} (SU seconds at 256 RPM, default 8192; 0.1.36's {@code flywheelEnergy}). @since 0.1.37 */
    public static double createFlywheelEnergy() {
        return ConfigUtil.getOr(CREATE_FLYWHEEL_ENERGY, 8192.0);
    }

    /** {@code create.flywheelTorque} (SU per RPM, default 64). @since 0.1.36 */
    public static double createFlywheelTorque() {
        return ConfigUtil.getOr(CREATE_FLYWHEEL_TORQUE, 64.0);
    }

    /** {@code create.flywheelFarSideFollowsWheel} (default true). @since 0.1.39 */
    public static boolean createFlywheelFarSideFollowsWheel() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_flywheels")) return false;
        return ConfigUtil.getOr(CREATE_FLYWHEEL_FAR_SIDE_FOLLOWS_WHEEL, true);
    }

    /** {@code create.flywheelSpinUpOverstresses} (default true). @since 0.1.38 */
    public static boolean createFlywheelSpinUpOverstresses() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_flywheels")) return false;
        return ConfigUtil.getOr(CREATE_FLYWHEEL_SPIN_UP_OVERSTRESSES, true);
    }

    /** {@code create.flywheelReversal} (default true). @since 0.1.43 */
    public static boolean createFlywheelReversal() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_flywheels")) return false;
        return ConfigUtil.getOr(CREATE_FLYWHEEL_REVERSAL, true);
    }

    /** {@code create.flywheelsExchangeMomentum} (default true). @since 0.1.43 */
    public static boolean createFlywheelsExchangeMomentum() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_flywheels")) return false;
        return ConfigUtil.getOr(CREATE_FLYWHEELS_EXCHANGE_MOMENTUM, true);
    }

    /** {@code create.propagationGuard} (default true). @since 0.1.42 */
    public static boolean createPropagationGuard() {
        if (!net.camacraft.camafy.patch.Patches.isOn("create_flywheels")) return false;
        return ConfigUtil.getOr(CREATE_PROPAGATION_GUARD, true);
    }

    /** {@code create.flywheelLagSeconds} (default 1). @since 0.1.38 */
    public static double createFlywheelLagSeconds() {
        return ConfigUtil.getOr(CREATE_FLYWHEEL_LAG_SECONDS, 1.0);
    }

    /** {@code create.flywheelCoastSeconds} (default 120). @since 0.1.36 */
    public static double createFlywheelCoastSeconds() {
        return ConfigUtil.getOr(CREATE_FLYWHEEL_COAST_SECONDS, 120.0);
    }

    /** {@code genesis.timeCommandShowsTimeOfDay} (default true). @since 0.1.36 */
    public static boolean genesisTimeCommandShowsTimeOfDay() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_clock")) return false;
        return ConfigUtil.getOr(GENESIS_TIME_COMMAND_SHOWS_TIME_OF_DAY, true);
    }

    /** {@code genesis.localTimeOnPlanets} (default true). @since 0.1.47 */
    public static boolean genesisLocalTimeOnPlanets() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_clock")) return false;
        return ConfigUtil.getOr(GENESIS_LOCAL_TIME_ON_PLANETS, true);
    }

    /** {@code genesis.entryMatchesTheView} (default true). @since 0.1.78 */
    public static boolean genesisEntryMatchesTheView() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_travel")) return false;
        return ConfigUtil.getOr(GENESIS_ENTRY_MATCHES_THE_VIEW, true);
    }

    /** {@code genesis.groundFaceAgrees} (default true). @since 0.1.78 */
    public static boolean genesisGroundFaceAgrees() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_ground_face")) return false;
        return ConfigUtil.getOr(GENESIS_GROUND_FACE_AGREES, true);
    }

    /** {@code genesis.travelKeepsMotion} (default true). @since 0.1.50 */
    public static boolean genesisTravelKeepsMotion() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_travel")) return false;
        return ConfigUtil.getOr(GENESIS_TRAVEL_KEEPS_MOTION, true);
    }

    /** {@code genesis.travelCarriesPhysgunHolds} (default true). @since 0.1.64 */
    public static boolean genesisTravelCarriesPhysgunHolds() {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_travel")) return false;
        return ConfigUtil.getOr(GENESIS_TRAVEL_CARRIES_PHYSGUN_HOLDS, true);
    }

    /** {@code genesis.runtimePlanetSpacing} (default 24,000). @since 0.1.50 */
    public static double genesisRuntimePlanetSpacing() {
        return ConfigUtil.getOr(GENESIS_RUNTIME_PLANET_SPACING, 24000.0);
    }

    /** {@code genesis.starHeat} (default true). @since 0.1.50 */
    public static boolean genesisStarHeat() {
        if (!net.camacraft.camafy.patch.Patches.isOn("star_heat")) return false;
        return ConfigUtil.getOr(GENESIS_STAR_HEAT, true);
    }

    /** {@code genesis.runtimeWorldPlanets} (default empty since 0.1.50; kind:overworld before). @since 0.1.46 */
    public static List<? extends String> genesisRuntimeWorldPlanets() {
        return ConfigUtil.getOr(GENESIS_RUNTIME_WORLD_PLANETS, List.of());
    }

    /** {@code worlds.multiworldListPerSave} (default true). @since 0.1.50 */
    public static boolean multiworldListPerSave() {
        if (!net.camacraft.camafy.patch.Patches.isOn("multiworld_list_per_save")) return false;
        return ConfigUtil.getOr(MULTIWORLD_LIST_PER_SAVE, true);
    }

    /** {@code worlds.fantasyWorldsKeepTheirData} (default true). @since 0.1.50 */
    public static boolean fantasyWorldsKeepTheirData() {
        if (!net.camacraft.camafy.patch.Patches.isOn("fantasy_worlds")) return false;
        return ConfigUtil.getOr(FANTASY_WORLDS_KEEP_THEIR_DATA, true);
    }

    /** {@code worlds.closedDimensions} (default empty). @since 0.1.50 */
    public static List<? extends String> closedDimensions() {
        return ConfigUtil.getOr(CLOSED_DIMENSIONS, List.of());
    }

    /** {@code patches.disablePatches} as the file says now (the run keeps what it read at startup). @since 0.1.110 */
    public static boolean patchesFileDisables() {
        return ConfigUtil.getOr(DISABLE_PATCHES, true);
    }

    /** {@code patches.enabledPatches} as the file says now. @since 0.1.110 */
    public static List<? extends String> patchesFileEnabled() {
        return ConfigUtil.getOr(ENABLED_PATCHES, List.of());
    }

    /** {@code patches.disabledPatches} as the file says now. @since 0.1.110 */
    public static List<? extends String> patchesFileDisabled() {
        return ConfigUtil.getOr(DISABLED_PATCHES, List.of());
    }

    /** {@code worlds.redirectedDimensions} (default: {@link #DEFAULT_REDIRECTS}). @since 0.1.50 */
    public static List<? extends String> redirectedDimensions() {
        List<? extends String> list = ConfigUtil.getOr(REDIRECTED_DIMENSIONS, DEFAULT_REDIRECTS);
        // 0.1.110: the default list is the ad_astra_genesis patch; a list the pack maker wrote is theirs
        if (!net.camacraft.camafy.patch.Patches.isOn("ad_astra_genesis") && List.copyOf(list).equals(List.copyOf(DEFAULT_REDIRECTS))) return List.of();
        return list;
    }

    /** {@code genesis.rocketsReachGenesisBodies} (default true). @since 0.1.106 */
    public static boolean genesisRocketsReachBodies() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ad_astra_genesis")) return false;
        return ConfigUtil.getOr(GENESIS_ROCKETS_REACH_BODIES, true);
    }

    /** {@code genesis.rocketTiers} ('body=tier'). @since 0.1.106 */
    public static List<? extends String> genesisRocketTiers() {
        return ConfigUtil.getOr(GENESIS_ROCKET_TIERS, List.of());
    }

    /** {@code genesis.entitiesLandOnBodies} (default true). @since 0.1.50 */
    public static boolean genesisEntitiesLandOnBodies() {
        if (!net.camacraft.camafy.patch.Patches.isOn("body_landing")) return false;
        return ConfigUtil.getOr(GENESIS_ENTITIES_LAND_ON_BODIES, true);
    }

    /** Sets and saves {@code worlds.closedDimensions} (the /dimensions command). @since 0.1.50 */
    public static void setClosedDimensions(List<String> entries) {
        CLOSED_DIMENSIONS.set(entries);
        CLOSED_DIMENSIONS.save();
    }

    /** {@code worlds.fantasyWorldsTick} (default true). @since 0.1.46 */
    public static boolean fantasyWorldsTick() {
        if (!net.camacraft.camafy.patch.Patches.isOn("fantasy_worlds")) return false;
        return ConfigUtil.getOr(FANTASY_WORLDS_TICK, true);
    }

    /** {@code worlds.fantasyWorldEvents} (default true). @since 0.1.46 */
    public static boolean fantasyWorldEvents() {
        if (!net.camacraft.camafy.patch.Patches.isOn("fantasy_worlds")) return false;
        return ConfigUtil.getOr(FANTASY_WORLD_EVENTS, true);
    }

    /** {@code c2me.storageThreadsAlwaysWake} (default true). @since 0.1.32 */
    public static boolean c2meStorageThreadsAlwaysWake() {
        if (!net.camacraft.camafy.patch.Patches.isOn("c2me_storage_wake")) return false;
        return ConfigUtil.getOr(C2ME_STORAGE_THREADS_ALWAYS_WAKE, true);
    }

    /** {@code valkyrienSkies.shipyardReadsDontLoad} (default true). @since 0.1.29 */
    public static boolean shipyardReadsDontLoad() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_shipyard_chunks")) return false;
        return ConfigUtil.getOr(SHIPYARD_READS_DONT_LOAD, true);
    }

    /** {@code valkyrienSkies.weightlessLightBlocks} (default true). @since 0.1.26 */
    public static boolean weightlessLightBlocks() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(WEIGHTLESS_LIGHT_BLOCKS, true);
    }

    /** {@code valkyrienSkies.shipsSmotherFire} (default true). @since 0.1.28 */
    public static boolean shipsSmotherFire() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_fire")) return false;
        return ConfigUtil.getOr(SHIPS_SMOTHER_FIRE, true);
    }

    /** {@code weather.cloudShadeSyncRange} in blocks (default 2304; {@code cloudSyncRange}, 1024, until 0.1.39). @since 0.1.36 */
    public static int weatherCloudSyncRange() {
        return ConfigUtil.getOr(WEATHER_CLOUD_SYNC_RANGE, 2304);
    }

    /** {@code weather.forcedPrecipitationFollowsTheSnowLine} (default true). @since 0.1.64 */
    public static boolean weatherSnowLines() {
        return ConfigUtil.getOr(WEATHER_SNOW_LINES, true);
    }

    /** {@code weather.naturalDimensionsOnly} (default true). @since 0.1.115 */
    public static boolean weatherNaturalDimensionsOnly() {
        return ConfigUtil.getOr(WEATHER_NATURAL_DIMENSIONS_ONLY, true);
    }

    /** {@code weather.alsoIn} (default empty). @since 0.1.115 */
    public static List<? extends String> weatherAlsoIn() {
        return ConfigUtil.getOr(WEATHER_ALSO_IN, List.of());
    }

    /** {@code weather.neverIn} (default empty). @since 0.1.115 */
    public static List<? extends String> weatherNeverIn() {
        return ConfigUtil.getOr(WEATHER_NEVER_IN, List.of());
    }

    /** {@code liquids.coatings} (default true). @since 0.1.33 */
    public static boolean liquidCoatings() {
        if (!net.camacraft.camafy.patch.Patches.isOn("liquid_coatings")) return false;
        return ConfigUtil.getOr(LIQUID_COATINGS, true);
    }

    /** {@code valkyrienSkies.loadingShipsHoldOnlyAtTheirBlocks} (default true). @since 0.1.36 */
    public static boolean loadingShipsHoldOnlyAtTheirBlocks() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_carry")) return false;
        return ConfigUtil.getOr(LOADING_SHIPS_HOLD_ONLY_AT_THEIR_BLOCKS, true);
    }

    /** {@code valkyrienSkies.shipCarryFollowsTheDeck} (default true). @since 0.1.36 */
    public static boolean shipCarryFollowsTheDeck() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_carry")) return false;
        return ConfigUtil.getOr(SHIP_CARRY_FOLLOWS_THE_DECK, true);
    }

    /** {@code valkyrienSkies.shipCarryKeepsTheSpin} (default true). @since 0.1.43 */
    public static boolean shipCarryKeepsTheSpin() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_carry")) return false;
        return ConfigUtil.getOr(SHIP_CARRY_KEEPS_THE_SPIN, true);
    }

    /** {@code valkyrienSkies.shipCarrySpinTicks} (default 25; 0: until the body lands). @since 0.1.43 */
    public static int shipCarrySpinTicks() {
        return ConfigUtil.getOr(SHIP_CARRY_SPIN_TICKS, 25);
    }

    /** {@code valkyrienSkies.decksDontMakeMobsJump} (default true). @since 0.1.43 */
    public static boolean decksDontMakeMobsJump() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_carry")) return false;
        return ConfigUtil.getOr(DECKS_DONT_MAKE_MOBS_JUMP, true);
    }

    /** {@code valkyrienSkies.shipTerrainMovesSaved} (default true; {@code -Dcamafy.shipTerrainMovesSaved=false}). @since 0.1.46 */
    public static boolean shipTerrainMovesSaved() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_dimension_moves")) return false;
        String forced = System.getProperty("camafy.shipTerrainMovesSaved");
        if (forced != null) return Boolean.parseBoolean(forced);
        return ConfigUtil.getOr(SHIP_TERRAIN_MOVES_SAVED, true);
    }

    /** {@code valkyrienSkies.runtimeDimensions} (default true). @since 0.1.45 */
    public static boolean runtimeDimensions() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_dimension_moves")) return false;
        return ConfigUtil.getOr(RUNTIME_DIMENSIONS, true);
    }

    /** {@code valkyrienSkies.carriedStepsTurnWithTheDeck} (default true). @since 0.1.43 */
    public static boolean carriedStepsTurnWithTheDeck() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_carry")) return false;
        return ConfigUtil.getOr(CARRIED_STEPS_TURN_WITH_THE_DECK, true);
    }

    /** {@code valkyrienSkies.jukeboxesFollowShips} (default true). @since 0.1.36 */
    public static boolean jukeboxesFollowShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_jukebox")) return false;
        return ConfigUtil.getOr(JUKEBOXES_FOLLOW_SHIPS, true);
    }

    /** {@code valkyrienSkies.wakeUnfrozenShips} (default true). @since 0.1.36 */
    public static boolean wakeUnfrozenShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(WAKE_UNFROZEN_SHIPS, true);
    }

    /** {@code valkyrienSkies.unfrozenShipsStartAtRest} (default true). @since 0.1.63 */
    public static boolean unfrozenShipsStartAtRest() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(UNFROZEN_SHIPS_START_AT_REST, true);
    }

    /** {@code valkyrienSkies.wallContactFinishesTheMove} (default true). @since 0.1.69 */
    public static boolean wallContactFinishesTheMove() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_carry")) return false;
        return ConfigUtil.getOr(WALL_CONTACT_FINISHES_THE_MOVE, true);
    }

    /** {@code valkyrienSkies.shipPaths} (default true). @since 0.1.82 */
    public static boolean shipPaths() {
        return ConfigUtil.getOr(SHIP_PATHS, true);
    }

    /** {@code valkyrienSkies.shipsDriftInCurrents} (default true). @since 0.1.36 */
    public static boolean shipsDriftInCurrents() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_currents")) return false;
        return ConfigUtil.getOr(SHIPS_DRIFT_IN_CURRENTS, true);
    }

    /** {@code valkyrienSkies.currentDrag} (default 1500). @since 0.1.36 */
    public static double currentDrag() {
        return ConfigUtil.getOr(CURRENT_DRAG, 1500.0);
    }

    /** {@code valkyrienSkies.currentSpeed} (default 1). @since 0.1.36 */
    public static double currentSpeed() {
        return ConfigUtil.getOr(CURRENT_SPEED, 1.0);
    }

    /** {@code valkyrienSkies.vmodPastesAllLetGo} (default true). @since 0.1.36 */
    public static boolean vmodPastesAllLetGo() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vmod_fixes")) return false;
        return ConfigUtil.getOr(VMOD_PASTES_ALL_LET_GO, true);
    }

    /** {@code valkyrienSkies.shipChunksStayInTheirDimension} (default true). @since 0.1.37 */
    public static boolean shipChunksStayInTheirDimension() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_dimension_moves")) return false;
        return ConfigUtil.getOr(SHIP_CHUNKS_STAY_IN_THEIR_DIMENSION, true);
    }

    /** {@code valkyrienSkies.resentShipsReplaceLoadedOnes} (default true). @since 0.1.37 */
    public static boolean resentShipsReplaceLoadedOnes() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_client_ships")) return false;
        return ConfigUtil.getOr(RESENT_SHIPS_REPLACE_LOADED_ONES, true);
    }

    /** {@code valkyrienSkies.respawnedPlayersKeepTheirShips} (default true). @since 0.1.38 */
    public static boolean respawnedPlayersKeepTheirShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(RESPAWNED_PLAYERS_KEEP_THEIR_SHIPS, true);
    }

    /** {@code valkyrienSkies.shipsIgnoreSpectators} (default true). @since 0.1.37 */
    public static boolean shipsIgnoreSpectators() {
        if (!net.camacraft.camafy.patch.Patches.isOn("vs_ship_physics")) return false;
        return ConfigUtil.getOr(SHIPS_IGNORE_SPECTATORS, true);
    }

    /** {@code valkyrienSkies.shipsCatchFire} (default true). @since 0.1.28 */
    public static boolean shipsCatchFire() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_fire")) return false;
        return ConfigUtil.getOr(SHIPS_CATCH_FIRE, true);
    }

    /** {@code valkyrienSkies.fireSpreadsAcrossShips} (default true). @since 0.1.36 */
    public static boolean fireSpreadsAcrossShips() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ship_fire")) return false;
        return ConfigUtil.getOr(FIRE_SPREADS_ACROSS_SHIPS, true);
    }

    /** {@code valkyrienSkies.redstoneBridgeHysteresis} (default 0.2 blocks). @since 0.1.20 */
    public static double redstoneBridgeHysteresis() {
        return ConfigUtil.getOr(REDSTONE_BRIDGE_HYSTERESIS, 0.2);
    }

    /** {@code thirst.handDrinking} (default true). @since 0.1.21 */
    public static boolean handDrinking() {
        return ConfigUtil.getOr(HAND_DRINKING, true);
    }

    /** {@code thirst.handDrinkingWithoutThirst} (default false). @since 0.1.21 */
    public static boolean handDrinkingWithoutThirst() {
        return ConfigUtil.getOr(HAND_DRINKING_WITHOUT_THIRST, false);
    }

    /** {@code thirst.handDrinkingFollowsThirst} (default true): with Thirst Was Taken, its {@code canDrinkByHand} gates drinking by hand. @since 0.1.42 */
    public static boolean handDrinkingFollowsThirst() {
        return ConfigUtil.getOr(HAND_DRINKING_FOLLOWS_THIRST, true);
    }

    /** {@code thirst.handDrinkingCooldownTicks} (default 16). @since 0.1.21 */
    public static int handDrinkingCooldownTicks() {
        return ConfigUtil.getOr(HAND_DRINKING_COOLDOWN, 16);
    }

    /** {@code liquids.fluidLogging} (default true). @since 0.1.22 */
    public static boolean fluidLogging() {
        return ConfigUtil.getOr(FLUID_LOGGING, true);
    }

    /** Whether ships follow Ad Astra's gravity ({@code valkyrienSkies.adAstraShipGravity}, default true). */
    public static boolean adAstraShipGravity() {
        if (!net.camacraft.camafy.patch.Patches.isOn("ad_astra_ship_gravity")) return false;
        return ConfigUtil.getOr(AD_ASTRA_SHIP_GRAVITY, true);
    }

    /** {@code air.airlessPlaces} (default true). @since 0.1.37 */
    public static boolean airlessPlaces() {
        return ConfigUtil.getOr(AIRLESS_PLACES, true);
    }

    /** {@code air.airlessDimensions}; the same list object until the config changes. @since 0.1.37 */
    public static List<? extends String> airlessDimensions() {
        return SPEC.isLoaded() ? AIRLESS_DIMENSIONS.get() : DEFAULT_AIRLESS_DIMENSIONS;
    }

    /** {@code commands.summonMultiples} (default true). @since 0.1.53 */
    public static boolean summonMultiples() {
        if (!net.camacraft.camafy.patch.Patches.isOn("summon_multiples")) return false;
        return ConfigUtil.getOr(SUMMON_MULTIPLES, true);
    }

    /** {@code commands.summonLimit} (default 1000): the most entities one {@code /summon} may make. @since 0.1.53 */
    public static int summonLimit() {
        return ConfigUtil.getOr(SUMMON_LIMIT, 1000);
    }

    /** {@code commands.tickCommand} (default true); {@code -Dcamafy.tickCommand=false} forces it off for a run. @since 0.1.57 */
    public static boolean tickCommand() {
        return ConfigUtil.getOr(TICK_COMMAND, true) && !"false".equals(System.getProperty("camafy.tickCommand"));
    }

    private static final List<String> DEFAULT_AIRLESS_DIMENSIONS = List.of("ad_astra:moon", "ad_astra:mercury");
}
