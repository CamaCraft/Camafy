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
            p("ship_placement_rotation", "An item used on a ship's block reads the player's facing in the ship's frame, so Vanilla Backport's cushions, Supplementaries' sign posts and hat stands and anything else placed by the player's yaw face the way the player does on a turned ship.",
                    "valkyrienskies", "vs.UseOnContextShipRotationMixin", "", ""),
            p("ship_cushions", "Vanilla Backport's cushions put on a ship stay on its deck: kept with the ship's blocks as Valkyrien Skies keeps item frames and seats, they move and turn with it, are sat on there, are saved with it, go into the garage and between worlds with it, and come along when the blocks they rest on are assembled into a ship (more entity types through #camafy:ship_furniture); whoever sits on a seat kept with a ship (a cushion, a Create seat) is seated on it again when VS Genesis takes the ship between a planet and space.",
                    "valkyrienskies vanillabackport genesis", "genesis.GenesisShipyardFacingMixin", "", ""),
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
                    "valkyrienskies", "vs.BlockStateInfoWeightlessMixin vs.ShipTeleportSpeedMixin", "", ""),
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
            p("space_suit_air", "A body in a whole space suit that gives air does not drown: under water or in any liquid it would drown in, the suit's air keeps its air bar full (on the player's screen too) and fills it again; an Ad Astra suit gives air while its tank holds oxygen and draws on the tank at Ad Astra's own rate, a suit without a tank (VS Genesis') always does. Full Stop's thin air, vacuum and deep-water drain ask the same rule (SpaceSuits.suppliesAir).",
                    "minecraft", "", "", ""),
            p("body_landing", "VS Genesis: entities that fall onto a body in space land on its world.",
                    "genesis", "", "", ""),
            p("genesis_riders", "VS Genesis: whoever stands on a ship travelling between a planet and space arrives on its deck at their own spot with the ship's motion (several players at once), instead of being thrown by the ship's jump between the worlds.",
                    "genesis", "", "camafy.genesisRiders", ""),
            p("ad_astra_genesis", "Ad Astra's rockets reach VS Genesis' bodies, and its orbits and planets lead into Genesis' worlds (the default worlds.redirectedDimensions).",
                    "ad_astra genesis", "", "", ""),
            p("genesis_willow_planks", "VS Genesis' Withering Willow planks get a texture, so other mods' blocks of that wood (Every Compat, Supplementaries) have one.",
                    "genesis", "", "camafy.genesisWillowPlanks", ""),
            p("genesis_sleep_morning", "VS Genesis: a night slept through ends at the sunrise of the world slept in, the overworld too (vanilla wakes at the next whole day of the clock, which Genesis' Earth drifts from: on a server some months old that fell at dusk, and night came again soon after).",
                    "genesis", "", "camafy.genesisSleepMorning", ""),
            // ---- seasons and Distant Horizons ----
            p("serene_seasons_clock", "Serene Seasons counted and driven by Camafy's one season clock (right under VS Genesis' sky clock), its weather timers left to the local weather.",
                    "sereneseasons", "sereneseasons. client.sereneseasons.", "camafy.driveSereneSeasons camafy.sereneSeasonsClientDrive", "moreweathers"),
            p("serene_seasons_color_cache", "Serene Seasons' grass and foliage colours cached per biome, colour and season.",
                    "sereneseasons", "", "", ""),
            p("out_of_season_bone_meal", "Bone meal that Serene Seasons refuses on a crop out of season tells the player so in the action bar, with the seasons the crop grows in (it was used up without a word).",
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
            p("dh_tint_blocks", "A block colour that looks at the blocks round it (the Aether's for grass and ferns) gets them from Distant Horizons' own LOD data: DH 3.4 asked the client's level from a worker thread, and one failed read left that block grey on every LOD until the game was restarted.",
                    "distanthorizons", "client.distanthorizons.DhTintWithoutLevelBlocksMixin client.distanthorizons.DhTintLevelBlocksMixin", "camafy.dhTintBlocks", ""),
            p("dh_lod_columns", "What floats stays floating on Distant Horizons' LODs: a column with more vertical slices than DH 3.4 draws lost them by stretching the lowest floating slice down to the ground (a column of leaves under a giant tree's crown); it gives up its plants and smallest scraps instead.",
                    "distanthorizons", "client.distanthorizons.DhReducingListColumnsMixin", "camafy.dhLodColumns camafy.dhLodColumnGap", ""),
            p("dh_weather_fog_terrain", "In a weather's fog with Distant Horizons nothing past the fog shows through it: Embeddium draws the chunks out to the render distance (its fog occlusion left a band with no terrain before the LODs), and the LODs fog to the frame's fog colour.",
                    "distanthorizons embeddium", "client.embeddium.EmbeddiumWeatherFogOcclusionMixin", "", ""),
            p("effect_fog_terrain", "Under darkness and blindness Embeddium draws the chunks past the effect's fog, whole in the fog's colour as the game does, instead of leaving out every chunk past it: what lay behind them (Distant Horizons' LODs) showed through the walls of a large cave, and the chunks left out came back late, with holes, when the effect ran out.",
                    "embeddium", "client.embeddium.EmbeddiumEffectFogOcclusionMixin", "", ""),
            p("effect_sky_hidden", "Under darkness and blindness no sky is drawn, a dimension's own sky renderer included, as the game draws none of its own: VS Genesis' planets drew their day sky, the ground below the horizon and its clouds behind a darkness fog that had turned everything else black and showed in front of near blocks: near walls went see-through to a sunlit plain and clouds while a warden's darkness came on, and the foot of a room's walls stayed green.",
                    "minecraft", "client.LevelRendererEffectSkyMixin", "", ""),
            p("chunksfadein_dh", "Chunks Fade In 3.0.25's Distant Horizons support repaired for DH 3.3 and 3.4 (as shipped it crashes either at startup); on DH 3.4 Camafy does its LOD renderer, LOD section and SSAO parts itself. Chunks Fade In 3.0.30 supports DH 3.4 on its own, and the patch stands aside for it.",
                    "chunksfadein", "client.chunksfadein. client.distanthorizons.chunksfadein.",
                    "camafy.chunksFadeInDhStandDown camafy.chunksFadeInDhRepair", ""),
            p("chunksfadein_lod_uniform", "Chunks Fade In's per-LOD fade value goes only to Distant Horizons' own LOD program: where another program draws the LODs (Colorful Lighting's colored LODs, a shader pack's) every LOD buffer raised an OpenGL error that DH parsed, half the frame rate with DH's LODs in view.",
                    "chunksfadein", "client.distanthorizons.DhMetaRendererFrameProgramMixin",
                    "camafy.chunksFadeInLodUniformsOnDhProgramOnly", ""),
            p("renderscale_gui_scale", "RenderScale keeps the fraction of the GUI scale: it cast the GUI scale to a whole number even while not scaling, so with a fractional GUI scale (Modern UI's) every menu and the HUD were drawn smaller and toward the top left of where they were laid out, and the mouse met buttons below and to the right of where they were drawn.",
                    "renderscale", "client.renderscale.RenderScaleGuiScaleMixin", "camafy.renderScaleGuiScale", ""),
            p("renderscale_opaque_copy", "RenderScale's finished picture replaces the last one: it was copied to the screen with blending left as it was found, so after something that leaves it on (VMod's physgun beam) every see-through part of the sky showed the frames before: trails in the sky while a ship was held.",
                    "renderscale", "client.renderscale.RenderScaleCopyMixin", "camafy.renderScaleOpaqueCopy", ""),
            p("zpl_server_ponder", "Zero Point Labs 1.5.0's Ponder mixin is left out on a dedicated server, where it names a client-only class and stopped every Clockwork heat node's tick (gas thrusters, ducts).",
                    "zpl", "", "", ""),
            p("zps_flames_wait_for_no_chunk", "Zero Point Systems 2.7.1 looks at its tracked flames and rooms only in chunks that are there: once a second it read the block of every flame it tracks, and a flame in a chunk still loading or being generated (beside a player exploring new land) made the server wait for that chunk, up to a fifth of the server's time and ticks of several seconds.",
                    "zps", "zps.ZpsRoomManagerChunkWaitMixin", "", ""),
            // ---- weather compat ----
            p("particle_rain_local_weather", "Particle Rain and Pretty Rain show rain or snow by the local weather, not the biome.",
                    "particlerain", "client.weather.ParticleRainPrecipitationMixin client.weather.PrettyRainPrecipitationMixin",
                    "camafy.particleRainFollowsLocalWeather", "moreweathers"),
            p("particle_rain_sprites", "Particle Rain 4.0's heavy rain and snow sprites start transparent instead of with leftover memory.",
                    "particlerain", "client.particlerain.", "camafy.particleRainSpriteMemory", ""),
            p("particle_rain_weather_pass", "Particle Rain 4.0.4's cancel of the whole weather pass is taken out: the local weather's sheets and the dimensions' weather renderers still draw, vanilla's rain and snow stay off.",
                    "particlerain", "", "camafy.particleRainWeatherPass", "moreweathers"),
            p("particle_rain_local_rain", "Particle Rain's drops are the rain round a weather cell: where it has the game's own rain or snow turned off, Camafy no longer draws the game's sheet of that kind round a cell beside them (two rains at once: a straight grey one and Particle Rain's, blown by its wind and tinted by the biome's water), nor the game's splashes where Particle Rain has them off; its drops and flakes thin out with the local rain and give way where a weather draws a rain of its own (acid rain, hail).",
                    "particlerain", "client.weather.ParticleRainLocalRainMixin", "camafy.particleRainLocalRain", "moreweathers"),
            p("lightning_blend", "Lightning is drawn additive, as the game means it: after another mod's shader without a blend mode (VS Genesis' planets, Wakes, The Sift, Clockwork) the lightning shader's own blend mode put the plain see-through blend over its render type's, and bolts were drawn dark grey against the sky.",
                    "minecraft", "client.weather.ShaderInstanceLightningBlendMixin client.weather.BlendModeAccessor", "", ""),
            p("flash_under_clouds", "Lightning lights the world only for those under the clouds: over them the game's sky flash lit every chunk and every Distant Horizons LOD to full daylight at night, far from the storm; the bolts and the glow in the clouds still show.",
                    "minecraft", "client.weather.ClientLevelFlashUnderCloudsMixin", "", ""),
            p("thirst_local_rain", "Thirst Was Taken's rain drinking follows the local weather.",
                    "thirst", "thirst.PlayerThirstRainMixin", "", "moreweathers"),
            p("carry_on_third_person", "Carry On 2.1 with Gravity Unbound: a carried mob is drawn in the carrier's arms in third person (Carry On zeroes its copy's old position and Gravity Unbound's ship-ride shift then moved it by minus its own place, far above and behind the camera).",
                    "carryon gravityunbound", "client.carryon.CarryRenderHelperSettleMixin", "camafy.carryOnThirdPerson", ""),
            p("thirst_carry_on", "Thirst Was Taken: a player carrying a block or a mob with Carry On doesn't drink water by hand (both arms are full).",
                    "thirst", "thirst.DrinkByHandMessageCarryMixin thirst.DrinkByHandClientCarryMixin", "camafy.thirstCarryOn", ""),
            p("water_purity_by_place", "Thirst Was Taken: the purity of the world's water follows rules by dimension, dimension kind, biome, biome tag and height (config/camafy-waterpurity.json; the first rule that fits decides, without one the mod does; /waterpurity). Water already in a bottle, bucket, tank or cauldron keeps its purity.",
                    "thirst", "thirst.WaterPurityPlaceMixin", "", ""),
            p("thirst_drink_reach", "Thirst Was Taken: the server drinks water by hand only at a block that is loaded and within the player's reach (its drink message named any block, and the server read it with a loading call).",
                    "thirst", "thirst.DrinkByHandMessageReachMixin", "", ""),
            p("thirst_untagged_water", "Thirst Was Taken: a water bucket or water bowl without any tag (from creative mode, a kit, a shop, another mod's recipe) in a furnace, smoker or campfire is read as the mod's default purity; the mod's own check threw a NullPointerException in the furnace's tick, which stops the server at every start while the item lies there.",
                    "thirst", "thirst.CookingRecipeUntaggedWaterMixin", "", ""),
            p("thirst_skyroot_bucket", "Thirst Was Taken with the Aether: a Skyroot bucket keeps the purity of the water it scoops, as a vanilla bucket does (it carried none, so dirty water poured from it into a cauldron came out clean), and the Skyroot water bucket counts as one of the mod's water containers (tooltip, cauldrons; this half only with thirst_untagged_water on).",
                    "thirst aether", "thirst.SkyrootBucketPurityMixin", "", ""),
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
            p("smooth_movement_fast_ticks", "Smooth Movement draws mobs and other players in step while the server ticks faster than 20 a second (/tick rate above 20, /tick sprint): its client took the server's packets, which come sooner then, for a sign of a server ten times too slow and drew every mob and player gliding up to a second and a half behind, floating over steps and through jumps.",
                    "smoothmovement", "", "camafy.smoothMovementFastTicks", ""),
            p("stream_splashes", "Streams Reflowing's splash particles end when they fall into a solid block (no black squares in riverbeds; 2.14 by its particle class, 2.17 by its particle type).",
                    "streamsreflowing", "client.streamsreflowing.", "", ""),
            p("jei_delete_click", "JEI 15: a click with an item on the cursor deletes it in cheat mode instead of giving another.",
                    "jei", "client.jei.CheatInputHandlerDeleteFirstMixin", "camafy.jeiDeleteClick", ""),
            p("petrolpark_jei_plugin", "Petrolpark's Library 1.4 with JEI 15.75: its JEI mixin, which no longer fits JEI and stopped it from starting (and the game with it), is left out, and its JEI plugin (Petrol's Parts' categories) is handed to JEI with the others.",
                    "petrolpark jei", "client.jei.ForgePluginFinderPetrolparkMixin", "camafy.petrolparkJeiPlugin", ""),
            p("jei_network_folder", "JEI keeps bookmarks and lookup history in the folder of the server list's entry the player joined by, for every server of a network the player moves between without leaving (CamaCraft Networking), so bookmarks made on any of them are still there after a relog; once, the bookmarks JEI wrote into the network's other folders are added to it. Singleplayer, Realms and plain servers are as before.",
                    "jei", "client.jei.ServerConfigPathNetworkMixin", "", ""),
            p("jei_faster_start", "JEI 15.75 starts sooner after a join and keeps far less in memory, with the same items and recipes: equal tags of its ingredients are one object (Iron's Spells' arcane anvil alone made 2.7 million, about 700 MB), its brewing recipes find each other by their id instead of by reading all of them, its grindstone works a recipe out once instead of five times, and Iron's writes each spell's tag once instead of once per item.",
                    "jei", "client.jei.start.", "camafy.jeiFasterStart", ""),
            p("jei_background_start", "The player is in the world while JEI 15.75 still starts, instead of in front of a loading screen that stands still for it: JEI's start gets a turn at the end of each frame and does its work in the same order as always, never at the same time as the game. Its list and recipes are there some seconds later (inventories say so meanwhile).",
                    "jei", "client.jei.beside.", "camafy.jeiBackgroundStart", ""),
            p("jer_loot_ahead", "Just Enough Resources reads every mod's loot tables while the client connects to a server, on the worker threads, instead of stopping the game for it in the middle of JEI's start.",
                    "jeresources", "client.jer.", "camafy.jerLootAhead", ""),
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
            p("worldedit_block_states", "WorldEdit 7.2.15 starts in a pack whose blocks have thousands of states: it made a map and a table for every state of every block as the server started, which filled the heap or ran past the watchdog's minute; a block's states are one compact grid instead.",
                    "worldedit", "worldedit.", "camafy.worldEditBlockStates", ""),
            p("c2me_storage_wake", "C2ME 0.2.0-alpha.13's storage thread is woken after every request (chunks no longer wait up to a second).",
                    "c2me", "c2me.", "", ""),
            p("twilight_worldgen_threads", "Twilight Forest 4.3.2508 generated on C2ME's parallel threads: a labyrinth's maze is laid one chunk at a time (two chunks drew from its one random at once and the server stopped with \"Accessing LegacyRandomSource from multiple threads\"), and each thread gets its own stone picker for lich towers and strongholds (no holes in their walls).",
                    "twilightforest", "twilightforest.", "camafy.twilightWorldgenThreads", ""),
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
            p("ping_wheel_waypoints", "Ping Wheel's pings are waypoints on Xaero's minimap and World Map for as long as their marker shows: named after the player who pinged, in their team's colour, moving with a pinged mob; Xaero draws no second mark in the world and saves nothing.",
                    "pingwheel xaerominimap", "client.pingwheel.XaeroWorldPingMixin", "camafy.pingWaypoints", ""),
            p("ping_wheel_ships", "Ping Wheel: a ping on a Valkyrien Skies ship stays on the block it was put on and moves and turns with the ship, for everyone who has the ship loaded.",
                    "pingwheel valkyrienskies", "pingships. client.pingships.", "camafy.pingsOnShips", ""),
            p("particular_breath_needs_air", "Particular: cold breath only as far as there is air for it: none in space or on the Moon, less and less above the clouds where Full Stop's air thins.",
                    "particular", "client.particular.", "camafy.breathNeedsAir", ""),
            p("living_horizon_pack", "Living Horizon (players drawn past the entity range): a vanished player is left out, and a mount is sent without its inventory, owner and other saved data.",
                    "livinghorizon", "livinghorizon.", "camafy.livingHorizonPack", ""),
            p("waystones_prices", "Waystones' list shows the price of each trip, as the server's economy priced it.",
                    "waystones", "client.waystones.", "camafy.waystonesPrices", "camaeconomy"),
            p("champion_stages", "Champions makes champions by the nearest player's Majrusz's Progressive Difficulty stage.",
                    "champions majruszsdifficulty", "", "camafy.championStages", ""),
            p("warzone_graves", "Enigmatic Graves: a grave in CamaCraft Frontiers' Warzone can be robbed of part of its materials after a day.",
                    "enigmaticgraves", "", "camafy.graveRules", ""),
            p("grave_finder_new_graves", "Enigmatic Graves gives a grave finder after a respawn only when that death made a grave: with keepInventory on, after a match's own death or a death whose items another mod took, it handed out a finder to an old, often emptied grave.",
                    "enigmaticgraves", "enigmaticgraves.GraveFinderRespawnMixin", "", ""),
            p("world_border_far_plane", "The game's world border is drawn with VS Genesis: its walls reached to the far plane's distance above and below the camera, which Genesis makes infinite, so they were never seen (only the red vignette near them).",
                    "genesis", "client.worldborder.WorldBorderHeightMixin", "", ""),
            p("grave_tooltips", "Jade shows whose an Enigmatic Graves grave is (your grave, or the owner's name), how old it is, how to get the items back (right-click it or sneak onto it; only the owner can) and, in CamaCraft Frontiers' Warzone, when it can be robbed.",
                    "enigmaticgraves jade", "", "", ""),
            p("darkness_pinning", "True Darkness's settings held to the server's on every client while connected.",
                    "darkness", "", "", ""),
            p("vanilla_backport_dry_foliage", "Vanilla Backport's leaf litter takes its dry foliage colour without a new tint cache per block (each left a kilobyte behind in the chunk builder that drew it).",
                    "vanillabackport", "client.vanillabackport.", "", ""),
            p("vanilla_backport_bundle_packets", "Vanilla Backport's bundles tell the server 'nothing selected' only for a bundle that had an item selected, once, when the cursor leaves it, instead of once a frame for every bundle shown in a menu and not pointed at (with a few bundles in a chest, or the creative menu's bundles, the client sent thousands of packets a second and the server kicked it for the packet rate).",
                    "vanillabackport", "client.vbbundle.", "", ""),
            p("dimdoors_packet_direction", "Dimensional Doors' clientbound packets (the Monoliths' particles, pocket syncs, Limbo's decay cracks, item slot updates) are sent from a dedicated server instead of failing with an error line each.",
                    "dimdoors", "dimdoors.", "camafy.dimdoorsPackets", ""),
            p("panorama_screens_spin", "Panorama Screens' panorama turns by the real time between frames: no fast spin on a loading screen after a stall (it added the last full frame's timer delta again on every loading frame).",
                    "panorama_screens", "client.panoramascreens.PanoramaScreensRealTimeMixin", "", ""),
            p("panorama_wide_fov", "Panoramas (the game's, Panorama Screens' and FancyMenu's) keep their 16:9 width on a wider screen: an ultrawide monitor sees the 16:9 view with its top and bottom cut off, not corners stretched into streaks with the cube's seams showing.",
                    "minecraft fancymenu", "client.CubeMapWideFovMixin client.fancymenu.FancyMenuPanoramaWideFovMixin", "", ""),
            p("waterframes_links", "WaterFrames 3: the server keeps a list of the sites frames, TVs and projectors may show ([waterframes] in camafy-common.toml: WaterFrames 2's 34 sites by default, a site covering its subdomains; blacklistMode refuses the listed sites instead). A new link from another site, a local file or anything without a website is refused when a player saves it (the screen's link, every playlist entry, from the block or a bound remote, /waterframes edit): the block keeps its old link and the player is told; the URL box shows such a link as not allowed. Staff with camafy.waterframes.anylink (operators) may save any link; links already on blocks are left alone.",
                    "waterframes", "waterframes. client.waterframes.", "", ""),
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
            p("herd_baby_carry", "A baby herd animal picked up with Carry On counts as an attack on it by the player: the adults of its herd beside it turn on the player, the rest of the herd runs (config/camafy-herds.json, fightBack.babyTaken).",
                    "carryon", "", "camafy.herdBabyCarry", ""),
            p("dimension_tickets", "One item is the ticket to other dimensions (config/camafy-portals.json; nothing until the file names a ticket): fire in a Nether frame, water in an Aether frame and the Undergarden's own item open no portal by themselves; the ticket used on the prepared frame (the fire, the frame beside the water, the Undergarden's frame, the Twilight Forest's pool) opens it and is used up. Free in the dimensions the file lists (by default all but the overworld kind), where a flint and steel also lights an Undergarden frame or a Twilight pool, so a broken return portal keeps nobody; creative players need no ticket; portals that exist are never touched.",
                    "minecraft aether undergarden twilightforest", "", "camafy.dimensionTickets", ""),
            p("summon_multiples", "/summon takes a count and lists (pig 12, zombie,spider 5).",
                    "minecraft", "command.ResourceArgumentSummonMixin", "", ""),
            p("refused_use_resync", "A block placed or an item used where the server refuses it (another player's claim, spawn protection) is put back in the player's hand at once, instead of looking used up until the slot is clicked.",
                    "minecraft", "interact.RefusedUsePacketMixin", "", ""),
            p("sift_time_names", "The Sift's tides (thrive_tide, flow_tide, endure_tide) are taken out of /time set and its suggestions; the tides and The Sift's beds keep working.",
                    "the_sift", "", "", ""),
            p("enchant_command", "/enchant sets an enchantment's level on the held item instead of only adding one: level 0 takes it off (from an enchanted book's stored enchantments too), any other level replaces the level there, higher or lower; adding a new one still checks that the item takes it and nothing on it excludes it; any level up to 255 is taken, past the enchantment's own maximum (a max_level rule of the enchantment rules that lowers it still holds); suggestions for the level run from 0 to its maximum; each change is said (added, changed from one level to another, removed, already so, had none).",
                    "minecraft", "", "camafy.enchantCommand", ""),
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
            p("watchdog_stuck_tick_only", "A dedicated server's watchdog stops it only when one tick has run for max-tick-time: it measures from the start of the tick in hand when the server is behind its schedule, so many slow ticks in a row are no longer reported as one tick of 60 seconds (a tick that never ends is stopped as before).",
                    "minecraft", "watchdog.", "", ""),
            p("client_worlds_released", "A world the client leaves is let go: Valkyrien Skies' client listeners, Point Blank's recipe memos and Sound Physics Perfected's sound maps kept every world left reachable.",
                    "valkyrienskies pointblank sound_physics_perfected", "vs.EntitySectionStorageShipLoadMixin vs.SeamlessChunksManagerListenersMixin", "camafy.clientWorldsReleased", ""),
            p("mob_equipment", "Staff deny or replace the items and armour mobs spawn with (config/camafy-mobequipment.json: per item id, tag or pattern, mob, slot and dimension, a chance), applied once as each mob's spawn is finalized; the pack replaces Caverns and Chasms' copper gear with Vanilla Backport's.",
                    "minecraft", "mobequipment.", "", ""),
            p("item_stats", "Staff change a tool's, weapon's or armour piece's values while the server runs (/itemstats: attack damage, speed and knockback, armour, toughness, knockback resistance, durability, mining speed and level, enchantability; per item, tag or id pattern; config/camafy-itemstats.json), and every client's tooltips follow.",
                    "minecraft", "itemstats.", "", ""),
            p("dyed_portals", "Nether portals can be dyed: a creative player, or staff with camafy.portal.dye, right-clicks one with a dye and the whole portal takes its colour (sneaking clears it); every client with Camafy sees it, particles too, the swirl over the screen of a player standing in it, and with Colorful Lighting 2.14.4 or newer its light.",
                    "minecraft colorful_lighting", "client.PortalParticleDyeMixin client.PortalOverlayDyeMixin", "", ""),
            p("bedrock_fog", "Bedrock fog: deep down near the bottom of an overworld-kind world, away from the sky light, a dark fog closes the view in, as the old void fog did (from about 28 blocks above the bottom to some 11 standing on the bedrock; not in creative or spectator; Distant Horizons' LODs close in with it). The sky closes in with it and is not drawn once the fog is whole, as under blindness, so no bright sky shows past the fog in a large cave. It comes and goes over about a second from the eye as drawn, never in a step (a jump across its line moves it by small steps), and the sky's sun, moon and stars fade with it before the sky is left out. Client option render.bedrockFog.",
                    "minecraft", "client.LevelRendererBedrockSkyMixin", "camafy.bedrockFogEase", ""),
            p("login_protection", "A player who logs in (a network's server hop too) or changes dimension can't be hurt, targeted by mobs or knocked back until they are in control: until they act, press a movement key, walk off or stand idle with the world drawn, at most maxSeconds ([loginProtection]).",
                    "minecraft", "", "", ""),
            p("pointblank_shown_guns", "Point Blank 2.2's guns and grenades are drawn where no player holds them: on a pedestal (Supplementaries', Iron's Spells'), in an item frame, on an armor stand, in a mob's or an NPC's hand (Point Blank drew them only for a player and left them invisible there).",
                    "pointblank", "client.pointblank.", "camafy.pointBlankShownGuns", ""),
            p("pointblank_player_look", "Players holding a Point Blank 2.2 gun (other players, player NPCs) are drawn looking where they look, whatever this client's player holds: with Player Animator, Point Blank put the view's pitch and yaw back on a gun holder's head and arms only while the local player held a gun and no screen was open, so otherwise every gun holder's head pointed along its body, level.",
                    "pointblank playeranimator", "client.pointblankpose.", "camafy.pointBlankPlayerLook", "camafynpcs"),
            p("pointblank_frame_guns", "A Point Blank 2.2 gun or grenade goes into an item frame: a right click with one on an empty frame (a glow frame, a frame on a ship) puts it in as any item goes in, with its ammunition and attachments, and nothing is fired. Point Blank took every right click while a gun was held for its aim, so the click never reached the frame. A frame that already holds something is left to Point Blank (a right click there aims).",
                    "pointblank", "", "camafy.pointBlankFrameGuns", ""),
            // ---- chat and text boxes (0.1.143) ----
            p("emoji_shortcodes", "Modern UI's emoji shortcodes (:fire:, :heart:) work in every text box, not only the chat box: an anvil's name (Easy Anvils' too, and its name tag editor), signs, books, server screens, waypoint and waystone names, and in the chat box the message text of a command (/msg, /r, /p, /me, a report's reason), with Modern UI's completions there; the table and the player's own switch are Modern UI's.",
                    "modernui", "client.emoji.", "camafy.emojiShortcodes", ""),
            p("cursor_shapes", "The mouse cursor takes newer versions' shapes: a text cursor over a box, a pointing hand over buttons, sliders, tabs and links in the chat and in books, the arrow elsewhere (the system's own cursors; set only when the shape changes). Also over widgets no screen lists as its own: JEI's search box and arrows, a screen's buttons drawn by hand, other mods' buttons and fields by their class names, CreativeCore's controls (WaterFrames). Modern UI's, Resourceful Lib's (the quest book) and FancyMenu's screens keep their own.",
                    "minecraft", "client.cursor.", "camafy.cursorShapes", ""),
            p("text_selection", "Text boxes select as newer versions' do: dragging the mouse over the text selects it, a double click selects the word under the mouse, a shift-click extends the selection by the shift key held at the click (the game read the last key pressed in the box, so a click after typing a capital letter selected). A click in a multi-line box moves its cursor (1.20.1's never did), and clicks land on the character clicked under Modern UI too. In the chat box, anvils, command blocks, the recipe book, JEI's search box and other mods' boxes built on the game's, one-line and multi-line. Books already did this; signs take no mouse in any version.",
                    "minecraft", "client.text.", "camafy.textSelection", ""),
            p("chat_history", "The chat keeps more messages to scroll back through (camafy-client.toml [chat] historyLines, 1000; the game keeps 100).",
                    "minecraft", "client.chat.ChatComponentHistoryMixin", "camafy.chatHistory", ""),
            p("chat_smooth_scroll", "The open chat scrolls smoothly, gliding to where the mouse wheel sends it (camafy-client.toml [chat] smoothScroll, smoothScrollMillis).",
                    "minecraft", "client.chat.ChatComponentSmoothScrollMixin", "camafy.chatSmoothScroll", ""),
            p("chat_tabs", "A chat history per channel: on a server that names its players' channels (CamaCraft Social's), the chat shows the picked channel's lines only, the others keep collecting meanwhile, and the open chat shows the channels as clickable tabs with a count of unread lines; lines of no channel (system lines, whispers, deaths, announcements) show in every tab. A switch between servers of a network (CamaCraft Networking) keeps every tab's lines and unread count. Nothing changes on other servers.",
                    "minecraft", "client.chattabs.", "camafy.chatTabs", ""),
            p("chat_shares_local", "Things a player shows in chat go where their chat goes: Quark's item sharing (Shift+T on a hovered item) reaches the players in talk range, the faction, team or party, or the readers of the channel the sharer talks on, instead of the whole server.",
                    "quark", "chatshare. client.chattabs.QuarkShareItemTabsMixin", "camafy.chatSharesLocal", ""),
            p("emoji_presentation", "Emoji shown as emoji by default (the fire, wave, bow, bell and others the game's own font has small pictures for) are drawn from Modern UI's colour emoji font, as every other emoji is, in chat, on signs and everywhere else.",
                    "modernui", "client.emojipresentation.", "camafy.emojiPresentation", ""),
            p("update_notices_hidden", "Other mods' update notices are kept out of the chat: a line saying a newer version of a mod is out (The Sift, Vivecraft, Majrusz's library, SecurityCraft, Chunks Fade In) is dropped as it arrives, by a translation key in it or a piece of its text (camafy-client.toml [updateNotices] hiddenKeys, hiddenTexts: add a mod's line there), and noted in the log. The mods' own switches stay the first way to silence them.",
                    "minecraft", "client.updatenotice.ChatComponentUpdateNoticeMixin", "camafy.hideUpdateNotices", ""),
            p("chat_control", "Staff control the chat: /chat clear [players] empties players' chat on their screens, /chat off [time] [reason] and /chat on stop and start player chat (announced; staff with camafy.chat.bypass chat on), /chat slow <seconds> one message per player per so many seconds.",
                    "minecraft", "", "", ""),
            // ---- the in-game browser (0.1.147) ----
            p("browser_links", "Web links open in the in-game browser (Rinku's Chromium, which the pack starts with the game for FancyMenu) instead of the system browser: links in the chat, books, signs, server screens, FancyMenu's buttons and other mods' menus. The game's confirm screen still asks first and gets a third button, Open in my browser. Payment and sign-in pages go to the system browser, also when a page leads there (camafy-client.toml [browser] systemBrowserSites); [browser] blockedSites are opened nowhere; mailto:, discord: and file links go where they always went.",
                    "rinku", "client.browser.", "camafy.browserLinks", ""),
            p("rinku_downloads", "Rinku's pages refuse every download, the in-game browser's and FancyMenu's browser elements' alike: Rinku answers a download with Chromium's Save dialog, which a page drawn inside the game can't show, and the game crashed. The in-game browser names the refused file on its bottom line, and refuses downloads with this patch off too.",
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
