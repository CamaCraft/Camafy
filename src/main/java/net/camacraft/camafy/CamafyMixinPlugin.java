package net.camacraft.camafy;

import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Decides which of Camafy's mixins apply. First the patches ({@link net.camacraft.camafy.patch.Patches}, 0.1.110): the
 * mixins of a patch that is off are left out (every patch is off unless {@code [patches]} in camafy-common.toml turns
 * it on, or a loaded mod needs it). Then everything applies, except fluid-logging's mixins into
 * Embeddium (only with Embeddium) and the fixes for bugs of one
 * Valkyrien Skies build, which apply only with that build (they target methods VS itself adds or
 * behaviour measured on it): without VS, or with another version, they're left out, the latter with
 * a warning.
 */
public final class CamafyMixinPlugin implements IMixinConfigPlugin {
    /** Mixins that fix Valkyrien Skies 2.4.11 and must not apply to anything else. */
    private static final Set<String> VS_2_4_11_ONLY = Set.of(
            "net.camacraft.camafy.mixin.vs.ClearedChunkHeightmapsMixin",
            "net.camacraft.camafy.mixin.vs.ShipMotionGlideMixin",
            "net.camacraft.camafy.mixin.client.vs.MinecartGlideAboardMixin",
            "net.camacraft.camafy.mixin.vs.EntitySectionStorageShipLoadMixin",
            "net.camacraft.camafy.mixin.vs.SeamlessChunksManagerListenersMixin",
            "net.camacraft.camafy.mixin.vs.ShipTerrainMoveSavedMixin",
            "net.camacraft.camafy.mixin.vs.ClearedChunkAntiXrayMixin",
            "net.camacraft.camafy.mixin.vs.PhysShipForceLedgerMixin",
            "net.camacraft.camafy.mixin.vs.BlockStateInfoWeightlessMixin",
            "net.camacraft.camafy.mixin.vs.VsShipCheckCallbackMixin",
            "net.camacraft.camafy.mixin.vs.ServerChunkCacheShipyardMixin",
            "net.camacraft.camafy.mixin.vs.DistanceManagerTicketTrackerMixin",
            "net.camacraft.camafy.mixin.vs.DistanceManagerShipyardHaloMixin",
            "net.camacraft.camafy.mixin.vs.ChunkStatusShipyardGenMixin",
            "net.camacraft.camafy.mixin.vs.ChunkMapShipyardGenMixin",
            "net.camacraft.camafy.mixin.vs.EntityShipCollisionUtilsHoldMixin",
            "net.camacraft.camafy.mixin.vs.EntityShipStandMixin",
            "net.camacraft.camafy.mixin.vs.EntityShipStandWallMixin",
            "net.camacraft.camafy.mixin.vs.EntityWallContactMoveTailMixin",
            "net.camacraft.camafy.mixin.vs.EntityDraggerCarryMixin",
            "net.camacraft.camafy.mixin.vs.EntityDraggerSneakMixin",
            "net.camacraft.camafy.mixin.vs.PlayerShipMotionWordMixin",
            "net.camacraft.camafy.mixin.vs.ServerPlayerShipWordMixin",
            "net.camacraft.camafy.mixin.vs.ServerMoveBesideBodiesMixin",
            "net.camacraft.camafy.mixin.vs.MoveControlShipJumpMixin",
            "net.camacraft.camafy.mixin.vs.FireBlockShipSpreadMixin",
            "net.camacraft.camafy.mixin.vs.UseOnContextShipRotationMixin",
            "net.camacraft.camafy.mixin.vs.ChunkMapShipWatchersMixin",
            "net.camacraft.camafy.mixin.vs.ShipCreatePacketReplaceMixin",
            "net.camacraft.camafy.mixin.vs.ShipUnloadKeepChunksMixin",
            "net.camacraft.camafy.mixin.vs.ServerShipWorldDimensionsMixin",
            "net.camacraft.camafy.mixin.vs.ShipTeleportSpeedMixin",
            "net.camacraft.camafy.mixin.vs.VsPacketsOnGameThreadsMixin",
            "net.camacraft.camafy.mixin.vs.ChunkMapVsTerrainScanMixin",
            "net.camacraft.camafy.mixin.vs.ServerLevelVsTerrainScanArmMixin",
            "net.camacraft.camafy.mixin.vs.ServerLevelVsTerrainScanDisarmMixin",
            "net.camacraft.camafy.mixin.vs.VsPipelineTickRateMixin",
            "net.camacraft.camafy.mixin.vs.VsPhysicsLoopTickRateMixin",
            "net.camacraft.camafy.mixin.client.vs.ClientChunkCacheShipChunksMixin");

    /** Mixins that only act with Valkyrien Skies (any version): left out without it (compat.vs.ShipJukebox). */
    private static final Set<String> VS_ANY = Set.of(
            "net.camacraft.camafy.mixin.vs.JukeboxBlockEntityShipMixin",
            "net.camacraft.camafy.mixin.vs.ServerTeleportAboardMixin",
            "net.camacraft.camafy.mixin.vs.ServerPlayerPutDownMixin",
            "net.camacraft.camafy.mixin.vs.ServerPlayerReachAboardMixin",
            "net.camacraft.camafy.mixin.vs.PlayerTouchAboardMixin",
            "net.camacraft.camafy.mixin.client.vs.ClientTeleportAboardMixin");
    /** VMod 1.9's paste queue (VModUnfreezeMergeMixin, valkyrienSkies.vmodPastesAllLetGo): only with VMod 1.9.x. */
    private static final String VMOD_MIXINS = "net.camacraft.camafy.mixin.vmod.";

