package net.camacraft.camafy;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.client.CamafyClient;
import net.camacraft.camafy.compat.gravity.CamafyGravity;
import net.camacraft.camafy.compat.thirst.LiquidDrinks;
import net.camacraft.camafy.compat.vs.CamafyVs;
import net.camacraft.camafy.minigame.CamafyMinigames;
import net.camacraft.camafy.weather.CamafyWeather;
import net.camacraft.camafy.weight.CamafyWeight;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

/**
 * Camafy: the shared library behind Cama's mods. It adds no content and owns two optional network
 * channels, for weather cells and for drinking liquids by hand; it only provides the pieces each mod
 * used to carry its own copy of.
 *
 * <p>Each feature area wires itself up from its own {@code init} so the areas stay independent.
 */
@Mod(Camafy.MODID)
public final class Camafy {
    public static final String MODID = "camafy";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Camafy(FMLJavaModLoadingContext context) {
        CamafyConfig.register(context); // camafy-common.toml: Valkyrien Skies and Thirst Was Taken
        CamafyVs.init(context);
        CamafyGravity.init(context);
        CamafyWeight.init(context);
        CamafyMinigames.init(context);
        CamafyWeather.init(context);
        LiquidDrinks.init();
        net.camacraft.camafy.liquid.logging.FluidLogging.init();
        net.camacraft.camafy.liquid.coating.Coatings.init(); // liquids.coatings: bodies stay covered in the liquid they were in
        net.camacraft.camafy.world.BlockMarks.register(); // marks on block positions that mods leave for each other (0.1.40)
        // worlds made while the server runs (Multiworld/Fantasy): their level events, and VS Genesis planets for them (0.1.46)
        net.camacraft.camafy.compat.fantasy.FantasyWorlds.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.compat.genesis.GenesisRuntimePlanets.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.compat.genesis.GenesisLocalTime.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.compat.genesis.Celestials.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.compat.genesis.StarHeat.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.compat.space.SuitBreathing.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch space_suit_air: a whole suit that gives air does not drown (0.1.158)
        net.camacraft.camafy.compat.genesis.PlanetCommand.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.world.ClosedDimensions.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.world.DimensionRedirects.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.world.WorldRemovals.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.combat.Combat.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // combat tags and log-out bodies (0.1.51)
        net.camacraft.camafy.combat.CombatCommand.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.command.CamafyCommands.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        // staff permissions (permission.Permissions): Forge collects them as a server starts
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.permission.Permissions::gather);
        net.camacraft.camafy.command.SummonMultiples.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // /summon pig*12, zombie,spider (0.1.53)
        net.camacraft.camafy.tick.TickNet.init(); // camafy:tick: the tick rate and freeze state to clients (0.1.57)
        net.camacraft.camafy.tick.TickRates.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.command.TickCommand.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // 1.20.3's /tick (0.1.57)
        net.camacraft.camafy.compat.genesis.BodyLanding.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS);
        net.camacraft.camafy.compat.genesis.RocketDestinations.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Ad Astra's rockets to Genesis' bodies (0.1.106)
        net.camacraft.camafy.season.impl.SeasonClock.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // one season clock, Serene Seasons driven (0.1.59)
        net.camacraft.camafy.compat.sereneseasons.OutOfSeasonBoneMeal.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch out_of_season_bone_meal: why bone meal failed (0.1.162)
        net.camacraft.camafy.chat.LocalChat.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // local text chat, /ch (0.1.65)
        net.camacraft.camafy.chat.ClientTextFilters.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // camafy:textfilter: the word lists and each player's mode to clients (0.1.143; nothing until a mod registers the lists)
        net.camacraft.camafy.chat.ChatControl.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // /chat clear|off|on|slow and camafy:chatcontrol (0.1.143, patch chat_control)
        net.camacraft.camafy.compat.waterframes.WaterFramesLinks.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch waterframes_links: the server's list of sites for WaterFrames 3, camafy:waterframes (0.1.144)
        net.camacraft.camafy.compat.voicechat.TeamVoice.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // team voice over Simple Voice Chat, /teamvoice (0.1.65; nothing without SVC)
        net.camacraft.camafy.npc.NpcLooks.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // shown entities' list entries leave the player list (0.1.66)
        net.camacraft.camafy.bans.ItemBans.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // item bans: /itemban, recipes, inventories, pickups, use, placing (0.1.70)
        net.camacraft.camafy.bans.MatchView.init(); // a per-player JEI view of a minigame's items (0.1.82)
        net.camacraft.camafy.enchant.EnchantControl.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // enchantment control, camafy-enchantments.json, /enchantments (0.1.109)
        net.camacraft.camafy.itemstats.ItemStats.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // item stats changed live: /itemstats, camafy-itemstats.json (0.1.134, patch item_stats)
        net.camacraft.camafy.mobequipment.MobEquipment.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // what mobs spawn with: camafy-mobequipment.json, /mobequipment (0.1.134, patch mob_equipment)
        net.camacraft.camafy.field.Fields.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // camafy:field: areas shown as an animated wall, a minigame's zone (0.1.100)
        net.camacraft.camafy.region.RegionSelections.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // the staff's region selection tool (0.1.134): idle until a mod hands the tool out
        net.camacraft.camafy.compat.pingwheel.ShipPings.init(); // camafy:pings: a ping on a ship moves with it (0.1.167, patch ping_wheel_ships)
        net.camacraft.camafy.map.MapMarkers.init(); // camafy:markers: places a server shows on players' maps as Xaero waypoints (0.1.136; nothing until a mod shows a group)
        net.camacraft.camafy.minigame.ui.MatchUiNet.init(); // camafy:matchui: a match's HUD widgets and waypoints on a client with Camafy (0.1.94; clientbound only since 0.1.95)
        net.camacraft.camafy.minigame.MechanicGates.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // camafy:mechanics: refusals of mechanics clients make (0.1.95)
        net.camacraft.camafy.compat.combatroll.CombatRolls.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Combat Roll refused and tuned by a host (0.1.95)
        net.camacraft.camafy.compat.goprone.ProneRules.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Go Prone refused by a host (0.1.95)
        net.camacraft.camafy.compat.matchswitches.MatchSwitches.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Carry On, Vein Mining, Multimine, Waystones refused by a host (0.1.95)
        net.camacraft.camafy.compat.xaero.XaeroMapRules.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Xaero's minimap and world map refused by a host (0.1.126)
        net.camacraft.camafy.screen.ServerScreens.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // camafy:screen: screens the server defines and opens on clients, /screen (0.1.95)
        net.camacraft.camafy.screen.MerchantButtons.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // buttons server mods add to the merchant screen (0.1.116; nothing until one registers)
        net.camacraft.camafy.economy.Economy.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // the economy hook, its stand-in and /camafy money (0.1.96)
        net.camacraft.camafy.economy.travel.TravelQuotes.init(); // camafy:travel: the price of each trip of an open travel menu, for its list (0.1.107)
        net.camacraft.camafy.announce.Announcements.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // server announcements, /announce, camafy-announcements.json (0.1.108)
        net.camacraft.camafy.news.News.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // news and patch notes from the website, /news, /patchnotes, what's new (0.1.147; nothing until [news] url is set)
        net.camacraft.camafy.network.Disconnects.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // camafy:session: why each player left, quit, lost or kicked (0.1.97)
        net.camacraft.camafy.storage.Storage.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // shared storage: local, network (the hub) or database, /camafy storage (0.1.98)
        net.camacraft.camafy.clientmods.ClientMods.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // mods every client must have, True Darkness's settings to clients (0.1.74)
        net.camacraft.camafy.compat.enigmaticgraves.Graves.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Enigmatic Graves: a host's graves rule, Warzone graves robbed after a day (0.1.107)
        net.camacraft.camafy.compat.enigmaticgraves.GraveFinders.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Enigmatic Graves: a grave finder only after a death that made a grave (0.1.143)
        net.camacraft.camafy.compat.champions.ChampionStages.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // Champions follows Majrusz's per-player difficulty stages (0.1.109)
        net.camacraft.camafy.mob.herd.Herds.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // herds panic together and sometimes fight back, camafy-herds.json, /herds (0.1.112)
        net.camacraft.camafy.interact.RefusedUses.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // a refused use puts the item back in the hand (0.1.138, refused_use_resync)
        net.camacraft.camafy.compat.thesift.SiftTimeNames.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // The Sift's tides out of /time set (0.1.138, sift_time_names)
        net.camacraft.camafy.enchant.command.EnchantSetCommand.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // /enchant sets, replaces and removes (0.1.152, enchant_command)
        net.camacraft.camafy.minigame.AdminBypass.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // /adminbypass: top staff pass every match refusal (0.1.137)
        net.camacraft.camafy.combat.blame.KillCredit.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // kills by hazards players made credited to them, camafy-killcredit.json, /killcredit (0.1.112)
        net.camacraft.camafy.tooltip.TooltipCommands.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // /camafy tooltip: plain or per-item hidden lines on a held item (0.1.132)
        net.camacraft.camafy.compat.thirst.purity.WaterPurityByPlace.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch water_purity_by_place: Thirst Was Taken's water purity by dimension and biome, camafy-waterpurity.json, /waterpurity (0.1.154)
        net.camacraft.camafy.portal.ticket.DimensionTickets.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch dimension_tickets: one item opens the portals to other dimensions, camafy-portals.json, /portalticket (0.1.154)
        net.camacraft.camafy.portal.DyedPortals.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch dyed_portals: nether portals dyed by creative players and staff, camafy:portals (0.1.128)
        net.camacraft.camafy.social.DisplayNames.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // a shown name a mod gives a player, camafy:names (0.1.134; nothing until a mod sets one)
        net.camacraft.camafy.skin.PlayerSkins.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // another signed skin on a player, camafy:skin (0.1.134; nothing until a mod sets one)
        net.camacraft.camafy.protection.LoginProtection.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch login_protection: protected until in control after a login, a hop or a dimension change, camafy:protection (0.1.129)
        net.camacraft.camafy.compat.digging.DigSync.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch multimine_digging: digs of blocks that stay (TreeChop) kept in step with Multimine (0.1.138)
        net.camacraft.camafy.compat.fallingtrees.TreeHandOver.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // patch fallingtrees_treechop: Falling Trees 1.x fells what TreeChop chopped through (0.1.170)
        net.camacraft.camafy.restraint.BoundPlayers.init(net.minecraftforge.common.MinecraftForge.EVENT_BUS); // bound players: their pose, hands and chain on every client, camafy:bound (0.1.158; nothing until a mod binds one)
        if (FMLEnvironment.dist.isClient()) CamafyClient.init(context);
        logBundledLibraries();
    }

    /**
     * One log line on which Flywheel loaded and whether the copy Camafy's release jar nests is still
     * needed (the BUNDLED FLYWHEEL block in build.gradle: it keeps Create 6 off the Flywheel 1.0.4
     * Vanillin nests). Reads Forge's mod list and the jar-in-jar metadata of the loaded mod files only:
     * nothing in Camafy uses Flywheel. Says nothing when Flywheel is absent and nothing is bundled.
     */
    private static void logBundledLibraries() {
        try {
            var mods = net.minecraftforge.fml.ModList.get();
            var camafyFile = mods.getModFileById(MODID);
            String camafyJar = camafyFile == null ? "" : camafyFile.getFile().getFileName();
            String bundled = null;
            java.util.List<String> older = new java.util.ArrayList<>();
            for (var info : mods.getModFiles()) {
                java.util.List<String> nested = nestedFlywheels(info.getFile());
                if (info.getMods().stream().anyMatch(m -> MODID.equals(m.getModId()))) {
                    if (!nested.isEmpty()) bundled = nested.get(0);
                    continue;
                }
                for (String v : nested) older.add(info.getFile().getFileName() + " " + v);
            }
            final String ours = bundled;
            if (ours != null) {
                var floor = new org.apache.maven.artifact.versioning.DefaultArtifactVersion(ours);
                older.removeIf(e -> new org.apache.maven.artifact.versioning.DefaultArtifactVersion(
                        e.substring(e.lastIndexOf(' ') + 1)).compareTo(floor) >= 0);
            }
            var flywheel = mods.getModContainerById("flywheel");
            if (flywheel.isEmpty()) {
                if (ours != null) LOGGER.warn("[Camafy] bundles Flywheel {}, but no Flywheel loaded", ours);
                return;
            }
            String version = flywheel.get().getModInfo().getVersion().toString();
            String uri = String.valueOf(flywheel.get().getModInfo().getOwningFile().getFile().getFilePath().toUri());
            // a jar of its own in the mods folder ("file:"), or nested in another mod's jar ("jij:")
            boolean standalone = !uri.startsWith("jij:");
            java.util.regex.Matcher outer = java.util.regex.Pattern.compile("([^/]+\\.jar)(%23\\d+)?!").matcher(uri);
            String from = standalone ? uri.substring(uri.lastIndexOf('/') + 1).replace("%20", " ") + " (a mod of its own)"
                    : outer.find() ? outer.group(1) + " (nested)" : uri;
            if (ours == null) {
                LOGGER.info("[Camafy] Flywheel {} loaded from {}; Camafy bundles no Flywheel (bundle_flywheel=false)", version, from);
                return;
            }
            if (!camafyJar.isEmpty() && uri.contains(camafyJar)) from = "Camafy's bundled copy";
            int vsOurs = new org.apache.maven.artifact.versioning.DefaultArtifactVersion(version)
                    .compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(ours));
            if (vsOurs < 0) {
                LOGGER.warn("[Camafy] Flywheel {} loaded from {}, older than the {} Camafy bundles: Forge kept the older"
                        + " copy (install Flywheel {} or newer as a mod of its own)", version, from, ours, ours);
            } else if (standalone) {
                LOGGER.info("[Camafy] Flywheel {} loaded from {}, which always wins over nested copies, so Camafy's bundled"
                        + " {} isn't needed (bundle_flywheel can be switched off)", version, from, ours);
            } else if (older.isEmpty()) {
                LOGGER.info("[Camafy] Flywheel {} loaded from {}; no other mod nests an older Flywheel, so Camafy's bundled"
                        + " {} isn't needed any more (bundle_flywheel can be switched off)", version, from, ours);
            } else {
                LOGGER.info("[Camafy] Flywheel {} loaded from {}; Camafy's bundled {} is keeping it there: {} nest{} an"
                        + " older Flywheel (bundle_flywheel)", version, from, ours, String.join(", ", older), older.size() == 1 ? "s" : "");
            }
        } catch (Exception | LinkageError e) {
            LOGGER.info("[Camafy] couldn't tell which Flywheel loaded: {}", e.toString());
        }
    }

    /** The versions of Flywheel a mod file nests (from its jar-in-jar metadata), empty if none. */
    private static java.util.List<String> nestedFlywheels(net.minecraftforge.forgespi.locating.IModFile file) {
        java.util.List<String> found = new java.util.ArrayList<>();
        try {
            java.nio.file.Path meta = file.findResource("META-INF", "jarjar", "metadata.json");
            if (!java.nio.file.Files.exists(meta)) return found;
            var m = java.util.regex.Pattern.compile("flywheel-forge-1\\.20\\.1-([^\"/]+?)\\.jar").matcher(java.nio.file.Files.readString(meta));
            while (m.find()) if (!found.contains(m.group(1))) found.add(m.group(1));
        } catch (Exception e) {
            // unreadable metadata: nothing nested as far as this line goes
        }
        return found;
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
