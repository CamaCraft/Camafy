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
            p("ship_redstone", "Redstone signals cross between ships and the world, and from ship to ship.",
                    "valkyrienskies", "redstone.LevelShipRedstoneMixin", "camafy.locksRedstone", ""),
            p("ship_fire", "Ships can catch fire, spread it and smother flames under them.",
                    "valkyrienskies", "vs.FireBlockShipSpreadMixin", "", ""),
            p("ship_jukebox", "A jukebox keeps playing when it becomes part of a ship.",
                    "valkyrienskies", "vs.JukeboxBlockEntityShipMixin", "", ""),
            p("ship_currents", "Ships drift with the current of the water.",
                    "valkyrienskies", "", "", ""),
            p("ship_shadows", "Ships cast a soft shadow on the ground, and entities cast theirs on the deck.",
                    "valkyrienskies", "client.ClientLevelShipShadowMixin client.EntityShadowOnShipMixin", "", ""),
            p("ship_placement_rotation", "Cushions, sign posts, hat stands and similar items face the right way when you place them on a turned ship.",
                    "valkyrienskies", "vs.UseOnContextShipRotationMixin", "", ""),
            p("ship_cushions", "Vanilla Backport's cushions stay on the deck and move with the ship. Riders keep their seat when VS Genesis moves the ship between a planet and space.",
                    "valkyrienskies vanillabackport genesis", "genesis.GenesisShipyardFacingMixin", "", ""),
            p("vs_terrain_scan", "Valkyrien Skies checks fewer chunks each tick, so many loaded chunks cost less.",
                    "valkyrienskies", "vs.ChunkMapVsTerrainScanMixin vs.ServerLevelVsTerrainScanArmMixin vs.ServerLevelVsTerrainScanDisarmMixin", "camafy.vsTerrainScanTrace", ""),
            p("vs_shipyard_chunks", "Making a new ship holds the server up much less. Light on ships is right at chunk borders.",
                    "valkyrienskies", "vs.ChunkMapShipyardGenMixin vs.ChunkStatusShipyardGenMixin vs.DistanceManagerShipyardHaloMixin "
                            + "vs.DistanceManagerTicketTrackerMixin vs.ServerChunkCacheShipyardMixin vs.VsShipCheckCallbackMixin", "camafy.shipyardGenTrace", ""),
            p("vs_ship_carry", "Players and mobs turn with the ship they stand on and are let go when they leave it. Boats on deck stay put when someone touches them. Mobs no longer keep jumping on deck. Works over slow connections too.",
                    "valkyrienskies", "vs.EntityDraggerCarryMixin vs.EntityShipStandMixin vs.EntityShipStandWallMixin vs.EntityWallContactMoveTailMixin "
                            + "vs.MoveControlShipJumpMixin vs.EntityShipCollisionUtilsHoldMixin vs.EntityDraggerSneakMixin vs.PlayerShipMotionWordMixin "
                            + "vs.ServerPlayerShipWordMixin vs.ServerMoveBesideBodiesMixin", "camafy.wallContactFinishesTheMove", ""),
            p("vs_getting_out", "Getting out of a vehicle or a seat on a moving ship leaves you right there, not blocks ahead of it or behind.",
                    "valkyrienskies", "vs.ServerTeleportAboardMixin vs.ServerPlayerPutDownMixin client.vs.ClientTeleportAboardMixin", "", "fullstop"),
            p("vs_vehicles_aboard", "Boats on a moving ship no longer shake, and on a turned ship they face the right way.",
                    "valkyrienskies", "vs.ShipMotionGlideMixin client.vs.MinecartGlideAboardMixin", "", ""),
            p("vs_reach_aboard", "On a fast ship you can use its doors and levers, break its blocks, reach the mobs on deck and pick up what lies at your feet.",
                    "valkyrienskies", "vs.ServerPlayerReachAboardMixin vs.PlayerTouchAboardMixin", "", ""),
            p("vs_dimension_moves", "Ships keep their blocks when they change dimension. Worlds made while the server runs can have ships.",
                    "valkyrienskies", "vs.ClearedChunkHeightmapsMixin vs.ShipTerrainMoveSavedMixin vs.ServerShipWorldDimensionsMixin vs.ChunkMapShipWatchersMixin", "", ""),
            p("antixray_ship_moves", "AntiXray no longer crashes the server when a ship changes dimension.",
                    "antixray valkyrienskies", "vs.ClearedChunkAntiXrayMixin", "camafy.antiXrayShipMoves", ""),
            p("vs_packets_on_game_threads", "Players on moving ships no longer crash the server now and then with a ConcurrentModificationException.",
                    "valkyrienskies", "vs.VsPacketsOnGameThreadsMixin", "", "gravityunbound"),
            p("vs_ship_physics", "Fixes for ship physics: collisions, air drag on scaled ships, unfrozen ships and moving pistons. Ships stay visible after you respawn.",
                    "valkyrienskies", "vs.BlockStateInfoWeightlessMixin vs.ShipTeleportSpeedMixin", "", ""),
            p("vs_hanging_entities", "Item frames and paintings stay on a turning ship.",
                    "valkyrienskies", "vs.HangingEntityShipyardMixin vs.ItemFrameShipyardMixin", "", ""),
            p("vs_client_ships", "Client fixes for ships: reloading, faster chunk lookups, upright players in the inventory and the right biome.",
                    "valkyrienskies", "vs.ShipCreatePacketReplaceMixin vs.ShipUnloadKeepChunksMixin client.vs.ClientChunkCacheShipChunksMixin "
                            + "client.EntityRenderDispatcherMixin client.vs.BlockEntityVisualRenderOriginMixin", "camafy.blockEntityVisualRenderOrigin", ""),
            p("ship_sky_light", "Ships in caves and underground are dark instead of lit by the sky.",
                    "valkyrienskies", "client.LightTextureShipSkyMixin client.BlockEntityRenderShipSkyMixin client.LevelRendererEntityShipSkyMixin", "camafy.shipSkyLight", ""),
            p("vs_instanced_ships", "Many ships of the same design are drawn faster.",
                    "valkyrienskies", "client.vs.ClientLevelInstancedShipsMixin vs.SodiumCompatInstancedShipsMixin", "", ""),
            p("ship_graphics_memory", "Each ship takes much less graphics memory.",
                    "embeddium valkyrienskies", "client.embeddium.EmbeddiumShipRegionMixin client.embeddium.EmbeddiumShipRegionBuffersMixin", "camafy.shipGraphicsMemory", ""),
            p("clockwork_fixes", "Empty Clockwork controllers no longer spin small scaled ships, and Clockwork's F3 lines no longer break the clouds.",
                    "vs_clockwork", "vs.ClockworkDebugDepthMixin", "", ""),
            p("vmod_fixes", "Two quick pastes in VMod both release their ships, and the schematic preview has textures.",
                    "the_vmod", "vmod.", "", "valkyriengarages gamestart"),
            p("ad_astra_ship_gravity", "Ships follow the gravity of Ad Astra's planets.",
                    "ad_astra", "", "", ""),
            // ---- VS Genesis ----
            p("genesis_clock", "Smooth orbits, faster star lookups, and /time works with the time of day on each planet.",
                    "genesis", "genesis.GenesisOrbitPrecisionMixin genesis.CelestialNearestStarCacheMixin genesis.TimeCommandTimeOfDayMixin genesis.TimeCommandLocalTimeMixin",
                    "camafy.genesisNearestStarCache", "spaceevents"),
            p("genesis_ground_face", "Ships leave a planet on the side their world is on, and the planet below shows that side.",
                    "genesis", "genesis.GenesisExitFaceMixin client.genesis.PlanetBelowFaceMixin", "camafy.genesisGroundFace", "spaceevents"),
            p("genesis_travel", "Ships and entities keep their speed and spin when they travel between a planet and space.",
                    "genesis", "genesis.GenesisEntryWindowMixin genesis.GenesisEntityCollectMixin genesis.GenesisShipSpinMixin", "", ""),
            p("star_heat", "Stars burn everything that comes close. Space suits and heat-resistant armor lower the damage.",
                    "genesis", "", "", ""),
            p("space_suit_air", "You don't drown in a complete space suit while it has air.",
                    "minecraft", "", "", ""),
            p("body_landing", "Entities that fall onto a planet in space arrive in the sky of its world.",
                    "genesis", "", "", ""),
            p("genesis_riders", "Experimental. Meant to keep players on the deck when a ship travels between a planet and space.",
                    "genesis", "", "camafy.genesisRiders", ""),
            p("ad_astra_genesis", "Ad Astra's rockets fly to the planets of VS Genesis.",
                    "ad_astra genesis", "", "", ""),
            p("genesis_willow_planks", "Withering Willow planks have a texture that other mods can use.",
                    "genesis", "", "camafy.genesisWillowPlanks", ""),
            p("genesis_sleep_morning", "Sleeping through the night ends at sunrise in the world you sleep in.",
                    "genesis", "", "camafy.genesisSleepMorning", ""),
            // ---- seasons and Distant Horizons ----
            p("serene_seasons_clock", "Serene Seasons follows Camafy's season clock and leaves the weather to local weather.",
                    "sereneseasons", "sereneseasons. client.sereneseasons.", "camafy.driveSereneSeasons camafy.sereneSeasonsClientDrive", "moreweathers"),
            p("serene_seasons_color_cache", "The colors of grass and leaves cost less with Serene Seasons.",
                    "sereneseasons", "", "", ""),
            p("out_of_season_bone_meal", "When bone meal doesn't work on a crop out of season, a message says which seasons the crop needs.",
                    "sereneseasons", "", "", ""),
            p("dh_season_colors", "Distant terrain has the colors of the season.",
                    "distanthorizons sereneseasons", "", "", ""),
            p("dh_lod_block_colors", "Distant terrain has the colors other mods give to blocks.",
                    "distanthorizons", "client.distanthorizons.DhTintFastPathMixin", "camafy.dhLodsTakeBlockColors", ""),
            p("dh_lod_near_clip", "Distant terrain starts where the near terrain fades out, and is hidden while you are in a liquid.",
                    "distanthorizons", "client.distanthorizons.DhTerrainNearClipMixin", "camafy.dhLodsStartAtVanillaFade camafy.dhLodsHiddenInFluids", ""),
            p("dh_lods_follow_changes", "Distant terrain updates when blocks change, for example flowing water or crops.",
                    "distanthorizons", "client.ClientLevelDhLodMixin", "camafy.dhLodsFollowChanges", ""),
            p("dh_liquid_colors", "Liquids from other mods have their own color in the distance.",
                    "distanthorizons", "", "", ""),
            p("dh_tint_blocks", "Grass and ferns of some mods no longer turn gray in the distance.",
                    "distanthorizons", "client.distanthorizons.DhTintWithoutLevelBlocksMixin client.distanthorizons.DhTintLevelBlocksMixin", "camafy.dhTintBlocks", ""),
            p("dh_lod_columns", "Floating blocks and treetops no longer stretch down to the ground in the distance.",
                    "distanthorizons", "client.distanthorizons.DhReducingListColumnsMixin", "camafy.dhLodColumns camafy.dhLodColumnGap", ""),
            p("dh_chunk_garbage", "Distant Horizons no longer fills the memory where the ground itself gives light, such as Dimensional Doors' Limbo.",
                    "distanthorizons", "distanthorizons.DhChunkLightsMixin distanthorizons.DhChunkPosHashMixin", "camafy.dhChunkGarbage", ""),
            p("dh_weather_fog_terrain", "Distant terrain no longer shows through the fog of a weather.",
                    "distanthorizons embeddium", "client.embeddium.EmbeddiumWeatherFogOcclusionMixin", "", ""),
            p("effect_fog_terrain", "Distant terrain no longer shows through walls during darkness and blindness.",
                    "embeddium", "client.embeddium.EmbeddiumEffectFogOcclusionMixin", "", ""),
            p("effect_sky_hidden", "The sky is hidden during darkness and blindness, also on the planets of VS Genesis.",
                    "minecraft", "client.LevelRendererEffectSkyMixin", "", ""),
            p("chunksfadein_dh", "Chunks Fade In 3.0.25 works with Distant Horizons 3.3 and 3.4. Later versions don't need this.",
                    "chunksfadein", "client.chunksfadein. client.distanthorizons.chunksfadein.",
                    "camafy.chunksFadeInDhStandDown camafy.chunksFadeInDhRepair", ""),
            p("chunksfadein_dh35", "Distant Horizons 3.5 draws its LODs with Chunks Fade In 3.0.30 installed.",
                    "chunksfadein", "client.distanthorizons.DhShaderProgramCfiSourceMixin", "", ""),
            p("chunksfadein_lod_uniform", "Better frame rates with Chunks Fade In, Distant Horizons and Colorful Lighting or a shader pack.",
                    "chunksfadein", "client.distanthorizons.DhMetaRendererFrameProgramMixin",
                    "camafy.chunksFadeInLodUniformsOnDhProgramOnly", ""),
            p("renderscale_gui_scale", "Menus have the right size and position with RenderScale and a fractional GUI scale.",
                    "renderscale", "client.renderscale.RenderScaleGuiScaleMixin", "camafy.renderScaleGuiScale", ""),
            p("renderscale_fabulous", "Water, glass, clouds, particles and dropped items show with RenderScale and Fabulous graphics.",
                    "renderscale", "client.renderscale.RenderScaleFabulousMixin", "", ""),
            p("renderscale_opaque_copy", "The sky no longer shows trails of earlier frames with RenderScale.",
                    "renderscale", "client.renderscale.RenderScaleCopyMixin", "camafy.renderScaleOpaqueCopy", ""),
            p("zpl_server_ponder", "Clockwork's gas thrusters and ducts work on a dedicated server with Zero Point Labs 1.5.0.",
                    "zpl", "", "", ""),
            p("zps_flames_wait_for_no_chunk", "Flames of Zero Point Systems no longer slow the server down while chunks load.",
                    "zps", "zps.ZpsRoomManagerChunkWaitMixin", "", ""),
            // ---- weather compat ----
            p("particle_rain_local_weather", "Particle Rain and Pretty Rain follow the local weather.",
                    "particlerain", "client.weather.ParticleRainPrecipitationMixin client.weather.PrettyRainPrecipitationMixin",
                    "camafy.particleRainFollowsLocalWeather", "moreweathers"),
            p("particle_rain_sprites", "Heavy rain and snow of Particle Rain 4.0 no longer show bits of other textures.",
                    "particlerain", "client.particlerain.", "camafy.particleRainSpriteMemory", ""),
            p("particle_rain_weather_pass", "Local weather is visible together with Particle Rain 4.0.4.",
                    "particlerain", "", "camafy.particleRainWeatherPass", "moreweathers"),
            p("particle_rain_local_rain", "Only one kind of rain is drawn in local weather with Particle Rain.",
                    "particlerain", "client.weather.ParticleRainLocalRainMixin", "camafy.particleRainLocalRain", "moreweathers"),
            p("lightning_blend", "Lightning is bright again when another mod's shader makes it dark gray.",
                    "minecraft", "client.weather.ShaderInstanceLightningBlendMixin client.weather.BlendModeAccessor", "", ""),
            p("flash_under_clouds", "Lightning doesn't light up the whole world for players above the clouds.",
                    "minecraft", "client.weather.ClientLevelFlashUnderCloudsMixin", "", ""),
            p("thirst_local_rain", "Drinking rain follows the local weather.",
                    "thirst", "thirst.PlayerThirstRainMixin", "", "moreweathers"),
            p("carry_on_third_person", "Mobs you carry with Carry On are in your arms in third person with Gravity Unbound.",
                    "carryon gravityunbound", "client.carryon.CarryRenderHelperSettleMixin", "camafy.carryOnThirdPerson", ""),
            p("carryon_on_ships", "Carry On 2.1.6 works on ships: blocks you set down face the right way, and what you drop when you are hit stays aboard.",
                    "carryon valkyrienskies", "carryon.PlacementHandlerShipMixin carryon.PickupHandlerShipMixin", "", ""),
            p("thirst_carry_on", "You can't drink by hand while you carry something with Carry On.",
                    "thirst", "thirst.DrinkByHandMessageCarryMixin thirst.DrinkByHandClientCarryMixin", "camafy.thirstCarryOn", ""),
            p("water_purity_by_place", "Rules for how clean the water is by dimension, biome and height. They are in config/camafy-waterpurity.json.",
                    "thirst", "thirst.WaterPurityPlaceMixin", "", ""),
            p("thirst_drink_reach", "The server only lets players drink from water within reach.",
                    "thirst", "thirst.DrinkByHandMessageReachMixin", "", ""),
            p("thirst_untagged_water", "Water buckets from creative mode, kits or shops no longer crash the server in a furnace.",
                    "thirst", "thirst.CookingRecipeUntaggedWaterMixin", "", ""),
            p("thirst_skyroot_bucket", "The Aether's Skyroot bucket keeps the purity of the water you scoop up with it.",
                    "thirst aether", "thirst.SkyrootBucketPurityMixin", "", ""),
            // ---- other mods ----
            p("cataclysm_dart_traps", "Dart traps don't shoot in chunks where darts can't move, so darts no longer pile up.",
                    "cataclysm", "cataclysm.", "camafy.cataclysmDartTraps", ""),
            p("throwing_disc_materials", "A startup script can make throwing discs from other materials.",
                    "throwing_disc", "throwingdisc.", "camafy.throwingDiscMaterials", ""),
            p("aether_dead_revival", "Players who die right after joining stay dead, so the Respawn button works.",
                    "aether", "aether.", "camafy.aetherDeadStayDead", ""),
            p("jade_locked_storage", "Jade doesn't show what is inside a container locked with Locks Reforged.",
                    "jade locks", "jade.", "camafy.jadeLockedStorage", ""),
            p("smooth_movement_tick_rate", "Mobs move at the right speed with Smooth Movement when you change the tick rate.",
                    "smoothmovement", "smoothmovement.SmoothMovementServerTimeMixin", "camafy.smoothMovementTickRate", ""),
            p("smooth_movement_pull", "Flying mobs no longer sink, and mobs on moons no longer drop too fast, with Smooth Movement on a lagging server.",
                    "smoothmovement", "smoothmovement.LivingEntityStretchedPullMixin", "camafy.smoothMovementPull", ""),
            p("smooth_movement_item_gravity", "Dropped items no longer fly off sideways under turned gravity with Smooth Movement.",
                    "smoothmovement gravityunbound", "client.smoothmovement.", "camafy.smoothMovementItemGravity", ""),
            p("smooth_movement_fast_ticks", "Mobs and players no longer lag behind with Smooth Movement when the server runs faster than normal.",
                    "smoothmovement", "", "camafy.smoothMovementFastTicks", ""),
            p("stream_splashes", "Splashes of Streams Reflowing no longer leave black squares in riverbeds.",
                    "streamsreflowing", "client.streamsreflowing.", "", ""),
            p("jei_delete_click", "In JEI's cheat mode, a click with an item on the cursor deletes it.",
                    "jei", "client.jei.CheatInputHandlerDeleteFirstMixin", "camafy.jeiDeleteClick", ""),
            p("petrolpark_jei_plugin", "JEI 15.75 starts with Petrolpark's Library 1.4 and shows its recipes.",
                    "petrolpark jei", "client.jei.ForgePluginFinderPetrolparkMixin", "camafy.petrolparkJeiPlugin", ""),
            p("jei_network_folder", "JEI's bookmarks are the same on every server of a network.",
                    "jei", "client.jei.ServerConfigPathNetworkMixin", "", ""),
            p("jei_faster_start", "JEI 15.75 starts faster and uses less memory.",
                    "jei", "client.jei.start.", "camafy.jeiFasterStart", ""),
            p("jei_background_start", "You can play while JEI 15.75 is still loading. Its recipes appear a few seconds later.",
                    "jei", "client.jei.beside.", "camafy.jeiBackgroundStart", ""),
            p("jer_loot_ahead", "Just Enough Resources loads its data while you connect, so the game doesn't stop for it later.",
                    "jeresources", "client.jer.", "camafy.jerLootAhead", ""),
            p("twilight_indicator_blend", "Twilight Forest's quest ram icon no longer makes the effect icons on the HUD look washed out.",
                    "twilightforest", "client.twilightforest.", "camafy.twilightIndicatorBlend", ""),
            p("spiffy_hud_order", "Spiffy HUD is drawn above the vignette with Spiffy x Gnetum.",
                    "spiffyxgnetum", "client.spiffyxgnetum.", "camafy.spiffyHudOrder", ""),
            p("spear_icons", "Spears of Backported Spears have one icon with Flerovium.",
                    "flerovium spears", "client.flerovium.", "camafy.spearIconRepair", ""),
            p("irons_mana_hud", "Iron's Spells' mana is shown as ten orbs above the hunger bar, as a ring or as a bar.",
                    "irons_spellbooks", "", "", ""),
            p("heracles_tutorial_off", "No \"Discover Quests\" message on a new install.",
                    "heracles", "client.heracles.", "camafy.heraclesTutorialOff", ""),
            p("nerb_recipe_collections", "Recipe books of other mods keep their recipes with Not Enough Recipe Book.",
                    "nerb", "client.nerb.", "camafy.nerbRecipeCollections", ""),
            p("stellar_view_skies", "Worlds without a sky of their own get a matching one with Stellar View.",
                    "stellarview", "client.stellarview.", "", ""),
            p("flywheel_far_plane", "Glass on Create contraptions is visible with VS Genesis.",
                    "flywheel", "client.flywheel.FlywheelSourcesFarPlaneMixin", "camafy.flywheelFarPlane", ""),
            p("flywheel_light_sections", "Flywheel updates light faster.",
                    "flywheel", "client.flywheel.FlywheelLightDataCollectorMixin client.flywheel.FlywheelLightStorageMixin", "", ""),
            p("propulsion_draws_once", "Create: Propulsion no longer has everything Flywheel shows drawn twice in every frame.",
                    "createpropulsion flywheel", "client.flywheel.FlywheelDrawStageGroupMixin client.flywheel.FlywheelDrawStagesMixin "
                            + "client.flywheel.FlywheelIndirectGroupsAccessor client.flywheel.PropulsionDrawStagesMixin", "camafy.propulsionDrawsOnce", ""),
            p("create_flywheels", "Create's flywheels store energy and run on after the power stops.",
                    "create", "create.FlywheelBlockEntityMixin create.GeneratingKineticBlockEntityFlywheelMixin create.RotationPropagatorFlywheelMixin "
                            + "create.RotationPropagatorAccessor", "", ""),
            p("create_smooth_speeds", "Create's turning parts no longer jump when their speed changes.",
                    "create", "client.create.", "", ""),
            p("worldedit_block_states", "WorldEdit 7.2.15 starts in packs with blocks that have thousands of states.",
                    "worldedit", "worldedit.", "camafy.worldEditBlockStates", ""),
            p("c2me_storage_wake", "Chunks no longer wait up to a second to load with C2ME 0.2.0-alpha.13.",
                    "c2me", "c2me.C2meStorageThreadWakeMixin", "", ""),
            p("c2me_chunk_saves", "Chunks keep their last changes, and their containers what is in them, with C2ME 0.2.0-alpha.13, which lost some while it saved chunks on other threads. The threads no longer lock each other up.",
                    "c2me", "c2me.ChunkMapReadAfterSaveMixin c2me.C2meStorageThreadOrderMixin c2me.C2meSaveChunkMixin c2me.C2meSaveTurnMixin "
                            + "c2me.ServerChunkCacheWhileSavingMixin c2me.ChunkHolderFinishedMixin c2me.BlockEntitySaveGuardMixin "
                            + "c2me.ChunkMapSaveStartMixin c2me.ChunkSerializerDraftMixin", "", ""),
            p("c2me_spare_time_saves", "C2ME 0.2.0-alpha.13 saves changed chunks in the server's spare time, as it means to, and no longer freezes the server there.",
                    "c2me", "c2me.ChunkMapSpareTimeSaveMixin c2me.LevelChunkFirstChangeMixin", "", ""),
            p("twilight_worldgen_threads", "Twilight Forest's labyrinths and towers no longer crash the server or get holes with C2ME.",
                    "twilightforest", "twilightforest.", "camafy.twilightWorldgenThreads", ""),
            p("fantasy_worlds", "Worlds made with Multiworld tick from the start and keep their data. /planet create needs this.",
                    "multiworld", "fantasy.FantasyWorldEventsMixin fantasy.RuntimeWorldDataMixin", "", ""),
            p("multiworld_list_per_save", "Multiworld only opens a world in the save it belongs to.",
                    "multiworld", "fantasy.MultiworldReopenPerSaveMixin", "", ""),
            p("multimine_guard", "Multimine only accepts digging within reach and at normal speed.",
                    "multimine", "multimineguard.", "camafy.multimineGuard", ""),
            p("pneumatic_tube_guard", "A pneumatic tube between a ship and the ground no longer freezes the game, and nobody can stop a server with one.",
                    "petrolpark", "petrolpark.", "camafy.pneumaticTubeGuard", ""),
            p("quark_crate_storage", "Quark's crates keep their items beside Locks Reforged and on Supplementaries' ropes, and machines no longer copy items out of them.",
                    "quark", "quark.", "", ""),
            p("locks_on_ships", "Locks Reforged no longer puts random locks on the filled chests of a ship that was just built or taken out of a garage.",
                    "locks valkyrienskies", "locks.", "", ""),
            p("fallingtrees_treechop", "Falling Trees 1.0 works with TreeChop: a tree is chopped through log by log and falls over at the last chop.",
                    "fallingtrees treechop", "fallingtrees.TreeFellerChopMixin fallingtrees.CommonConfigChopMixin fallingtrees.TreeWorldChopMixin "
                            + "fallingtrees.StructuresChopMixin fallingtrees.TreeRegistryChopMixin fallingtrees.TrunkGraphChopMixin", "", ""),
            p("fallingtrees_damage", "What a tree of Falling Trees 1.0 does to somebody counts as done by whoever felled it, so PvP rules and protected zones apply.",
                    "fallingtrees", "fallingtrees.TreeFellerNameMixin fallingtrees.TreeEntityDamageMixin", "", ""),
            p("multimine_digging", "Multimine and TreeChop work together without broken progress or leftover cracks.",
                    "multimine treechop", "digging.ServerPlayerGameModeDigAccessor client.digging.MultiPlayerGameModeFreshDigMixin client.digging.MultiMineClientRecordMixin",
                    "camafy.digSync", ""),
            p("backpack_nesting", "Useful Backpacks can't be put inside each other through a shulker box or a bundle.",
                    "usefulbackpacks", "usefulbackpacks.", "camafy.backpackNesting", ""),
            p("prone_view_pose", "Players who lie down with Go Prone aim where they look.",
                    "goprone", "client.PlayerModelPronePoseMixin", "camafy.proneLooksAlongTheView", ""),
            p("match_rule_hooks", "Minigames can turn off mechanics of other mods for a player, for example Carry On or Waystones.",
                    "carryon veinmining multimine waystones goprone combatroll pingwheel irons_spellbooks",
                    "carryon. veinmining. multimine. waystones. goprone. combatroll. pingwheel. ironsspellbooks.",
                    "camafy.carryOnRules camafy.veinMiningRules camafy.multimineRules camafy.waystonesRules camafy.goProneRules camafy.combatRollRules "
                            + "camafy.pingWheelRouting camafy.ironsSpellsAllies", "gamestart"),
            p("ping_wheel_circle", "Pings in the default channel only reach your party, faction, friends or team.",
                    "pingwheel", "pingwheel.ServerCorePingMixin", "camafy.pingWheelCircle", ""),
            p("ping_wheel_waypoints", "Pings show up on Xaero's Minimap and World Map.",
                    "pingwheel xaerominimap", "client.pingwheel.XaeroWorldPingMixin", "camafy.pingWaypoints", ""),
            p("ping_wheel_ships", "A ping on a ship moves with the ship.",
                    "pingwheel valkyrienskies", "pingships. client.pingships.", "camafy.pingsOnShips", ""),
            p("particular_breath_needs_air", "No cold breath where there is no air, such as in space.",
                    "particular", "client.particular.", "camafy.breathNeedsAir", ""),
            p("living_horizon_pack", "Living Horizon doesn't show hidden staff or the inventory of mounts.",
                    "livinghorizon", "livinghorizon.", "camafy.livingHorizonPack", ""),
            p("waystones_prices", "The Waystones menu shows the price of each trip.",
                    "waystones", "client.waystones.", "camafy.waystonesPrices", "camaeconomy"),
            p("champion_stages", "Champions are fewer and weaker near players at an early stage of Majrusz's Progressive Difficulty.",
                    "champions majruszsdifficulty", "", "camafy.championStages", ""),
            p("warzone_graves", "Other players can take part of the materials from a grave in the Warzone after a day of real time.",
                    "enigmaticgraves", "", "camafy.graveRules", ""),
            p("grave_finder_new_graves", "You only get a grave finder when your death made a grave.",
                    "enigmaticgraves", "enigmaticgraves.GraveFinderRespawnMixin", "", ""),
            p("world_border_far_plane", "The world border is visible with VS Genesis.",
                    "genesis", "client.worldborder.WorldBorderHeightMixin", "", ""),
            p("grave_tooltips", "Jade shows who owns a grave, how old it is and how to open it.",
                    "enigmaticgraves jade", "", "", ""),
            p("darkness_pinning", "Every player has the server's True Darkness settings.",
                    "darkness", "", "", ""),
            p("vanilla_backport_dry_foliage", "Vanilla Backport's leaf litter uses less memory.",
                    "vanillabackport", "client.vanillabackport.", "", ""),
            p("vanilla_backport_bundle_packets", "Bundles of Vanilla Backport no longer get players kicked for sending too many packets.",
                    "vanillabackport", "client.vbbundle.", "", ""),
            p("dimdoors_packet_direction", "Particles and effects of Dimensional Doors work on dedicated servers.",
                    "dimdoors", "dimdoors.", "camafy.dimdoorsPackets", ""),
            p("dimdoors_every_door", "Dimensional Doors copies every mod's doors, so a server and a client with other mod lists agree on them.",
                    "dimdoors", "doorcopies.", "", ""),
            p("panorama_screens_spin", "The panorama of Panorama Screens no longer spins fast after a pause in loading.",
                    "panorama_screens", "client.panoramascreens.PanoramaScreensRealTimeMixin", "", ""),
            p("panorama_wide_fov", "Panoramas aren't stretched on ultrawide screens.",
                    "minecraft fancymenu", "client.CubeMapWideFovMixin client.fancymenu.FancyMenuPanoramaWideFovMixin", "", ""),
            p("waterframes_links", "Players can only save links from allowed websites in WaterFrames blocks.",
                    "waterframes", "waterframes. client.waterframes.", "", ""),
            // ---- the game itself ----
            p("local_chat", "Chat only reaches players nearby. /ch switches to the shout, faction and team channels.",
                    "minecraft", "chat.", "camafy.chatRouting camafy.localChat", ""),
            p("chat_routing", "Lets minigames and other mods decide who gets a chat message.",
                    "minecraft", "chat.", "camafy.chatRouting", "gamestart camasocial camaessentials frontiers"),
            p("combat_logging", "Players who log out during a fight leave a body that others can kill. Some commands are blocked during fights.",
                    "minecraft", "combat.ArmorStandCombatBodyMixin combat.LivingEntityStayDeadMixin", "", ""),
            p("text_filters", "The chat filter also checks signs, books, name tags, waystones and claim names.",
                    "minecraft waystones openpartiesandclaims", "textfilter.", "", "camasocial"),
            p("kill_credit", "Kills with lava, fire, TNT, traps and falling blocks count for the player who caused them.",
                    "minecraft", "blame.", "camafy.killCredit", "gamestart"),
            p("ore_rates", "Makes chosen ores more or less common in new chunks. The rates are in config/camafy-oregen.json.",
                    "minecraft", "worldgen.PlacedFeatureOreRateMixin worldgen.ConfiguredFeatureOreRateMixin", "camafy.oreRates", ""),
            p("team_voice", "A key to talk only to your faction or team in Simple Voice Chat.",
                    "voicechat", "client.voicechat.", "camafy.teamVoice", "gamestart"),
            p("liquid_coatings", "Players, mobs and ships stay wet or covered in a liquid for a while.",
                    "minecraft", "client.DripLandColourMixin", "", "flowfun"),
            p("herd_panic", "When one animal of a herd is hurt, the whole herd runs away.",
                    "minecraft", "", "", ""),
            p("herd_fight_back", "A hurt herd animal sometimes attacks instead of running.",
                    "minecraft", "", "", ""),
            p("herd_baby_carry", "Picking up a baby animal with Carry On makes the adults beside it attack. The rest of the herd runs.",
                    "carryon", "", "camafy.herdBabyCarry", ""),
            p("dimension_tickets", "New portals to the Nether, Aether, Undergarden and Twilight Forest need a ticket item. Set it in config/camafy-portals.json first.",
                    "minecraft aether undergarden twilightforest", "", "camafy.dimensionTickets", ""),
            p("summon_multiples", "/summon can create several mobs at once, for example pig*12 or zombie,spider*5.",
                    "minecraft", "command.ResourceArgumentSummonMixin", "", ""),
            p("refused_use_resync", "An item comes back to your hand at once when the server doesn't let you use or place it.",
                    "minecraft", "interact.RefusedUsePacketMixin", "", ""),
            p("sift_time_names", "Removes The Sift's tides from /time set and its suggestions.",
                    "the_sift", "", "", ""),
            p("enchant_command", "/enchant can change and remove enchantments and set levels up to 255.",
                    "minecraft", "", "camafy.enchantCommand", ""),
            p("generated_waystones", "Waystones in structures of other mods can't be broken if Waystones protects generated ones.",
                    "waystones", "waystonesgen.", "camafy.generatedWaystones", ""),
            p("multiworld_wand_staff", "Only staff can use Multiworld's portal wand, so chopping with a wooden axe shows no messages.",
                    "multiworld", "multiworld.", "camafy.multiworldWandStaffOnly", ""),
            p("camera_fluid_cache", "The game checks only once per frame which liquid the camera is in.",
                    "minecraft", "client.camera.", "camafy.fluidInCameraOncePerFrame", ""),
            p("skin_lookup_retries", "A skin that failed to load is tried again.",
                    "minecraft", "", "", ""),
            p("loading_error_screen", "Forge's error screen is shown when a mod fails to load.",
                    "forge", "client.MinecraftLoadingFailureMixin", "", ""),
            p("tab_list_rule", "The player list stays closed in singleplayer when there are player NPCs.",
                    "forge", "client.npc.ForgeGuiTabListMixin", "camafy.tabListCountsListedPlayers", "camafynpcs"),
            p("login_read_repair", "Fixes a rare \"Timed out\" while joining a server.",
                    "minecraft", "network.ConnectionReadRepairMixin", "camafy.loginReadRepair", ""),
            p("rate_limit_by_clock", "Players aren't kicked for too many packets after the server froze.",
                    "minecraft", "network.ConnectionRateClockMixin", "", ""),
            p("join_timeout_grace", "Players who are still loading after joining get more time before they time out.",
                    "minecraft", "network.ServerJoinTimeoutGraceMixin", "", ""),
            p("serverbound_limits", "Limits how much data a client can send to the server.",
                    "minecraft", "network.ServerConnectionListenerLimitsMixin", "", ""),
            p("watchdog_stuck_tick_only", "The watchdog only stops the server when a single tick is stuck, not after many slow ticks.",
                    "minecraft", "watchdog.", "", ""),
            p("client_worlds_released", "Valkyrien Skies, Point Blank and Sound Physics Perfected no longer keep worlds in memory after you leave them.",
                    "valkyrienskies pointblank sound_physics_perfected", "vs.EntitySectionStorageShipLoadMixin vs.SeamlessChunksManagerListenersMixin", "camafy.clientWorldsReleased", ""),
            p("mob_equipment", "Rules for the armor and items mobs spawn with. They are in config/camafy-mobequipment.json.",
                    "minecraft", "mobequipment.", "", ""),
            p("item_stats", "Staff can change the stats of weapons, tools and armor in the game with /itemstats.",
                    "minecraft", "itemstats.", "", ""),
            p("dyed_portals", "Creative players and staff can dye Nether portals.",
                    "minecraft colorful_lighting", "client.PortalParticleDyeMixin client.PortalOverlayDyeMixin", "", ""),
            p("bedrock_fog", "Dark fog near the bottom of the world, as in old versions of the game.",
                    "minecraft", "client.LevelRendererBedrockSkyMixin", "camafy.bedrockFogEase", ""),
            p("login_protection", "Players can't be hurt for a short time after joining or changing dimension. It ends when they move or act.",
                    "minecraft", "", "", ""),
            p("pointblank_shown_guns", "Point Blank's guns are visible in item frames, on armor stands and in the hands of mobs.",
                    "pointblank", "client.pointblank.", "camafy.pointBlankShownGuns", ""),
            p("pointblank_player_look", "Other players with a Point Blank gun look where they aim.",
                    "pointblank playeranimator", "client.pointblankpose.", "camafy.pointBlankPlayerLook", "camafynpcs"),
            p("pointblank_frame_guns", "Point Blank's guns can be put into item frames.",
                    "pointblank", "", "camafy.pointBlankFrameGuns", ""),
            // ---- chat and text boxes (0.1.143) ----
            p("emoji_shortcodes", "Modern UI's emoji codes such as :fire: work in every text box, not only in the chat.",
                    "modernui", "client.emoji.", "camafy.emojiShortcodes", ""),
            p("cursor_shapes", "The mouse cursor changes over text fields, buttons and links.",
                    "minecraft", "client.cursor.", "camafy.cursorShapes", ""),
            p("text_selection", "You can select text with the mouse in text boxes.",
                    "minecraft", "client.text.", "camafy.textSelection", ""),
            p("chat_history", "The chat keeps more messages to scroll back through.",
                    "minecraft", "client.chat.ChatComponentHistoryMixin", "camafy.chatHistory", ""),
            p("chat_smooth_scroll", "The chat scrolls smoothly.",
                    "minecraft", "client.chat.ChatComponentSmoothScrollMixin", "camafy.chatSmoothScroll", ""),
            p("chat_tabs", "On servers with chat channels, the chat has a tab for each one with a count of unread messages.",
                    "minecraft", "client.chattabs.", "camafy.chatTabs", ""),
            p("chat_shares_local", "Items you share in chat with Quark only reach the players who can read your chat.",
                    "quark", "chatshare. client.chattabs.QuarkShareItemTabsMixin", "camafy.chatSharesLocal", ""),
            p("emoji_presentation", "All emoji have color with Modern UI.",
                    "modernui", "client.emojipresentation.", "camafy.emojiPresentation", ""),
            p("update_notices_hidden", "Hides chat messages from mods about new versions. The list is in camafy-client.toml.",
                    "minecraft", "client.updatenotice.ChatComponentUpdateNoticeMixin", "camafy.hideUpdateNotices", ""),
            p("chat_control", "Staff can clear, turn off and slow down the chat with /chat.",
                    "minecraft", "", "", ""),
            // ---- the in-game browser (0.1.147) ----
            p("browser_links", "Web links open in a browser inside the game. Payment and login pages still open in your normal browser.",
                    "rinku", "client.browser.", "camafy.browserLinks", ""),
            p("rinku_downloads", "Downloads in the in-game browser are blocked, because they crash the game.",
                    "rinku", "", "camafy.rinkuDownloads", ""));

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

    /** Every patch, in the order {@code docs/PATCHES.md} lists them. */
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