    /** The fixes for C2ME 0.2.0-alpha.13's chunk storage (compat.c2me): only with that build of it. */
    private static final String C2ME_MIXINS = "net.camacraft.camafy.mixin.c2me.";
    /** Fluid-logging's mixins into Embeddium's chunk meshing: only with Embeddium installed. */
    private static final String EMBEDDIUM_MIXINS = "net.camacraft.camafy.mixin.client.embeddium.";
    /** Fixes to Flywheel 1.0's internals (client.render.FlywheelLightSections): only with Flywheel 1.0.x. */
    private static final String FLYWHEEL_MIXINS = "net.camacraft.camafy.mixin.client.flywheel.";
    /** Fixes to VS Genesis 0.7's clock (compat.genesis.GenesisSkyClock): only with Genesis 0.7.x (its version reads "1.20.1-0.7.x"). */
    private static final String GENESIS_MIXINS = "net.camacraft.camafy.mixin.genesis.";
    /** Genesis' planet pictures for worlds made at runtime (client.genesis.PlanetTextures): only with Genesis 0.7.x. */
    private static final String GENESIS_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.genesis.";
    /** Fantasy's world events (compat.fantasy.FantasyWorlds): only when a mod file carries Nucleoid's Fantasy (Multiworld does). */
    private static final String FANTASY_MIXINS = "net.camacraft.camafy.mixin.fantasy.";
    /** Stellar View's sky for worlds without one of their own (client.stellarview.StellarViewSkies): only with Stellar View 0.x. */
    private static final String STELLARVIEW_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.stellarview.";
    /** Thirst Was Taken's rain drinking follows the local weather (compat.thirst.Thirst.rainSip): only with the mod. */
    private static final String THIRST_MIXINS = "net.camacraft.camafy.mixin.thirst.";
    /**
     * Iron's Spells' allies follow the match hosts (compat.ironsspellbooks.IronsSpellAllies, 0.1.95): only with Iron's
     * 1.20.1-3.x (its versions read "1.20.1-3.16.3"), and not with {@code -Dcamafy.ironsSpellsAllies=false}.
     */
    private static final String IRONS_MIXINS = "net.camacraft.camafy.mixin.ironsspellbooks.";
    /** Create's flywheel as a real flywheel (compat.create.CreateFlywheels): only with Create 6.0.x. */
    private static final String CREATE_MIXINS = "net.camacraft.camafy.mixin.create.";
    /** Create's parts keep their angle through speed changes (client.create.SmoothKineticSpeeds): Create 6.0.x and Flywheel 1.0.x. */
    private static final String CREATE_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.create.";
    /** Serene Seasons 9.x's clock and weather timers (season.impl.SeasonClock): only with Serene Seasons 9.x. */
    private static final String SERENESEASONS_MIXINS = "net.camacraft.camafy.mixin.sereneseasons.";
    private static final String SERENESEASONS_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.sereneseasons.";
    /** Clockwork 0.5's F3 debug lines leave the depth state off (a client mixin, in mixin.vs for the isolation check): only with Clockwork 0.5.x. */
    private static final String CLOCKWORK_DEBUG_DEPTH = "net.camacraft.camafy.mixin.vs.ClockworkDebugDepthMixin";
    /**
     * Chunks Fade In 3.0.25's DH support repaired for Distant Horizons 3.3 and 3.4 (compat.chunksfadein.ChunksFadeInDh):
     * only with Chunks Fade In 3.0.25 or older on the 1.20 line, DH 3.3.x or 3.4.x (a 3.4 with what the repair hooks), and
     * the repair not switched off.
     */
    private static final String CHUNKSFADEIN_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.chunksfadein.";
    /**
     * Chunks Fade In's LOD renderer, LOD section and SSAO work done by Camafy on DH 3.4 (compat.chunksfadein.ChunksFadeInDhLods,
     * 0.1.145): only while that repair runs on DH 3.4; its own gate, before the DH package's.
     */
    private static final String CHUNKSFADEIN_DH34_MIXINS = "net.camacraft.camafy.mixin.client.distanthorizons.chunksfadein.";
    /**
     * JEI 15's cheat-mode click gives before the item list's delete handler is reached (client.compat.jei.JeiDeleteClick,
     * 0.1.76): only JEI 15 builds up to 15.62 (15.63 changed the handler's interfaces, 15.70 removed it), and not with
     * {@code -Dcamafy.jeiDeleteClick=false}.
     */
    private static final String JEI_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.jei.";
    /**
     * Twilight Forest 4.3's quest ram indicator leaves the crosshair's inverting blend function set for the rest of the
     * HUD (0.1.101, mixin.client.twilightforest): only with Twilight Forest 4.3, and not with
     * {@code -Dcamafy.twilightIndicatorBlend=false}.
     */
    private static final String TWILIGHT_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.twilightforest.";
    /**
     * Spiffy x Gnetum draws Spiffy HUD's elements under the whole HUD while Gnetum is not caching it (0.1.103,
     * client.compat.spiffyhud.SpiffyHudOrder): only with Spiffy x Gnetum 1.x, and not with
     * {@code -Dcamafy.spiffyHudOrder=false}.
     */
    private static final String SPIFFYXGNETUM_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.spiffyxgnetum.";
    /** Block entity visuals tested from Flywheel's render origin (0.1.77): only with VS 2.4.11, whose wrap it replaces, and Flywheel 1.0.x. */
    private static final String BLOCK_ENTITY_VISUAL_MIXIN = "net.camacraft.camafy.mixin.client.vs.BlockEntityVisualRenderOriginMixin";
    /**
     * Distant Horizons' LODs take the game's block colours (client.season.dh.DhLodBlockColors): only with DH 3.x, and
     * not with {@code -Dcamafy.dhLodsTakeBlockColors=false}.
     */
    private static final String DISTANTHORIZONS_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.distanthorizons.";
    /**
     * Distant Horizons' LODs start at its vanilla fade (client.render.DhLodNearClip): only with DH 3.3 or 3.4 (0.1.145:
     * 3.4's terrain program, its clip uniforms and its vanilla fade are 3.3's), and not with
     * {@code -Dcamafy.dhLodsStartAtVanillaFade=false}; its own gate, before the package's.
     */
    private static final String DH_LOD_NEAR_CLIP_MIXIN = "net.camacraft.camafy.mixin.client.distanthorizons.DhTerrainNearClipMixin";
    /**
     * Chunks Fade In's per-LOD uniform only on Distant Horizons' own program (compat.chunksfadein.ChunksFadeInDhUniforms,
     * 0.1.67, patch chunksfadein_lod_uniform): with any Chunks Fade In beside DH (0.1.148: 3.0.30 sets the uniform itself
     * on DH 3.4, where Camafy's repair set it for 3.0.25), and not with
     * {@code -Dcamafy.chunksFadeInLodUniformsOnDhProgramOnly=false}; its own gate, before the package's.
     */
    private static final String DH_FRAME_PROGRAM_MIXIN = "net.camacraft.camafy.mixin.client.distanthorizons.DhMetaRendererFrameProgramMixin";
    /**
     * The camera's fluid answered once per camera state in the level pass (client.camera.FluidInCamera, 0.1.64): not with
     * {@code -Dcamafy.fluidInCameraOncePerFrame=false}.
     */
    private static final String CAMERA_FLUID_MIXINS = "net.camacraft.camafy.mixin.client.camera.";
    /** Particle weather mods asked what falls by Camafy's local weather (0.1.64, client.weather.ParticleRainCompat). */
    private static final String PARTICLE_RAIN_MIXIN = "net.camacraft.camafy.mixin.client.weather.ParticleRainPrecipitationMixin";
    /**
     * Particle Rain 4.0 builds its heavy rain and heavy snow sprites in memory it does not clear (0.1.105,
     * mixin.client.particlerain): only with Particle Rain 4.0, and not with
     * {@code -Dcamafy.particleRainSpriteMemory=false}.
     */
    private static final String PARTICLE_RAIN_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.particlerain.";
    private static final String PRETTY_RAIN_MIXIN = "net.camacraft.camafy.mixin.client.weather.PrettyRainPrecipitationMixin";
    /** Particle Rain 4's drops round a weather cell follow the local rain (0.1.158, client.weather.ParticleRainLocalRain). */
    private static final String PARTICLE_RAIN_LOCAL_RAIN_MIXIN = "net.camacraft.camafy.mixin.client.weather.ParticleRainLocalRainMixin";
    /**
     * Team voice's hooks into Simple Voice Chat's client (client.voicechat.TeamVoiceClient, 0.1.65): only with Simple Voice
     * Chat 2.6.x (its versions read "1.20.1-2.6.22"), and not with {@code -Dcamafy.teamVoice=false}.
     */
    private static final String VOICECHAT_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.voicechat.";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    /** The instanced-ships module's mixins (client.vs.instancing): VS 2.4.11, Flywheel 1.0.x and Embeddium together. */
    private static final Set<String> INSTANCED_SHIPS = Set.of(
            "net.camacraft.camafy.mixin.client.vs.ClientLevelInstancedShipsMixin",
            "net.camacraft.camafy.mixin.vs.SodiumCompatInstancedShipsMixin");

