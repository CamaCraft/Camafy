package net.camacraft.camafy.patch;

import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.LoadingModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Camafy's patches: every repair or tweak of another mod or of the game, and every gameplay or visual feature of
 * Camafy's own, under one master switch ({@code [patches]} in {@code camafy-common.toml}, 0.1.110). The library
 * (the APIs other mods call: weather, liquids, fluid-logging, {@code /tick}, dynamic lights, match policies, physics
 * claims, gravity, NPC looks, screens, storage, the economy hook, permissions, announcements) is not a patch: it does
 * nothing until a mod or a pack maker uses it.
 *
 * <p>Off by default: {@code disablePatches = true} leaves every patch out, so adding Camafy to a pack changes nothing
 * that a mod built on it doesn't ask for. {@code disablePatches = false} turns them all on; {@code enabledPatches}
 * names patches that are on while the rest are off, {@code disabledPatches} patches that stay off while the rest are
 * on. A patch a loaded mod relies on ({@link Patch#neededBy}) is on whatever the master switch says, unless
 * {@code disabledPatches} names it. Every patch's own older switch ({@code -Dcamafy.<name>=false}, its key in
 * camafy-common.toml or camafy-client.toml) still turns it off on top.
 *
 * <p>Read once per start, straight from the file, before Mixin applies anything ({@code CamafyMixinPlugin} leaves out
 * the mixins of a patch that is off); a change takes a restart. A missing file or section means the defaults. For a
 * test run, {@code -Dcamafy.disablePatches=true|false} overrides the master switch and {@code -Dcamafy.enabledPatches}
 * / {@code -Dcamafy.disabledPatches} (comma lists) add to the lists. Pure Java and FML's loading classes only: nothing
 * of Minecraft is loaded from here.
 */
public final class Patches {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    /** The package every mixin name in {@link Patch#mixins} is relative to. */
    public static final String MIXIN_PACKAGE = "net.camacraft.camafy.mixin.";
    public static final String FILE = "camafy-common.toml";

    /**
     * One patch. {@code targets} are the mod ids it acts on ({@code minecraft} for the game itself, {@code forge}):
     * without any of them installed it has nothing to do. {@code mixins} are the mixins it consists of, relative to
     * {@link #MIXIN_PACKAGE} (a name ending in a dot is a whole package); a mixin listed under several patches applies
     * when any of them is on. {@code switches} are its older {@code -D} switches, shown by {@code /camafy patches} when
     * one is set to false. {@code neededBy} are the mods that rely on it: with one of them loaded the patch is on.
     */
    public record Patch(String id, String description, List<String> targets, List<String> mixins, List<String> switches,
                        List<String> neededBy) {
        public boolean coversMixin(String relativeName) {
            for (String m : mixins) {
                if (m.endsWith(".") ? relativeName.startsWith(m) : relativeName.equals(m)) return true;
            }
            return false;
        }
    }

    /** Whether a patch is on and why. */
    public record Decision(boolean on, String reason) {}

    private static final List<Patch> ALL = List.of(
            // ---- Valkyrien Skies ----
            p("ship_redstone", "Redstone signals cross between Valkyrien Skies ships and the world (blocks Locks Reforged has locked still ignore redstone).",
                    "valkyrienskies", "redstone.LevelShipRedstoneMixin", "camafy.locksRedstone", ""),
            p("ship_fire", "Ships smother the fire under them, catch fire, and fire spreads between ships and the world.",
                    "valkyrienskies", "vs.FireBlockShipSpreadMixin", "", ""),
            p("ship_jukebox", "A jukebox assembled into a ship while it plays goes on playing there.",
                    "valkyrienskies", "vs.JukeboxBlockEntityShipMixin", "", ""),
            p("ship_currents", "Ships drift with the current of the water they float in.",
                    "valkyrienskies", "", "", ""),
            p("ship_shadows", "Ships cast shadows on the world, and entities on a deck cast theirs on it.",
                    "valkyrienskies", "client.ClientLevelShipShadowMixin client.EntityShadowOnShipMixin", "", ""),
            p("vs_terrain_scan", "Valkyrien Skies' terrain feed looks only at the chunks with a ticket of their own each tick, the only ones it takes, instead of at every chunk the world holds (its cost grew with every chunk a pre-generator kept in hand).",
                    "valkyrienskies", "vs.ChunkMapVsTerrainScanMixin vs.ServerLevelVsTerrainScanArmMixin vs.ServerLevelVsTerrainScanDisarmMixin", "camafy.vsTerrainScanTrace", ""),
            p("vs_shipyard_chunks", "Shipyard chunks: reads that don't load them, generated alone without a halo of chunk holders (no freeze for every new ship), relit at chunk borders.",
                    "valkyrienskies", "vs.ChunkMapShipyardGenMixin vs.ChunkStatusShipyardGenMixin vs.DistanceManagerShipyardHaloMixin "
                            + "vs.DistanceManagerTicketTrackerMixin vs.ServerChunkCacheShipyardMixin vs.VsShipCheckCallbackMixin", "camafy.shipyardGenTrace", ""),
            p("vs_ship_carry", "Bodies on a deck: carried with its turn and spin, let go of once they leave it, steps turn with it, mobs don't hop on it, moves against a hull finish.",
                    "valkyrienskies", "vs.EntityDraggerCarryMixin vs.EntityShipStandMixin vs.EntityShipStandWallMixin vs.EntityWallContactMoveTailMixin "
                            + "vs.MoveControlShipJumpMixin vs.EntityShipCollisionUtilsHoldMixin", "camafy.wallContactFinishesTheMove", ""),
            p("vs_dimension_moves", "Ships changing dimension keep their blocks and heightmaps, ship chunks stay in their own world, and worlds made while the server runs get ships.",
                    "valkyrienskies", "vs.ClearedChunkHeightmapsMixin vs.ShipTerrainMoveSavedMixin vs.ServerShipWorldDimensionsMixin vs.ChunkMapShipWatchersMixin", "", ""),
            p("antixray_ship_moves", "AntiXray's chunk hooks are told which chunk Valkyrien Skies is emptying when a ship changes dimension (they read it from a thread-local only a chunk's constructor sets, and the server stopped with a NullPointerException as a ship flew into space).",
                    "antixray valkyrienskies", "vs.ClearedChunkAntiXrayMixin", "camafy.antiXrayShipMoves", ""),
            p("vs_ship_physics", "Ship physics: the contact governor, scaled ships' drag, unfrozen ships woken and at rest, moving pistons and light blocks pass through, spectators and respawns.",
                    "valkyrienskies", "vs.BlockStateInfoWeightlessMixin", "", ""),
            p("vs_hanging_entities", "Item frames, paintings and other hanging things stay on a turning ship: their overlap with the ones beside them is judged on the ship, not on the turned box in the world.",
                    "valkyrienskies", "vs.HangingEntityShipyardMixin vs.ItemFrameShipyardMixin", "", ""),
            p("vs_client_ships", "Client ships: a resent ship replaces the loaded one, an unloading ship keeps the world's chunks, faster chunk lookups, upright GUI portraits, the world's biome on ships.",
                    "valkyrienskies", "vs.ShipCreatePacketReplaceMixin vs.ShipUnloadKeepChunksMixin client.vs.ClientChunkCacheShipChunksMixin "
                            + "client.EntityRenderDispatcherMixin client.vs.BlockEntityVisualRenderOriginMixin", "camafy.blockEntityVisualRenderOrigin", ""),
            p("ship_sky_light", "A Valkyrien Skies ship is lit by the sky only as much as the world round it is: a ship taken into a cave or under the ground goes dark (its blocks live in the shipyard under an open sky, so it was drawn at full daylight anywhere), one half out of a cave mouth between; its torches and the night as before.",
                    "valkyrienskies", "client.LightTextureShipSkyMixin client.BlockEntityRenderShipSkyMixin client.LevelRendererEntityShipSkyMixin", "camafy.shipSkyLight", ""),
            p("vs_instanced_ships", "Ships of one design drawn as instances of one model while they are unchanged (Embeddium and Flywheel).",
                    "valkyrienskies", "client.vs.ClientLevelInstancedShipsMixin vs.SodiumCompatInstancedShipsMixin", "", ""),
            p("clockwork_fixes", "Clockwork: its empty balloon and wander controllers come off scaled ships, and its F3 debug lines leave the depth test on.",
                    "vs_clockwork", "vs.ClockworkDebugDepthMixin", "", ""),
            p("vmod_fixes", "VMod: a second paste within ten ticks lets every pasted ship go, and the schematic preview draws its blocks' textures.",
                    "the_vmod", "vmod.", "", "valkyriengarages gamestart"),
            p("ad_astra_ship_gravity", "Ad Astra's planets' gravity applies to Valkyrien Skies ships.",
                    "ad_astra", "", "", ""),
            // ---- VS Genesis ----
            p("genesis_clock", "VS Genesis: orbits and spins turned in double precision, nearest-star searches cached, /time shows the time of day, each planet its own time.",
                    "genesis", "genesis.GenesisOrbitPrecisionMixin genesis.CelestialNearestStarCacheMixin genesis.TimeCommandTimeOfDayMixin genesis.TimeCommandLocalTimeMixin",
                    "camafy.genesisNearestStarCache", "spaceevents"),
            p("genesis_ground_face", "VS Genesis: a ship leaving a planet comes out over the face its world lies on, and the planet below shows that face.",
                    "genesis", "genesis.GenesisExitFaceMixin client.genesis.PlanetBelowFaceMixin", "camafy.genesisGroundFace", "spaceevents"),
            p("genesis_travel", "VS Genesis: travel keeps ships' and bodies' motion, spin and physgun holds, scales carried bodies' offsets, and ships enter where the body looks as it will.",
                    "genesis", "genesis.GenesisEntryWindowMixin genesis.GenesisEntityCollectMixin genesis.GenesisShipSpinMixin", "", ""),
            p("star_heat", "VS Genesis: stars heat what comes near them (burning, melting blocks) unless it wears a space suit.",
                    "genesis", "", "", ""),
            p("body_landing", "VS Genesis: entities that fall onto a body in space land on its world.",
                    "genesis", "", "", ""),
            p("ad_astra_genesis", "Ad Astra's rockets reach VS Genesis' bodies, and its orbits and planets lead into Genesis' worlds (the default worlds.redirectedDimensions).",
                    "ad_astra genesis", "", "", ""),
            p("genesis_willow_planks", "VS Genesis' Withering Willow planks get a texture, so other mods' blocks of that wood (Every Compat, Supplementaries) have one.",
                    "genesis", "", "camafy.genesisWillowPlanks", ""),
            // ---- seasons and Distant Horizons ----
            p("serene_seasons_clock", "Serene Seasons counted and driven by Camafy's one season clock (right under VS Genesis' sky clock), its weather timers left to the local weather.",
                    "sereneseasons", "sereneseasons. client.sereneseasons.", "camafy.driveSereneSeasons camafy.sereneSeasonsClientDrive", "moreweathers"),
            p("serene_seasons_color_cache", "Serene Seasons' grass and foliage colours cached per biome, colour and season.",
                    "sereneseasons", "", "", ""),
            p("dh_season_colors", "Distant Horizons' LODs take Serene Seasons' colours.",
                    "distanthorizons sereneseasons", "", "", ""),
            p("dh_lod_block_colors", "Distant Horizons' LODs take the game's block colours (other mods' block tints).",
                    "distanthorizons", "client.distanthorizons.DhTintFastPathMixin", "camafy.dhLodsTakeBlockColors", ""),
            p("dh_lod_near_clip", "Distant Horizons' LODs start where it fades the terrain into them, and hide while the camera is in a liquid.",
                    "distanthorizons", "client.distanthorizons.DhTerrainNearClipMixin", "camafy.dhLodsStartAtVanillaFade camafy.dhLodsHiddenInFluids", ""),
            p("dh_lods_follow_changes", "Distant Horizons' LODs take the blocks that change in a loaded chunk (flowing water, a waterfall, growing crops), not only the chunk as it arrived.",
                    "distanthorizons", "client.ClientLevelDhLodMixin", "camafy.dhLodsFollowChanges", ""),
            p("dh_liquid_colors", "Distant Horizons' LODs show other mods' liquids in their own colour, not their texture's grey (through DH's colour override API).",
                    "distanthorizons", "", "", ""),
            p("chunksfadein_dh", "Chunks Fade In 3.0.25's Distant Horizons support repaired for DH 3.3 (as shipped it crashes there at startup).",
                    "chunksfadein", "client.chunksfadein. client.distanthorizons.DhMetaRendererFrameProgramMixin",
                    "camafy.chunksFadeInDhStandDown camafy.chunksFadeInDhRepair camafy.chunksFadeInLodUniformsOnDhProgramOnly", ""),
            p("zpl_server_ponder", "Zero Point Labs 1.5.0's Ponder mixin is left out on a dedicated server, where it names a client-only class and stopped every Clockwork heat node's tick (gas thrusters, ducts).",
                    "zpl", "", "", ""),
            // ---- weather compat ----
            p("particle_rain_local_weather", "Particle Rain and Pretty Rain show rain or snow by the local weather, not the biome.",
                    "particlerain", "client.weather.ParticleRainPrecipitationMixin client.weather.PrettyRainPrecipitationMixin",
                    "camafy.particleRainFollowsLocalWeather", "moreweathers"),
            p("particle_rain_sprites", "Particle Rain 4.0's heavy rain and snow sprites start transparent instead of with leftover memory.",
                    "particlerain", "client.particlerain.", "camafy.particleRainSpriteMemory", ""),
            p("particle_rain_weather_pass", "Particle Rain 4.0.4's cancel of the whole weather pass is taken out: the local weather's sheets and the dimensions' weather renderers still draw, vanilla's rain and snow stay off.",
                    "particlerain", "", "camafy.particleRainWeatherPass", "moreweathers"),
            p("thirst_local_rain", "Thirst Was Taken's rain drinking follows the local weather.",
                    "thirst", "thirst.PlayerThirstRainMixin", "", "moreweathers"),
            p("carry_on_third_person", "Carry On 2.1 with Gravity Unbound: a carried mob is drawn in the carrier's arms in third person (Carry On zeroes its copy's old position and Gravity Unbound's ship-ride shift then moved it by minus its own place, far above and behind the camera).",
                    "carryon gravityunbound", "client.carryon.CarryRenderHelperSettleMixin", "camafy.carryOnThirdPerson", ""),
            p("thirst_carry_on", "Thirst Was Taken: a player carrying a block or a mob with Carry On doesn't drink water by hand (both arms are full).",
                    "thirst", "thirst.DrinkByHandMessageCarryMixin thirst.DrinkByHandClientCarryMixin", "camafy.thirstCarryOn", ""),
            // ---- other mods ----
            p("cataclysm_dart_traps", "L_Ender's Cataclysm's poison dart traps hold fire in a chunk whose blocks tick but whose entities don't (the ring beyond the simulation distance, the spawn chunks' edge): a dart shot there never flew, landed or despawned, and they piled up by the thousand.",
                    "cataclysm", "cataclysm.", "camafy.cataclysmDartTraps", ""),
            p("throwing_disc_materials", "Lloyd's Throwing Disc: a disc the pack makes in another material (its startup script calls ThrowingDiscs.define) hits, enchants and repairs as that material; the speed, bounces and flight stay those of the disc tier it is made on.",
                    "throwing_disc", "throwingdisc.", "camafy.throwingDiscMaterials", ""),
            p("aether_dead_revival", "The Aether: a dead player stays dead; the health it saved at logout is not put back on them (a player killed in their first ticks after a login, or saved dead, was brought back on a death screen whose Respawn did nothing).",
                    "aether", "aether.", "camafy.aetherDeadStayDead", ""),
            p("jade_locked_storage", "Jade: a container Locks Reforged keeps locked shows nothing of what it holds (Jade says the inventory is locked) until it is opened; held on the server.",
                    "jade locks", "jade.", "camafy.jadeLockedStorage", ""),
            p("smooth_movement_tick_rate", "Smooth Movement judges the server's lag against the rate /tick set, and stands down while the game is frozen, stepped or sprinting (it took every tick over 50 ms for lag, so a world slowed with /tick rate kept its mobs at up to twice the pace of the rest).",
                    "smoothmovement", "smoothmovement.", "camafy.smoothMovementTickRate", ""),
            p("smooth_movement_item_gravity", "Smooth Movement: a dropped item under a turned gravity (a gravity core, plating) takes the velocity the server sends in its own frame on the client; Smooth Movement's item smoothing wrote it in world axes and the item shot off sideways.",
                    "smoothmovement gravityunbound", "client.smoothmovement.", "camafy.smoothMovementItemGravity", ""),
            p("stream_splashes", "Streams Reflowing's splash particles end when they fall into a solid block (no black squares in riverbeds; 2.14 by its particle class, 2.17 by its particle type).",
                    "streamsreflowing", "client.streamsreflowing.", "", ""),
            p("jei_delete_click", "JEI 15: a click with an item on the cursor deletes it in cheat mode instead of giving another.",
                    "jei", "client.jei.", "camafy.jeiDeleteClick", ""),
            p("twilight_indicator_blend", "Twilight Forest's quest ram indicator puts the HUD's blend function back.",
                    "twilightforest", "client.twilightforest.", "camafy.twilightIndicatorBlend", ""),
            p("spiffy_hud_order", "Spiffy x Gnetum draws Spiffy HUD's elements over the vignette while Gnetum isn't caching the HUD.",
                    "spiffyxgnetum", "client.spiffyxgnetum.", "camafy.spiffyHudOrder", ""),
            p("spear_icons", "Backported Spears' spear icons drawn once with Flerovium (not the long spear under the icon).",
                    "flerovium spears", "client.flerovium.", "camafy.spearIconRepair", ""),
            p("irons_mana_hud", "Iron's Spells 'n Spellbooks: its mana shown as ten orbs above the hunger row (or a ring by the crosshair, or a bar in the experience bar's place: [manaHud] in camafy-client.toml) instead of its own bar.",
                    "irons_spellbooks", "", "", ""),
            p("heracles_tutorial_off", "Heracles' \"Discover Quests\" toast off on a fresh install.",
                    "heracles", "client.heracles.", "camafy.heraclesTutorialOff", ""),
            p("nerb_recipe_collections", "Other mods' recipe-book screens (Biomancy's Bio-Forge) keep their recipes under Not Enough Recipe Book.",
                    "nerb", "client.nerb.", "camafy.nerbRecipeCollections", ""),
            p("stellar_view_skies", "Stellar View gives a world without a sky of its own its kind's sky.",
                    "stellarview", "client.stellarview.", "", ""),
            p("flywheel_far_plane", "Flywheel 1.0's translucent pass works without a far plane (Create contraptions' glass under VS Genesis).",
                    "flywheel", "client.flywheel.FlywheelSourcesFarPlaneMixin", "camafy.flywheelFarPlane", ""),
            p("flywheel_light_sections", "Flywheel 1.0 collects light sections a section at a time and refreshes only their changed borders.",
                    "flywheel", "client.flywheel.FlywheelLightDataCollectorMixin client.flywheel.FlywheelLightStorageMixin", "", ""),
            p("create_flywheels", "Create's flywheel stores energy and coasts, overruns and reverses like a real flywheel.",
                    "create", "create.FlywheelBlockEntityMixin create.GeneratingKineticBlockEntityFlywheelMixin create.RotationPropagatorFlywheelMixin "
                            + "create.RotationPropagatorAccessor", "", ""),
            p("create_smooth_speeds", "Create's turning parts keep their drawn angle through a speed change.",
                    "create", "client.create.", "", ""),
            p("c2me_storage_wake", "C2ME 0.2.0-alpha.13's storage thread is woken after every request (chunks no longer wait up to a second).",
                    "c2me", "c2me.", "", ""),
            p("fantasy_worlds", "Nucleoid Fantasy (Multiworld): its worlds get Forge's load and unload events, are ticked from the start, and keep their own data (/planet create needs it).",
                    "multiworld", "fantasy.FantasyWorldEventsMixin fantasy.RuntimeWorldDataMixin", "", ""),
            p("multiworld_list_per_save", "Multiworld opens a world of its list only in the save that has it.",
                    "multiworld", "fantasy.MultiworldReopenPerSaveMixin", "", ""),
            p("multimine_guard", "Multimine's server takes digging progress only for a loaded block in reach, no faster than by hand.",
                    "multimine", "multimineguard.", "camafy.multimineGuard", ""),
            p("multimine_digging", "Digging a block that stays when broken (HT's TreeChop's chopped logs): every dig of it starts afresh (Jade shows its progress), Multimine's record of it ends when it is broken or chopped and a refused record leaves no crack behind, a resumed dig counts what Multimine held, and a dig another break ended breaks nothing more (no chop before the dig is finished).",
                    "multimine treechop", "digging.ServerPlayerGameModeDigAccessor client.digging.MultiPlayerGameModeFreshDigMixin client.digging.MultiMineClientRecordMixin",
                    "camafy.digSync", ""),
            p("backpack_nesting", "No backpack inside a backpack by way of a shulker box or a bundle (Useful Backpacks).",
                    "usefulbackpacks", "usefulbackpacks.", "camafy.backpackNesting", ""),
            p("prone_view_pose", "A player lying on land (Go Prone) looks and aims along their view.",
                    "goprone", "client.PlayerModelPronePoseMixin", "camafy.proneLooksAlongTheView", ""),
            p("match_rule_hooks", "A minigame host can switch other mods' mechanics off per player: Carry On, Vein Mining, Multimine, Waystones, Go Prone, Combat Roll, Ping Wheel, Iron's Spells' allies.",
                    "carryon veinmining multimine waystones goprone combatroll pingwheel irons_spellbooks",
                    "carryon. veinmining. multimine. waystones. goprone. combatroll. pingwheel. ironsspellbooks.",
                    "camafy.carryOnRules camafy.veinMiningRules camafy.multimineRules camafy.waystonesRules camafy.goProneRules camafy.combatRollRules "
                            + "camafy.pingWheelRouting camafy.ironsSpellsAllies", "gamestart"),
            p("ping_wheel_circle", "Ping Wheel: a ping in the default channel is shown to the pinger's party, faction and friends (in a match, their team) instead of to everyone on the server; [pingWheel] circle says who counts.",
                    "pingwheel", "pingwheel.ServerCorePingMixin", "camafy.pingWheelCircle", ""),
            p("waystones_prices", "Waystones' list shows the price of each trip, as the server's economy priced it.",
                    "waystones", "client.waystones.", "camafy.waystonesPrices", "camaeconomy"),
            p("champion_stages", "Champions makes champions by the nearest player's Majrusz's Progressive Difficulty stage.",
                    "champions majruszsdifficulty", "", "camafy.championStages", ""),
            p("warzone_graves", "Enigmatic Graves: a grave in CamaCraft Frontiers' Warzone can be robbed of part of its materials after a day.",
                    "enigmaticgraves", "", "camafy.graveRules", ""),
            p("darkness_pinning", "True Darkness's settings held to the server's on every client while connected.",
                    "darkness", "", "", ""),
            p("vanilla_backport_dry_foliage", "Vanilla Backport's leaf litter takes its dry foliage colour without a new tint cache per block (each left a kilobyte behind in the chunk builder that drew it).",
                    "vanillabackport", "client.vanillabackport.", "", ""),
            p("dimdoors_packet_direction", "Dimensional Doors' clientbound packets (the Monoliths' particles, pocket syncs, Limbo's decay cracks, item slot updates) are sent from a dedicated server instead of failing with an error line each.",
                    "dimdoors", "dimdoors.", "camafy.dimdoorsPackets", ""),
            p("panorama_screens_spin", "Panorama Screens' panorama turns by the real time between frames: no fast spin on a loading screen after a stall (it added the last full frame's timer delta again on every loading frame).",
                    "panorama_screens", "client.panoramascreens.PanoramaScreensRealTimeMixin", "", ""),
            p("panorama_wide_fov", "Panoramas (the game's, Panorama Screens' and FancyMenu's) keep their 16:9 width on a wider screen: an ultrawide monitor sees the 16:9 view with its top and bottom cut off, not corners stretched into streaks with the cube's seams showing.",
                    "minecraft fancymenu", "client.CubeMapWideFovMixin client.fancymenu.FancyMenuPanoramaWideFovMixin", "", ""),
            // ---- the game itself ----
            p("local_chat", "Local text chat: players' chat reaches only who is near, with shout, faction and team channels (/ch) and a channel key.",
                    "minecraft", "chat.", "camafy.chatRouting camafy.localChat", ""),
            p("chat_routing", "Player chat is delivered through Camafy, so a mod's chat rules (Game Start's matches) keep vanilla's signed messages.",
                    "minecraft", "chat.", "camafy.chatRouting", "gamestart camasocial"),
            p("combat_logging", "Combat tags: a player who logs out in a fight leaves a body that can be killed, and some commands wait out the fight.",
                    "minecraft", "combat.ArmorStandCombatBodyMixin combat.LivingEntityStayDeadMixin", "", ""),
            p("text_filters", "The chat filter's word lists also judge sign lines, book pages, anvil item names (name tags), waystone names and Open Parties and Claims party and claim names (a blocked line is emptied or starred, masked words stay masked).",
                    "minecraft waystones openpartiesandclaims", "textfilter.", "", "camasocial"),
            p("kill_credit", "A kill by a hazard a player made (lava, fire, falling blocks, TNT, traps, the ground broken under someone) counts as that player's, with its own death message (config/camafy-killcredit.json).",
                    "minecraft", "blame.", "camafy.killCredit", "gamestart"),
            p("ore_rates", "Chosen ores generate more or less often (config/camafy-oregen.json: a factor per placed feature id or ore block, with wildcards, judged per vein from the world seed; new chunks only).",
                    "minecraft", "worldgen.PlacedFeatureOreRateMixin worldgen.ConfiguredFeatureOreRateMixin", "camafy.oreRates", ""),
            p("team_voice", "Team voice over Simple Voice Chat: a key that talks to the player's faction or team only.",
                    "voicechat", "client.voicechat.", "camafy.teamVoice", "gamestart"),
            p("liquid_coatings", "Bodies and ships stay covered in the liquid they were in for a while (wet from water: fire goes out, drips).",
                    "minecraft", "client.DripLandColourMixin", "", "flowfun"),
            p("herd_panic", "Herd animals panic together: a hurt cow, pig, sheep or horse alarms its herd, which runs away from the attacker behind a leader, one after another (config/camafy-herds.json).",
                    "minecraft", "", "", ""),
            p("herd_fight_back", "A hurt herd animal, or one beside it, sometimes turns on its attacker for a blow or two instead of running (config/camafy-herds.json).",
                    "minecraft", "", "", ""),
            p("summon_multiples", "/summon takes a count and lists (pig 12, zombie,spider 5).",
                    "minecraft", "command.ResourceArgumentSummonMixin", "", ""),
            p("refused_use_resync", "A block placed or an item used where the server refuses it (another player's claim, spawn protection) is put back in the player's hand at once, instead of looking used up until the slot is clicked.",
                    "minecraft", "interact.RefusedUsePacketMixin", "", ""),
            p("sift_time_names", "The Sift's tides (thrive_tide, flow_tide, endure_tide) are taken out of /time set and its suggestions; the tides and The Sift's beds keep working.",
                    "the_sift", "", "", ""),
            p("generated_waystones", "Waystones a structure placed (Towns and Towers, Integrated Dungeons and Structures, Integrated Stronghold) count as generated: with Waystones' generatedWaystonesUnbreakable on, a waystone nobody owns can't be mined out of creative.",
                    "waystones", "waystonesgen.", "camafy.generatedWaystones", ""),
            p("multiworld_wand_staff", "Multiworld's portal wand (the wooden axe) works only for players who may make portals (multiworld.portal or multiworld.admin): no more \"position 1 set\" lines for players chopping with a wooden axe.",
                    "multiworld", "multiworld.", "camafy.multiworldWandStaffOnly", ""),
            p("camera_fluid_cache", "The camera's fluid worked out once per frame instead of on every question.",
                    "minecraft", "client.camera.", "camafy.fluidInCameraOncePerFrame", ""),
            p("skin_lookup_retries", "A skin lookup that failed is asked for again.",
                    "minecraft", "", "", ""),
            p("loading_error_screen", "A boot where a mod failed to construct shows Forge's error screen instead of vanilla's resource pack rollback.",
                    "forge", "client.MinecraftLoadingFailureMixin", "", ""),
            p("tab_list_rule", "Vanilla's tab list rule in single player again (Forge 1.20.1 counts unlisted entries such as player NPCs').",
                    "forge", "client.npc.ForgeGuiTabListMixin", "camafy.tabListCountsListedPlayers", "camafynpcs"),
            p("login_read_repair", "A login that connects and then hears nothing (\"Timed out\") is repaired: the race in the game's connect.",
                    "minecraft", "network.ConnectionReadRepairMixin", "camafy.loginReadRepair", ""),
            p("rate_limit_by_clock", "server.properties' rate-limit counts packets per second of the clock, not per 20 ticks (no kicks after a freeze).",
                    "minecraft", "network.ConnectionRateClockMixin", "", ""),
            p("join_timeout_grace", "A client that has just joined and is busy loading is not timed out by the keep-alive.",
                    "minecraft", "network.ServerJoinTimeoutGraceMixin", "", ""),
            p("serverbound_limits", "What a client may send a server is held to the game's own packet sizes and a byte rate.",
                    "minecraft", "network.ServerConnectionListenerLimitsMixin", "", ""),
            p("client_worlds_released", "A world the client leaves is let go: Valkyrien Skies' client listeners, Point Blank's recipe memos and Sound Physics Perfected's sound maps kept every world left reachable.",
                    "valkyrienskies pointblank sound_physics_perfected", "vs.EntitySectionStorageShipLoadMixin vs.SeamlessChunksManagerListenersMixin", "camafy.clientWorldsReleased", ""),
            p("mob_equipment", "Staff deny or replace the items and armour mobs spawn with (config/camafy-mobequipment.json: per item id, tag or pattern, mob, slot and dimension, a chance), applied once as each mob's spawn is finalized; the pack replaces Caverns and Chasms' copper gear with Vanilla Backport's.",
                    "minecraft", "mobequipment.", "", ""),
            p("item_stats", "Staff change a tool's, weapon's or armour piece's values while the server runs (/itemstats: attack damage, speed and knockback, armour, toughness, knockback resistance, durability, mining speed and level, enchantability; per item, tag or id pattern; config/camafy-itemstats.json), and every client's tooltips follow.",
                    "minecraft", "itemstats.", "", ""),
            p("dyed_portals", "Nether portals can be dyed: a creative player, or staff with camafy.portal.dye, right-clicks one with a dye and the whole portal takes its colour (sneaking clears it); every client with Camafy sees it, particles too, the swirl over the screen of a player standing in it, and with Colorful Lighting 2.14.4 or newer its light.",
                    "minecraft colorful_lighting", "client.PortalParticleDyeMixin client.PortalOverlayDyeMixin", "", ""),
            p("bedrock_fog", "Bedrock fog: deep down near the bottom of an overworld-kind world, away from the sky light, a dark fog closes the view in, as the old void fog did (from about 28 blocks above the bottom to some 11 standing on the bedrock; not in creative or spectator; Distant Horizons' LODs close in with it). Client option render.bedrockFog.",
                    "minecraft", "", "", ""),
            p("login_protection", "A player who logs in (a network's server hop too) or changes dimension can't be hurt, targeted by mobs or knocked back until they are in control: until they act, press a movement key, walk off or stand idle with the world drawn, at most maxSeconds ([loginProtection]).",
                    "minecraft", "", "", ""));

    private static final Map<String, Patch> BY_ID = new LinkedHashMap<>();

    static {
        for (Patch patch : ALL) {
            if (BY_ID.put(patch.id(), patch) != null) throw new IllegalStateException("two patches named " + patch.id());
        }
    }

    private static volatile Settings settings;
    private static volatile Map<String, Decision> decisions;
    /** Mixins left out because their patches are off, and those applied that belong to a patch. */
    private static final Set<String> LEFT_OUT = ConcurrentHashMap.newKeySet();
    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();

    private Patches() {}

    private static Patch p(String id, String description, String targets, String mixins, String switches, String neededBy) {
        return new Patch(id, description, words(targets), words(mixins), words(switches), words(neededBy));
    }

    private static List<String> words(String s) {
        return s.isBlank() ? List.of() : List.of(s.trim().split("\\s+"));
    }

    /** Every patch, in the order the README lists them. */
    public static List<Patch> all() {
        return ALL;
    }

    public static Patch byId(String id) {
        return BY_ID.get(id);
    }

    /**
     * Whether the patch {@code id} is on in this run. Asked by the patch's own code (an event handler, a config
     * accessor), so a patch that is off does nothing even where it has no mixin. An unknown id is a programming error.
     */
    public static boolean isOn(String id) {
        Decision d = decisions().get(id);
        if (d == null) {
            if (UNKNOWN_ASKED.add(id)) LOGGER.error("[Camafy] asked for a patch it doesn't have: {} (taken as off)", id);
            return false;
        }
        return d.on();
    }

    private static final Set<String> UNKNOWN_ASKED = ConcurrentHashMap.newKeySet();

    /** Whether it is on and why ({@code /camafy patches}). */
    public static Decision decision(String id) {
        Decision d = decisions().get(id);
        if (d == null) throw new IllegalArgumentException("no Camafy patch named " + id);
        return d;
    }

    /** The master switch as this run read it. */
    public static boolean patchesDisabled() {
        return settings().disablePatches;
    }

    /** Where the settings were read from, and whether the file had a {@code [patches]} section. */
    public static String settingsSource() {
        Settings s = settings();
        return s.source;
    }

    /** The patches whose mixins include {@code mixinClassName} (a full name), empty for a library mixin. */
    public static List<Patch> covering(String mixinClassName) {
        if (!mixinClassName.startsWith(MIXIN_PACKAGE)) return List.of();
        String relative = mixinClassName.substring(MIXIN_PACKAGE.length());
        List<Patch> out = null;
        for (Patch patch : ALL) {
            if (patch.coversMixin(relative)) {
                if (out == null) out = new ArrayList<>(2);
                out.add(patch);
            }
        }
        return out == null ? List.of() : out;
    }

    /**
     * For the mixin plugin: false when {@code mixinClassName} belongs to patches that are all off (left out), true
     * otherwise (a library mixin, or one of a patch that is on; the plugin's own checks follow).
     */
    public static boolean mixinAllowed(String mixinClassName) {
        List<Patch> covering = covering(mixinClassName);
        if (covering.isEmpty()) return true;
        for (Patch patch : covering) {
            if (isOn(patch.id())) {
                if (APPLIED.add(mixinClassName)) LOGGER.debug("[Camafy] patch mixin {} kept ({})", shortName(mixinClassName), patch.id());
                return true;
            }
        }
        if (LEFT_OUT.add(mixinClassName)) LOGGER.debug("[Camafy] patch mixin {} left out ({} off)", shortName(mixinClassName), covering.get(0).id());
        return false;
    }

    /** How many of a patch's mixins this run left out and kept (by the master switch, before the plugin's version checks). */
    public static int[] mixinCounts(Patch patch) {
        int out = 0, kept = 0;
        for (String m : LEFT_OUT) if (patch.coversMixin(m.substring(MIXIN_PACKAGE.length()))) out++;
        for (String m : APPLIED) if (patch.coversMixin(m.substring(MIXIN_PACKAGE.length()))) kept++;
        return new int[] {out, kept};
    }

    /** All patch mixins left out in this run (both sides' configs report into the same set). */
    public static int leftOutCount() {
        return LEFT_OUT.size();
    }

    public static int keptCount() {
        return APPLIED.size();
    }

    /** One line on the state of every patch, logged once when Mixin has gone through Camafy's config. */
    public static void logSummary() {
        List<String> on = new ArrayList<>();
        for (Patch patch : ALL) {
            Decision d = decision(patch.id());
            if (d.on()) on.add(patch.id() + (d.reason().startsWith("on: needed by") ? " (" + d.reason().substring(4) + ")" : ""));
        }
        Settings s = settings();
        if (s.disablePatches) {
            LOGGER.info("[Camafy] patches for other mods and the game are off (disablePatches = true in {}): {} mixins left out;"
                            + " {} of {} patches on{}{}", s.source, LEFT_OUT.size(), on.size(), ALL.size(), on.isEmpty() ? "" : ": ",
                    String.join(", ", on));
        } else {
            LOGGER.info("[Camafy] patches for other mods and the game are on (disablePatches = false in {}): {} of {} on, {} mixins left out"
                    + " by disabledPatches", s.source, on.size(), ALL.size(), LEFT_OUT.size());
        }
        for (String unknown : s.unknown) LOGGER.warn("[Camafy] {} names a patch Camafy doesn't have: {} (/camafy patches lists them)", s.source, unknown);
    }

    private static String shortName(String mixinClassName) {
        return mixinClassName.startsWith(MIXIN_PACKAGE) ? mixinClassName.substring(MIXIN_PACKAGE.length()) : mixinClassName;
    }

    // ---- the decisions ------------------------------------------------------------------------------------------------

    private static Map<String, Decision> decisions() {
        Map<String, Decision> d = decisions;
        if (d != null) return d;
        synchronized (Patches.class) {
            if (decisions != null) return decisions;
            Settings s = settings();
            Map<String, Decision> out = new LinkedHashMap<>();
            for (Patch patch : ALL) out.put(patch.id(), decide(patch, s));
            decisions = d = Collections.unmodifiableMap(out);
            return d;
        }
    }

    private static Decision decide(Patch patch, Settings s) {
        if (s.disabled.contains(patch.id())) return new Decision(false, "off: in disabledPatches");
        if (s.enabled.contains(patch.id())) return new Decision(true, "on: in enabledPatches");
        if (!s.disablePatches) return new Decision(true, "on: disablePatches = false");
        List<String> needing = new ArrayList<>();
        for (String mod : patch.neededBy()) if (modLoaded(mod)) needing.add(mod);
        if (!needing.isEmpty()) return new Decision(true, "on: needed by " + String.join(", ", needing));
        if (SERVER_DRIVEN.contains(patch.id()) && physicalClient()) {
            // a server-side mod needs the client's half, which acts only on what such a server sends
            return new Decision(true, "on: needed by a server running " + String.join(" or ", patch.neededBy()) + " (does nothing until one asks)");
        }
        return new Decision(false, "off: disablePatches = true");
    }

    /**
     * Patches whose client half a server-side mod needs (Game Start's match rules, CamaCraft Economy's travel prices):
     * a client can't know the server's mods when Mixin runs, and these halves do nothing until such a server sends
     * its rules or prices, so they are on on every client.
     */
    private static final Set<String> SERVER_DRIVEN = Set.of("match_rule_hooks", "waystones_prices");

    private static boolean physicalClient() {
        try {
            return net.minecraftforge.fml.loading.FMLLoader.getDist().isClient();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether a mod is in FML's loading list (asked at mixin time, before {@code ModList} exists). */
    public static boolean modLoaded(String modId) {
        if ("minecraft".equals(modId) || "forge".equals(modId)) return true;
        try {
            LoadingModList mods = LoadingModList.get();
            return mods != null && mods.getModFileById(modId) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The first of a patch's target mods that is installed, or null when none is (it then has nothing to act on). */
    public static String presentTarget(Patch patch) {
        for (String target : patch.targets()) if (modLoaded(target)) return target;
        return null;
    }

    /** The {@code -D} switches of a patch set to false in this run. */
    public static List<String> switchedOff(Patch patch) {
        List<String> out = new ArrayList<>();
        for (String name : patch.switches()) if ("false".equalsIgnoreCase(System.getProperty(name))) out.add("-D" + name + "=false");
        return out;
    }

    // ---- the settings ---------------------------------------------------------------------------------------------------

    private static Settings settings() {
        Settings s = settings;
        if (s != null) return s;
        synchronized (Patches.class) {
            if (settings == null) settings = Settings.read();
            return settings;
        }
    }

    /** {@code [patches]} of camafy-common.toml as this run read it (once, at the first question). */
    private static final class Settings {
        boolean disablePatches = true;
        final Set<String> enabled = new LinkedHashSet<>();
        final Set<String> disabled = new LinkedHashSet<>();
        final List<String> unknown = new ArrayList<>();
        String source;

        static Settings read() {
            Settings s = new Settings();
            Path file = configFile();
            s.source = "config/" + FILE;
            try {
                if (Files.isRegularFile(file)) {
                    Map<String, String> values = section(Files.readAllLines(file, StandardCharsets.UTF_8), "patches");
                    if (values.isEmpty()) s.source += " (no [patches] section: the defaults)";
                    String master = values.get("disablePatches");
                    if (master != null) s.disablePatches = !"false".equalsIgnoreCase(master.trim());
                    s.enabled.addAll(list(values.get("enabledPatches")));
                    s.disabled.addAll(list(values.get("disabledPatches")));
                } else {
                    s.source += " (not written yet: the defaults)";
                }
            } catch (Exception e) {
                LOGGER.warn("[Camafy] couldn't read [patches] from {}: {}; every patch is off", file, e.toString());
                s.source += " (unreadable: the defaults)";
            }
            String master = System.getProperty("camafy.disablePatches");
            if (master != null && !master.isBlank()) {
                s.disablePatches = !"false".equalsIgnoreCase(master.trim());
                s.source += ", -Dcamafy.disablePatches=" + master.trim();
            }
            s.enabled.addAll(list(System.getProperty("camafy.enabledPatches")));
            s.disabled.addAll(list(System.getProperty("camafy.disabledPatches")));
            for (String id : s.enabled) if (!BY_ID.containsKey(id)) s.unknown.add("enabledPatches: " + id);
            for (String id : s.disabled) if (!BY_ID.containsKey(id)) s.unknown.add("disabledPatches: " + id);
            return s;
        }

        private static Path configFile() {
            try {
                return FMLPaths.CONFIGDIR.get().resolve(FILE);
            } catch (Throwable t) {
                return Paths.get("config", FILE);
            }
        }

        /**
         * The keys of one table of a TOML file, as raw text (an array may run over several lines). Enough for the
         * file Forge writes: {@code key = value} lines, {@code #} comments, quoted strings without escapes.
         */
        static Map<String, String> section(List<String> lines, String name) {
            Map<String, String> out = new LinkedHashMap<>();
            boolean inside = false;
            String key = null;
            StringBuilder value = null;
            for (String raw : lines) {
                String line = stripComment(raw).trim();
                if (value != null) {
                    value.append(' ').append(line);
                    if (closed(value)) {
                        out.put(key, value.toString());
                        value = null;
                    }
                    continue;
                }
                if (line.isEmpty()) continue;
                if (line.startsWith("[")) {
                    String header = line.replace("[", "").replace("]", "").trim();
                    if (header.startsWith("\"") && header.endsWith("\"")) header = header.substring(1, header.length() - 1);
                    inside = header.equals(name);
                    continue;
                }
                if (!inside) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                key = line.substring(0, eq).trim();
                if (key.startsWith("\"") && key.endsWith("\"")) key = key.substring(1, key.length() - 1);
                String v = line.substring(eq + 1).trim();
                if (v.startsWith("[") && !closed(new StringBuilder(v))) {
                    value = new StringBuilder(v);
                } else {
                    out.put(key, v);
                }
            }
            if (value != null) out.put(key, value.toString());
            return out;
        }

        private static boolean closed(StringBuilder v) {
            boolean quoted = false;
            char quote = 0;
            for (int i = 0; i < v.length(); i++) {
                char c = v.charAt(i);
                if (quoted) {
                    if (c == quote) quoted = false;
                } else if (c == '"' || c == '\'') {
                    quoted = true;
                    quote = c;
                } else if (c == ']') {
                    return true;
                }
            }
            return false;
        }

        private static String stripComment(String line) {
            boolean quoted = false;
            char quote = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (quoted) {
                    if (c == quote) quoted = false;
                } else if (c == '"' || c == '\'') {
                    quoted = true;
                    quote = c;
                } else if (c == '#') {
                    return line.substring(0, i);
                }
            }
            return line;
        }

        /** A TOML array of strings, or a comma list (a system property), as ids. */
        static List<String> list(String raw) {
            if (raw == null) return List.of();
            String body = raw.trim();
            if (body.startsWith("[")) body = body.substring(1);
            if (body.endsWith("]")) body = body.substring(0, body.length() - 1);
            List<String> out = new ArrayList<>();
            for (String part : body.split(",")) {
                String id = part.trim();
                if (id.length() >= 2 && (id.startsWith("\"") && id.endsWith("\"") || id.startsWith("'") && id.endsWith("'"))) {
                    id = id.substring(1, id.length() - 1).trim();
                }
                if (!id.isEmpty()) out.add(id.toLowerCase(Locale.ROOT));
            }
            return out;
        }
    }

    /** For the gametests: the TOML reader on text, without a file. */
    public static Map<String, String> parseSection(String text, String name) {
        return Settings.section(Arrays.asList(text.split("\\R")), name);
    }

    public static List<String> parseList(String raw) {
        return Settings.list(raw);
    }
}