    /**
     * Hooks that let a minigame host switch another mod's mechanic off per player (0.1.95, compat.combatroll,
     * compat.goprone, compat.pingwheel, compat.matchswitches): each only with its mod, and each with its own switch.
     */
    private static final String[][] MATCH_RULE_MIXINS = {
            {"net.camacraft.camafy.mixin.goprone.", "goprone", "camafy.goProneRules"},
            {"net.camacraft.camafy.mixin.combatroll.", "combatroll", "camafy.combatRollRules"},
            {"net.camacraft.camafy.mixin.pingwheel.", "pingwheel", "camafy.pingWheelRouting"},
            {"net.camacraft.camafy.mixin.carryon.", "carryon", "camafy.carryOnRules"},
            {"net.camacraft.camafy.mixin.veinmining.", "veinmining", "camafy.veinMiningRules"},
            {"net.camacraft.camafy.mixin.multimine.", "multimine", "camafy.multimineRules"},
            {"net.camacraft.camafy.mixin.waystones.", "waystones", "camafy.waystonesRules"},
            // 0.1.106: no backpack inside a backpack by way of a shulker box or a bundle (compat.usefulbackpacks.BackpackNesting)
            {"net.camacraft.camafy.mixin.usefulbackpacks.", "usefulbackpacks", "camafy.backpackNesting"},
            // 0.1.99: Heracles' quest tutorial toast off on a fresh install (not a match rule, but gated the same way)
            {"net.camacraft.camafy.mixin.client.heracles.", "heracles", "camafy.heraclesTutorialOff"},
            // 0.1.107: other mods' recipe-book screens (Biomancy's Bio-Forge) keep their recipes under Not Enough Recipe Book (client.compat.nerb)
            {"net.camacraft.camafy.mixin.client.nerb.", "nerb", "camafy.nerbRecipeCollections"},
            // 0.1.107: the price of each trip in Waystones' list, as the server priced it (economy.travel.TravelQuotes)
            {"net.camacraft.camafy.mixin.client.waystones.", "waystones", "camafy.waystonesPrices"},
            // 0.1.137: the server's map markers (client.compat.xaero.XaeroWaypoints.fixed) are never deleted, disabled or listed
            {"net.camacraft.camafy.mixin.client.xaero.", "xaerominimap", "camafy.xaeroFixedMarkers"},
            {"net.camacraft.camafy.mixin.client.xaeroworldmap.", "xaeroworldmap", "camafy.xaeroFixedMarkers"},
            // 0.1.164: Xaero draws no mark in the world for a ping's waypoint (client.compat.pingwheel.PingWaypoints)
            {"net.camacraft.camafy.mixin.client.pingwheel.", "xaerominimap", "camafy.pingWaypoints"},
            // 0.1.167: a ping on a ship moves with the ship (compat.pingwheel.ShipPings, client.compat.pingwheel.ShipPingsClient)
            {"net.camacraft.camafy.mixin.pingships.", "pingwheel", "camafy.pingsOnShips"},
            {"net.camacraft.camafy.mixin.client.pingships.", "pingwheel", "camafy.pingsOnShips"},
            // 0.1.167: Living Horizon leaves out vanished players and puts one on a ship's seat at the ship (compat.livinghorizon.FarPlayers)
            {"net.camacraft.camafy.mixin.livinghorizon.", "livinghorizon", "camafy.livingHorizonPack"},
            // 0.1.167: Particular's cold breath only where there is air (client.compat.particular.BreathNeedsAir)
            {"net.camacraft.camafy.mixin.client.particular.", "particular", "camafy.breathNeedsAir"}};

    /** 0.1.96: Multimine's progress packets held to what the server can check (compat.multimine.MultiMineGuard). */
    private static final String MULTIMINE_GUARD_MIXINS = "net.camacraft.camafy.mixin.multimineguard.";

    /**
     * 0.1.113: Streams Reflowing 2.17 has no splash particle class of its own (2.14's is hooked by name,
     * {@code client.streamsreflowing.StreamSplashParticleMixin}); its splashes are marked by their registered type in the
     * game's particle engine instead. Only with 2.17.x, so a later Streams that changes its splash is left alone.
     */
    private static final String STREAMS_SPLASH_ENGINE_MIXIN = "net.camacraft.camafy.mixin.client.streamsreflowing.ParticleEngineStreamSplashMixin";
    private static final String STREAMS_SPLASH_MARK_MIXIN = "net.camacraft.camafy.mixin.client.streamsreflowing.ParticleStreamSplashMarkMixin";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // 0.1.110: a patch's mixins only while the patch is on ([patches] in camafy-common.toml, off by default)
        if (!net.camacraft.camafy.patch.Patches.mixinAllowed(mixinClassName)) return false;
        if (mixinClassName.endsWith("FluidLogMixin") && hasMod("fluidlogged")) {
            // 0.1.170: Fluidlogged keeps liquids in blocks at the same calls: it has them (liquid.logging.FluidLogging)
            return false;
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.PlayerModelPronePoseMixin")) {
            // 0.1.106: a player lying on land looks and aims along their view (client.render.PronePose)
            return !"false".equals(System.getProperty("camafy.proneLooksAlongTheView"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.restraint.") || mixinClassName.startsWith("net.camacraft.camafy.mixin.client.restraint.")) {
            // 0.1.158: bound players' pose and limits (restraint.BoundPlayers); -Dcamafy.boundPlayers=false keeps them out
            return !"false".equals(System.getProperty("camafy.boundPlayers"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.enchant.")) {
            // 0.1.109: enchantment control (enchant.EnchantControl); -Dcamafy.enchantControl=false keeps every one of its mixins out
            return !"false".equals(System.getProperty("camafy.enchantControl"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.renderscale.RenderScaleGuiScaleMixin")) {
            // 0.1.163: RenderScale 2.0.0-beta.1's GUI scale keeps its fraction (client.compat.renderscale.RenderScaleGuiScale)
            return modVersionStartsWith("renderscale", "2.0.0-beta.1") && !"false".equals(System.getProperty("camafy.renderScaleGuiScale"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.renderscale.RenderScaleCopyMixin")) {
            // 0.1.167: RenderScale 2.0.0-beta.1 copies its picture without blending (client.compat.renderscale.RenderScaleCopy)
            return modVersionStartsWith("renderscale", "2.0.0-beta.1") && !"false".equals(System.getProperty("camafy.renderScaleOpaqueCopy"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.renderscale.RenderScaleFabulousMixin")) {
            // 0.1.170: Fabulous graphics' layers are combined into the picture RenderScale has the world drawn into
            return hasMod("renderscale");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.flerovium.")) {
            // 0.1.107: a Backported Spears spear's icon drawn once with Flerovium (client.compat.flerovium.SpearIcons)
            return modVersionStartsWith("flerovium", "1.2.") && modVersionStartsWith("spears", "1.4.")
                    && !"false".equals(System.getProperty("camafy.spearIconRepair"));
        }
        if (mixinClassName.equals(STREAMS_SPLASH_ENGINE_MIXIN) || mixinClassName.equals(STREAMS_SPLASH_MARK_MIXIN)) {
            // 0.1.113: Streams Reflowing 2.17's splashes found by their particle type (client.compat.streamsreflowing.StreamSplashes)
            return modVersionStartsWith("streamsreflowing", "2.17.");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.doorcopies.")) {
            // 0.1.171: Dimensional Doors 5.4 copies every door, whatever order the mods register in (compat.dimdoors.DoorCopies)
            return modVersionStartsWith("dimdoors", "5.4.");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.dimdoors.")) {
            // 0.1.115: Dimensional Doors 5.4's clientbound packets sent from a dedicated server (compat.dimdoors.DimDoorsPackets)
            return modVersionStartsWith("dimdoors", "5.4.") && !"false".equals(System.getProperty("camafy.dimdoorsPackets"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.vs.ClearedChunkAntiXrayMixin")) {
            // 0.1.118: AntiXray 1.4's section hook told which chunk VS 2.4.11 empties on a ship's dimension change (compat.antixray.AntiXrayChunkContext)
            String vs = vsVersion();
            return vs != null && vs.startsWith("2.4.11") && modVersionStartsWith("antixray", "1.4.")
                    && !"false".equals(System.getProperty("camafy.antiXrayShipMoves"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.worldedit.")) {
            // 0.1.160: WorldEdit 7.2.15's block states made as one grid per block (compat.worldedit.BlockStateGrid)
            return modVersionStartsWith("worldedit", "7.2.15") && !"false".equals(System.getProperty("camafy.worldEditBlockStates"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.throwingdisc.")) {
            // 0.1.139: Lloyd's Throwing Disc 1.0's discs in the pack's other materials (compat.throwingdisc.ThrowingDiscs)
            return modVersionStartsWith("throwing_disc", "1.0.") && !"false".equals(System.getProperty("camafy.throwingDiscMaterials"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.pointblank.")) {
            // 0.1.143: Point Blank 2.2's guns and grenades drawn where no player holds them (pedestals, frames, stands, mobs)
            return modVersionStartsWith("pointblank", "2.2.") && !"false".equals(System.getProperty("camafy.pointBlankShownGuns"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.pointblankpose.")) {
            // 0.1.144: Point Blank 2.2's third-person gun holders look where they look whatever this client's player holds
            return modVersionStartsWith("pointblank", "2.2.") && hasMod("playeranimator") && !"false".equals(System.getProperty("camafy.pointBlankPlayerLook"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.waterframes.") || mixinClassName.startsWith("net.camacraft.camafy.mixin.client.waterframes.")) {
            // 0.1.144: WaterFrames 3's links checked against the server's list of sites (compat.waterframes.WaterFramesLinks)
            return modVersionStartsWith("waterframes", "3.");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.cataclysm.")) {
            // 0.1.118: L_Ender's Cataclysm 3's dart traps hold fire where entities don't tick (compat.cataclysm.DartTraps)
            return modVersionStartsWith("cataclysm", "3.") && !"false".equals(System.getProperty("camafy.cataclysmDartTraps"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.jade.")) {
            // 0.1.134: Jade 11 shows nothing of what a container Locks Reforged keeps locked holds (compat.jade.JadeLockedStorage)
            return modVersionStartsWith("jade", "11.") && hasMod("locks") && !"false".equals(System.getProperty("camafy.jadeLockedStorage"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.smoothmovement.LivingEntityStretchedPullMixin")) {
            // 0.1.170: what pulls a body in the time Smooth Movement 3.x adds to its tick (compat.smoothmovement.SmoothMovementPull)
            return modVersionStartsWith("smoothmovement", "1.20.1-3.") && !"false".equals(System.getProperty("camafy.smoothMovementPull"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.smoothmovement.")) {
            // 0.1.134: Smooth Movement 3.x judges lag against /tick's rate and stands down while frozen, stepped or sprinting (compat.smoothmovement.SmoothMovementTicks)
            return modVersionStartsWith("smoothmovement", "1.20.1-3.") && !"false".equals(System.getProperty("camafy.smoothMovementTickRate"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.smoothmovement.")) {
            // 0.1.134: Smooth Movement 3.x's client items take the server's velocity in their own frame under a turned gravity (compat.smoothmovement.SmoothMovementItems)
            return modVersionStartsWith("smoothmovement", "1.20.1-3.") && !"false".equals(System.getProperty("camafy.smoothMovementItemGravity"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.aether.")) {
            // 0.1.124: the Aether 1.20.1-1.5.2 and later puts its saved health back on a living player only (compat.aether.AetherSavedHealth)
            return isAetherFrom152() && !"false".equals(System.getProperty("camafy.aetherDeadStayDead"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.waystonesgen.")) {
            // 0.1.139: waystones structures placed and nobody owns count as generated (compat.waystones.GeneratedWaystones)
            return hasMod("waystones") && !"false".equals(System.getProperty("camafy.generatedWaystones"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.multiworld.")) {
            // 0.1.139: Multiworld's portal wand only for players who may make portals (compat.multiworld.MultiworldWand)
            return hasMod("multiworld") && !"false".equals(System.getProperty("camafy.multiworldWandStaffOnly"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.petrolpark.")) {
            // 0.1.170: the message that lays a pneumatic tube held to what a tube can be (compat.petrolpark.TubeGuard)
            return hasMod("petrolpark") && !"false".equals(System.getProperty("camafy.pneumaticTubeGuard"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.quark.")) {
            // 0.1.170: Quark's crate keeps the storage it made, and hands each item out once (patch quark_crate_storage)
            return hasMod("quark");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.locks.")) {
            // 0.1.170: a ship's new chunks are no new land with treasure in it (patch locks_on_ships)
            return hasMod("locks") && vsVersion() != null;
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.fallingtrees.")) {
            // 0.1.170: Falling Trees 1.x fells the trees TreeChop chops through (compat.fallingtrees.TreeHandOver), and names
            // who felled the tree that hits somebody (FallingTreeDamage); 0.13 worked with TreeChop on its own
            return modVersionFrom("fallingtrees", "1.0") && (!mixinClassName.endsWith("ChopMixin") || hasMod("treechop"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.carryon.") && mixinClassName.endsWith("ShipMixin")) {
            // 0.1.170: what is carried aboard ships (compat.carryon.CarryOnShips), from the first Carry On with these methods on
            return vsVersion() != null && modVersionFrom("carryon", "2.1.6");
        }
        if (mixinClassName.startsWith(MULTIMINE_GUARD_MIXINS)) {
            return hasMod("multimine") && !"false".equals(System.getProperty("camafy.multimineGuard"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.thirst.DrinkByHandMessageCarryMixin") || mixinClassName.equals("net.camacraft.camafy.mixin.thirst.DrinkByHandClientCarryMixin")) {
            // 0.1.111: no drinking water by hand while carrying something with Carry On (compat.carryon.CarryOn)
            return hasMod("thirst") && hasMod("carryon") && !"false".equals(System.getProperty("camafy.thirstCarryOn"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.carryon.CarryRenderHelperSettleMixin")) {
            // 0.1.138: Carry On 2.1's third-person copy kept where Carry On puts it under Gravity Unbound's ride shift (client.compat.carryon.CarryOnThirdPerson)
            return modVersionStartsWith("carryon", "2.1.") && hasMod("gravityunbound");
        }
        for (String[] rule : MATCH_RULE_MIXINS) {
            if (mixinClassName.startsWith(rule[0])) return hasMod(rule[1]) && !"false".equals(System.getProperty(rule[2]));
        }
        if (mixinClassName.equals(BLOCK_ENTITY_VISUAL_MIXIN)) {
            String vs = vsVersion();
            return vs != null && vs.startsWith("2.4.11") && hasFlywheel10() && !"false".equals(System.getProperty("camafy.blockEntityVisualRenderOrigin"));
        }
        if (INSTANCED_SHIPS.contains(mixinClassName)) {
            String vs = vsVersion();
            return vs != null && vs.startsWith("2.4.11") && hasMod("embeddium") && hasFlywheel10();
        }
        if (mixinClassName.startsWith(CHUNKSFADEIN_CLIENT_MIXINS)) {
            return net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh.mode()
                    == net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh.Mode.REPAIR;
        }
        if (mixinClassName.startsWith(CHUNKSFADEIN_DH34_MIXINS)) {
            return net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh.mode() == net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh.Mode.REPAIR
                    && net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh.dh34();
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.distanthorizons.DhShaderProgramCfiSourceMixin")) {
            // 0.1.170: Chunks Fade In's lines in DH 3.5's LOD vertex shader (compat.chunksfadein.ChunksFadeInDh35); its own gate, before the package's
            return hasMod("chunksfadein") && modVersionInLine("distanthorizons", "3.5");
        }
        if (mixinClassName.equals(DH_FRAME_PROGRAM_MIXIN)) {
            // 0.1.67: Chunks Fade In's per-LOD uniform only on DH's own program; 0.1.148: with any Chunks Fade In beside DH,
            // not only where Camafy repairs it (3.0.30 raised the same error per LOD buffer: 196 fps against 399)
            return hasMod("chunksfadein") && hasMod("distanthorizons")
                    && !"false".equals(System.getProperty("camafy.chunksFadeInLodUniformsOnDhProgramOnly"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.distanthorizons.DhTintWithoutLevelBlocksMixin")
                || mixinClassName.equals("net.camacraft.camafy.mixin.client.distanthorizons.DhTintLevelBlocksMixin")) {
            // 0.1.161: a block colour's questions about blocks answered from DH's LOD data (client.season.dh.DhTintBlocks):
            // written against DH 3.4's two tint stand-ins (the same in 3.5); its own gate, before the package's
            return (modVersionInLine("distanthorizons", "3.4") || modVersionInLine("distanthorizons", "3.5"))
                    && !"false".equals(System.getProperty("camafy.dhTintBlocks"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.distanthorizons.")) {
            // 0.1.172: DH's list of a chunk's light sources and its chunk positions' hash without their garbage: written against
            // DH 3.5.0's ChunkWrapper_forge and DhChunkPos
            return modVersionInLine("distanthorizons", "3.5") && !"false".equals(System.getProperty("camafy.dhChunkGarbage"));
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.distanthorizons.DhReducingListColumnsMixin")) {
            // 0.1.161: a LOD column cut down without joining what floats to the ground (client.season.dh.DhLodColumns):
            // written against DH 3.4's reducer (the same in 3.5); its own gate, before the package's
            return (modVersionInLine("distanthorizons", "3.4") || modVersionInLine("distanthorizons", "3.5"))
                    && !"false".equals(System.getProperty("camafy.dhLodColumns"));
        }
        if (mixinClassName.equals(DH_LOD_NEAR_CLIP_MIXIN)) {
            // 0.1.64: the same hook hides the LODs while the camera is in a fluid (its own -D switch)
            return (modVersionInLine("distanthorizons", "3.3") || modVersionInLine("distanthorizons", "3.4") || modVersionInLine("distanthorizons", "3.5"))
                    && !("false".equals(System.getProperty("camafy.dhLodsStartAtVanillaFade"))
                    && "false".equals(System.getProperty("camafy.dhLodsHiddenInFluids")));
        }
        if (mixinClassName.startsWith(PARTICLE_RAIN_CLIENT_MIXINS)) {
            return modVersionStartsWith("particlerain", "4.0.") && hasClassFile("pigcart/particlerain/TextureUtil.class")
                    && !"false".equals(System.getProperty("camafy.particleRainSpriteMemory"));
        }
        if (mixinClassName.equals(PARTICLE_RAIN_MIXIN)) {
            return hasClassFile("pigcart/particlerain/VersionUtil.class") && !"false".equals(System.getProperty("camafy.particleRainFollowsLocalWeather"));
        }
        if (mixinClassName.startsWith(VOICECHAT_CLIENT_MIXINS)) {
            return modVersionStartsWith("voicechat", "1.20.1-2.6.") && !"false".equals(System.getProperty("camafy.teamVoice"));
        }
        if (mixinClassName.equals(PARTICLE_RAIN_LOCAL_RAIN_MIXIN)) {
            return modVersionStartsWith("particlerain", "4.") && hasClassFile("pigcart/particlerain/particle/CustomParticle.class")
                    && !"false".equals(System.getProperty("camafy.particleRainLocalRain"));
        }
        if (mixinClassName.equals(PRETTY_RAIN_MIXIN)) {
            return hasClassFile("com/leclowndu93150/particlerain/WeatherParticleSpawner.class") && !"false".equals(System.getProperty("camafy.particleRainFollowsLocalWeather"));
        }
        if (mixinClassName.startsWith(TWILIGHT_CLIENT_MIXINS)) {
            return modVersionStartsWith("twilightforest", "4.3.") && !"false".equals(System.getProperty("camafy.twilightIndicatorBlend"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.twilightforest.")) {
            // 0.1.152: Twilight Forest 4.3.2508's maze laid one chunk at a time, its stone picker per thread (compat.twilightforest.TwilightWorldgenThreads)
            if (!hasMod("twilightforest") || "false".equals(System.getProperty("camafy.twilightWorldgenThreads"))) return false;
            if (modVersionInLine("twilightforest", "4.3.2508")) return true;
            if (mixinClassName.endsWith(".MinotaurMazeComponentThreadsMixin")) {
                LoggerFactory.getLogger("Camafy").warn("Camafy: Twilight Forest {} isn't the 4.3.2508 its worldgen thread fix was written for; it is left out",
                        LoadingModList.get().getModFileById("twilightforest").getMods().get(0).getVersion());
            }
            return false;
        }
        if (mixinClassName.startsWith(SPIFFYXGNETUM_CLIENT_MIXINS)) {
            return modVersionStartsWith("spiffyxgnetum", "1.") && !"false".equals(System.getProperty("camafy.spiffyHudOrder"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.panoramascreens.")) {
            // 0.1.130: Panorama Screens 1.0's panorama turned by the real time between frames (patch panorama_screens_spin)
            return modVersionInLine("panorama_screens", "1.0");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.browser.fancymenu.")) {
            // 0.1.147: FancyMenu 3's own link opening offered to the in-game browser (patch browser_links)
            return hasMod("fancymenu");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.chatshare.") || mixinClassName.equals("net.camacraft.camafy.mixin.client.chattabs.QuarkShareItemTabsMixin")) {
            // 0.1.152: Quark's item sharing through the sharer's chat channel (patch chat_shares_local) and its tab (chat_tabs)
            return hasMod("quark") && hasMod("zeta") && !"false".equals(System.getProperty("camafy.chatSharesLocal"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.emojipresentation.")) {
            // 0.1.152: emoji shown as emoji by default drawn from Modern UI's emoji font (patch emoji_presentation)
            return hasMod("modernui") && !"false".equals(System.getProperty("camafy.emojiPresentation"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.fancymenu.")) {
            // 0.1.130: FancyMenu 3.9's panorama keeps its 16:9 width on a wider screen (patch panorama_wide_fov);
            // 0.1.145: also 3.10 and 3.11, whose LocalTexturePanoramaRenderer is the same class (byte for byte in 3.11.1)
            return modVersionInLine("fancymenu", "3.9") || modVersionInLine("fancymenu", "3.10") || modVersionInLine("fancymenu", "3.11");
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.jei.ForgePluginFinderPetrolparkMixin")) {
            // 0.1.145: Petrolpark's JEI plugin handed to JEI 15.75 in place of its mixin (patch petrolpark_jei_plugin)
            return net.camacraft.camafy.compat.petrolpark.PetrolparkJei.repairs();
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.vbbundle.")) {
            // 0.1.158: Vanilla Backport 1.2's bundle "nothing selected" only when something was (patch vanilla_backport_bundle_packets)
            return modVersionStartsWith("vanillabackport", "1.2.");
        }
        if (mixinClassName.equals("net.camacraft.camafy.mixin.client.jei.ServerConfigPathNetworkMixin")) {
            // 0.1.158: JEI 15's server folder is that of the entry the player joined by (patch jei_network_folder)
            return modVersionStartsWith("jei", "15.") && hasClassFile("mezz/jei/common/util/ServerConfigPathUtil.class");
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.jei.start.")) {
            // 0.1.165: JEI 15.75's start (client.compat.jei.start, patch jei_faster_start); its internals, so this line only
            return modVersionInLine("jei", "15.75") && !"false".equals(System.getProperty("camafy.jeiFasterStart"))
                    && (!mixinClassName.endsWith("IronsScrollTagsMixin") || modVersionStartsWith("irons_spellbooks", "1.20.1-3."));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.jei.beside.")) {
            // 0.1.165: JEI 15.75's start in turns with the game (client.compat.jei.start.JeiBeside, patch jei_background_start)
            return modVersionInLine("jei", "15.75") && !"false".equals(System.getProperty("camafy.jeiBackgroundStart"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.client.jer.")) {
            // 0.1.165: Just Enough Resources' loot tables loaded while the client connects (patch jer_loot_ahead)
            return modVersionStartsWith("jeresources", "1.4.") && !"false".equals(System.getProperty("camafy.jerLootAhead"));
        }
        if (mixinClassName.startsWith(JEI_CLIENT_MIXINS)) {
            return modVersionStartsWith("jei", "15.") && hasClassFile("mezz/jei/gui/input/handlers/CheatInputHandler.class")
                    && !hasClassFile("mezz/jei/common/input/IInputTarget.class") && !"false".equals(System.getProperty("camafy.jeiDeleteClick"));
        }
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.chat.")) {
            // local chat (0.1.65): -Dcamafy.chatRouting=false leaves player chat to vanilla (and Game Start)
            return !"false".equals(System.getProperty("camafy.chatRouting"));
        }
        if (mixinClassName.startsWith(CAMERA_FLUID_MIXINS)) {
            return !"false".equals(System.getProperty("camafy.fluidInCameraOncePerFrame"));
        }
        if (mixinClassName.startsWith(DISTANTHORIZONS_CLIENT_MIXINS)) {
            return modVersionStartsWith("distanthorizons", "3.") && !"false".equals(System.getProperty("camafy.dhLodsTakeBlockColors"));
        }
        if (mixinClassName.startsWith(C2ME_MIXINS)) return isC2meAlpha13();
        // Zero Point Systems' flame and room checks (compat.zps.ZpsChunks): written against 2.7.1, kept for 2.7.x
        if (mixinClassName.startsWith("net.camacraft.camafy.mixin.zps.")) return modVersionStartsWith("zps", "1.20.1-2.7.");
        if (mixinClassName.startsWith(VMOD_MIXINS)) return modVersionStartsWith("the_vmod", "1.9.");
        if (VS_ANY.contains(mixinClassName)) return vsVersion() != null;
        if (mixinClassName.startsWith(EMBEDDIUM_MIXINS + "EmbeddiumShipRegion")) {
            // 0.1.170: small buffers for the regions of ships (client.vs.ShipRegionBuffers)
            return hasMod("embeddium") && hasMod("valkyrienskies") && !"false".equals(System.getProperty("camafy.shipGraphicsMemory"));
        }
        if (mixinClassName.startsWith(EMBEDDIUM_MIXINS)) return hasMod("embeddium");
        if (mixinClassName.startsWith(FLYWHEEL_MIXINS)) {
            String name = mixinClassName.substring(FLYWHEEL_MIXINS.length());
            if (name.startsWith("FlywheelDrawStage") || name.equals("FlywheelIndirectGroupsAccessor") || name.equals("PropulsionDrawStagesMixin")) {
                // 0.1.170: each kind of instance in one of Create: Propulsion's two passes (client.render.FlywheelDrawStages)
                return hasMod("createpropulsion") && hasFlywheel10() && !"false".equals(System.getProperty("camafy.propulsionDrawsOnce"));
            }
            return isFlywheel10();
        }
        if (mixinClassName.startsWith(THIRST_MIXINS)) return hasMod("thirst");
        if (mixinClassName.startsWith(IRONS_MIXINS)) {
            return modVersionStartsWith("irons_spellbooks", "1.20.1-3.") && !"false".equals(System.getProperty("camafy.ironsSpellsAllies"));
        }
        if (mixinClassName.startsWith(SERENESEASONS_MIXINS)) return modVersionStartsWith("sereneseasons", "9.");
        if (mixinClassName.startsWith(SERENESEASONS_CLIENT_MIXINS)) {
            return modVersionStartsWith("sereneseasons", "9.") && !"false".equals(System.getProperty("camafy.sereneSeasonsClientDrive"));
        }
        if (mixinClassName.startsWith(CREATE_MIXINS)) return modVersionStartsWith("create", "6.0.");
        if (mixinClassName.startsWith(CREATE_CLIENT_MIXINS)) return modVersionStartsWith("create", "6.0.") && hasFlywheel10();
        if (mixinClassName.equals(GENESIS_MIXINS + "CelestialNearestStarCacheMixin")) {
            return modVersionStartsWith("genesis", "1.20.1-0.7.") && !"false".equals(System.getProperty("camafy.genesisNearestStarCache"));
        }
        if (mixinClassName.endsWith(".GenesisExitFaceMixin") || mixinClassName.endsWith(".PlanetBelowFaceMixin")) {
            return modVersionStartsWith("genesis", "1.20.1-0.7.") && !"false".equals(System.getProperty("camafy.genesisGroundFace"));
        }
        if (mixinClassName.startsWith(GENESIS_MIXINS)) return modVersionStartsWith("genesis", "1.20.1-0.7.");
        if (mixinClassName.startsWith(GENESIS_CLIENT_MIXINS)) return modVersionStartsWith("genesis", "1.20.1-0.7.");
        if (mixinClassName.startsWith(FANTASY_MIXINS)) return hasClassFile("xyz/nucleoid/fantasy/RuntimeWorldManager.class");
        if (mixinClassName.startsWith(STELLARVIEW_CLIENT_MIXINS)) return modVersionStartsWith("stellarview", "0.");
        if (mixinClassName.equals(CLOCKWORK_DEBUG_DEPTH)) return isClockwork05();
        if (!VS_2_4_11_ONLY.contains(mixinClassName)) return true;
        String version = vsVersion();
        if (version == null) return false; // no Valkyrien Skies: nothing to fix
        if (!version.startsWith("2.4.11")) {
            LoggerFactory.getLogger("Camafy").warn("Camafy: Valkyrien Skies {} isn't the 2.4.11 build {} was written for;"
                    + " it is left out", version, mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
            return false;
        }
        return true;
    }

    /**
     * Whether Flywheel 1.0.x is loading (the version its fixes were written against, the one Camafy bundles): its
     * internals change between minor versions, so any other one is left alone.
     */
    private static boolean isFlywheel10() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo flywheel = mods.getModFileById("flywheel");
        if (flywheel == null || flywheel.getMods().isEmpty()) return false;
        String version = flywheel.getMods().get(0).getVersion().toString();
        if (version.startsWith("1.0.")) return true;
        LoggerFactory.getLogger("Camafy").warn("Camafy: Flywheel {} isn't the 1.0 its light-section fix was written for; it is left out", version);
        return false;
    }

    /** Whether Flywheel 1.0.x is loading (no warning: for mixins that simply stand down without it). */
    private static boolean hasFlywheel10() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo flywheel = mods.getModFileById("flywheel");
        return flywheel != null && !flywheel.getMods().isEmpty() && flywheel.getMods().get(0).getVersion().toString().startsWith("1.0.");
    }

    /** Whether C2ME's chunk IO rewrite is loading in the one build its storage fixes were written against. */
    private static boolean isC2meAlpha13() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo c2me = mods.getModFileById("c2me_rewrites_chunkio");
        if (c2me == null || c2me.getMods().isEmpty()) return false; // no C2ME: nothing to fix
        String version = c2me.getMods().get(0).getVersion().toString();
        if (version.startsWith("0.2.0+alpha.13")) return true;
        LoggerFactory.getLogger("Camafy").warn("Camafy: C2ME {} isn't the 0.2.0+alpha.13 its storage fixes were written for;"
                + " they are left out", version);
        return false;
    }

    /** Whether a mod is loading in a version starting with {@code prefix} (no warning: those mixins just stand down). */
    private static boolean modVersionStartsWith(String modId, String prefix) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById(modId);
        return file != null && !file.getMods().isEmpty() && file.getMods().get(0).getVersion().toString().startsWith(prefix);
    }

    /** Whether a mod is loading in version {@code first} or a later one. */
    private static boolean modVersionFrom(String modId, String first) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById(modId);
        return file != null && !file.getMods().isEmpty() && file.getMods().get(0).getVersion().compareTo(new DefaultArtifactVersion(first)) >= 0;
    }

    /**
     * Whether a mod is loading in the line {@code line}: its version is {@code line} itself or {@code line} followed by
     * anything but a digit ({@code "1.0"} takes 1.0, 1.0.3 and Panorama Screens' "1.0+forge+mc1.20", not 1.01 or 1.1).
     */
    private static boolean modVersionInLine(String modId, String line) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById(modId);
        if (file == null || file.getMods().isEmpty()) return false;
        String version = file.getMods().get(0).getVersion().toString();
        return version.equals(line) || (version.startsWith(line) && !Character.isDigit(version.charAt(line.length())));
    }

    /**
     * Whether the Aether 1.20.1-1.5.2 or a later build is loading (its versions read "1.20.1-1.5.2-neoforge"): the build
     * its saved-health repair was written against and those after it, until one that checks for death is known.
     */
    private static boolean isAetherFrom152() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById("aether");
        if (file == null || file.getMods().isEmpty()) return false;
        String version = file.getMods().get(0).getVersion().toString();
        if (!version.startsWith("1.20.1-")) return false;
        String[] parts = version.substring("1.20.1-".length()).split("[^0-9]+");
        if (parts.length < 3) return false;
        int major, minor, patch;
        try {
            major = Integer.parseInt(parts[0]);
            minor = Integer.parseInt(parts[1]);
            patch = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return false;
        }
        return major > 1 || (major == 1 && (minor > 5 || (minor == 5 && patch >= 2)));
    }

    /** Whether Clockwork 0.5.x is loading (its versions read "0.5.6" or "1.20.1-0.5.8-forge-..."). */
    private static boolean isClockwork05() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById("vs_clockwork");
        if (file == null || file.getMods().isEmpty()) return false;
        String version = file.getMods().get(0).getVersion().toString();
        return version.startsWith("0.5.") || version.contains("-0.5.");
    }

    /** Whether any mod file carries this class (a library a mod bundles, like Multiworld's Fantasy). */
    private static boolean hasClassFile(String path) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        for (ModFileInfo file : mods.getModFiles()) {
            try {
                if (java.nio.file.Files.exists(file.getFile().findResource(path.split("/")))) return true;
            } catch (RuntimeException ignored) {
                // a file that can't be looked into carries nothing we need
            }
        }
        return false;
    }

    /** Whether a mod is in FML's loading list (mixin plugins run before {@code ModList} exists). */
    private static boolean hasMod(String modId) {
        LoadingModList mods = LoadingModList.get();
        return mods != null && mods.getModFileById(modId) != null;
    }

    /** VS's version from FML's loading list (mixin plugins run before {@code ModList} exists), or null without VS. */
    private static String vsVersion() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return null;
        ModFileInfo vs = mods.getModFileById("valkyrienskies");
        if (vs == null || vs.getMods().isEmpty()) return null;
        return vs.getMods().get(0).getVersion().toString();
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    private static boolean summaryLogged;

    @Override
    public List<String> getMixins() {
        // called once Mixin has asked about every mixin of the config: one line on the patches
        if (!summaryLogged) {
            summaryLogged = true;
            net.camacraft.camafy.patch.Patches.logSummary();
        }
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // by name and without a check of its own: nothing else would say that crates lose their items again
        if (mixinClassName.equals("net.camacraft.camafy.mixin.quark.CrateStorageMixin") && targetClass.methods.stream().noneMatch(m -> m.name.equals("itemHandler"))) {
            LoggerFactory.getLogger("Camafy").warn("Camafy: this version of Quark keeps its crates' items another way; the patch quark_crate_storage does nothing for it");
        }
    }
}
