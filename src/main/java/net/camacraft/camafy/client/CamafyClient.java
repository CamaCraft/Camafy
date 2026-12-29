package net.camacraft.camafy.client;

import net.camacraft.camafy.client.camera.CameraShake;
import net.camacraft.camafy.client.gui.hud.XpBarSlot;
import net.camacraft.camafy.client.render.GuiEntityRender;
import net.camacraft.camafy.client.render.ShipShadows;
import net.camacraft.camafy.client.sound.AudioEffects;
import net.camacraft.camafy.client.thirst.LiquidDrinkingClient;
import net.camacraft.camafy.client.weather.ClientWeatherHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Wires up Camafy's client-side helpers. Only called on a physical client.
 *
 * <p>Each helper registers its own listeners here, explicitly, rather than through
 * {@code @EventBusSubscriber}, so everything Camafy does on its own is visible in one place:
 * <ul>
 *   <li>{@link XpBarSlot}: draws the winning XP-bar claim and cancels vanilla's XP and jump bars
 *       while one is showing (nothing happens until a mod claims the slot);</li>
 *   <li>{@link AudioEffects}: applies requested low-pass muffling to game audio (nothing is touched
 *       until a mod requests it; {@link CamafyClientConfig} says where it stands down);</li>
 *   <li>{@link CameraShake}: ticks and applies shakes registered with it;</li>
 *   <li>{@link GuiEntityRender}: its portrait count is cleared at the start of every frame (the
 *       count itself is kept by Camafy's client mixins, see {@code camafy.mixins.json});</li>
 *   <li>{@link ClientWeatherHooks}: keeps the weather cells the server sends, makes the camera the
 *       default weather context, and calls the registered weather renderers (nothing is drawn
 *       until a cell is near);</li>
 *   <li>{@link LiquidDrinkingClient}: crouch + empty hand + right-click on a liquid a mod made
 *       drinkable asks the server for a mouthful (nothing happens for liquids nobody registered);</li>
 *   <li>{@code FluidLogClient}: applies the fluid-logging records the server sends and redraws
 *       those blocks.</li>
 * </ul>
 * The rest of the client toolkit ({@code HudBar}, {@code HudOverlays}, {@code Keys}, ...) is plain
 * library code that runs only when a mod calls it.
 */
public final class CamafyClient {
    private CamafyClient() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(FMLJavaModLoadingContext context) {
        IEventBus forgeBus = MinecraftForge.EVENT_BUS;
        IEventBus modBus = context.getModEventBus();
        CamafyClientConfig.register(context);
        XpBarSlot.bootstrap(forgeBus);
        AudioEffects.bootstrap(forgeBus, modBus);
        CameraShake.bootstrap(forgeBus);
        ClientWeatherHooks.init(forgeBus, modBus);
        net.camacraft.camafy.client.weather.dh.DistantHorizonsWeatherFog.init();
        net.camacraft.camafy.client.weather.dh.DistantHorizonsDepth.init();
        ShipShadows.bootstrap(forgeBus);
        net.camacraft.camafy.client.render.ShipFireRender.bootstrap(forgeBus);
        net.camacraft.camafy.client.vs.instancing.InstancedShips.bootstrap(forgeBus);
        net.camacraft.camafy.client.vs.ShipJukeboxClient.bootstrap(forgeBus);
        net.camacraft.camafy.client.season.ClientSeasons.init(); // camafy:seasons (0.1.59)
        net.camacraft.camafy.client.season.dh.DistantHorizonsSeasonColors.init(forgeBus); // DH's LODs in the season's colours (0.1.59)
        net.camacraft.camafy.client.season.dh.DhLodBlockColors.init(forgeBus); // DH's LODs take the game's block colours (0.1.63)
        net.camacraft.camafy.client.season.dh.DhLiquidColors.init(); // DH's LODs show modded liquids in their own colour (0.1.111)
        net.camacraft.camafy.client.season.dh.DhLodChunkUpdates.init(forgeBus); // DH's LODs take the blocks that change in loaded chunks (0.1.134, patch dh_lods_follow_changes)
        net.camacraft.camafy.client.sereneseasons.SeasonColorCache.init(forgeBus); // Serene Seasons' colours cached per biome, colour and season (0.1.72)
        net.camacraft.camafy.client.vs.ShipBiomes.bootstrap(forgeBus);
        net.camacraft.camafy.client.vs.ShipSkyLight.bootstrap(forgeBus); // ships lit by the sky round them, not the shipyard's (0.1.134, patch ship_sky_light)
        net.camacraft.camafy.client.vs.AboardPlaceClient.bootstrap(); // out of a vehicle on a moving ship: the place on the ship (0.1.170, patch vs_getting_out)
        net.camacraft.camafy.client.vs.ShipPathRidersClient.bootstrap(forgeBus); // a restart path's jump leaves its riders where they are (0.1.138)
        net.camacraft.camafy.client.compat.smoothmovement.SmoothMovementSprints.init(forgeBus); // Smooth Movement's client takes the server for normal again right after a /tick sprint (0.1.134, patch smooth_movement_tick_rate)
        net.camacraft.camafy.client.compat.pingwheel.ShipPingsClient.init(forgeBus); // a ping on a ship moves with it (0.1.167, patch ping_wheel_ships)
        net.camacraft.camafy.client.compat.pingwheel.PingWaypoints.init(forgeBus); // Ping Wheel's pings on Xaero's maps (0.1.164, patch ping_wheel_waypoints)
        net.camacraft.camafy.client.compat.smoothmovement.SmoothMovementFastTicks.init(forgeBus); // Smooth Movement's client draws mobs and players in step while the server ticks faster than 20 a second (0.1.161, patch smooth_movement_fast_ticks)
        net.camacraft.camafy.client.genesis.PlanetTextures.init(forgeBus);
        net.camacraft.camafy.client.genesis.RuntimePlanetsClient.init();
        net.camacraft.camafy.client.genesis.WillowPlanksPack.init(modBus); // Genesis' Withering Willow planks get a texture, so Every Compat's and Supplementaries' blocks of that wood do (0.1.106)
        net.camacraft.camafy.client.texture.Recolours.init(modBus); // textures made from other mods' own art in another material's colours (0.1.107; nothing without config/camafy-recolours.json)
        LiquidDrinkingClient.bootstrap(forgeBus);
        net.camacraft.camafy.client.liquid.FluidLogClient.init();
        net.camacraft.camafy.client.liquid.CoatDrips.init(forgeBus);
        net.camacraft.camafy.client.voicechat.TeamVoiceClient.init(forgeBus, modBus); // the team voice key and its HUD mark (0.1.65; nothing without SVC)
        net.camacraft.camafy.client.chat.ChatChannelKey.init(forgeBus, modBus); // local chat's channel key, sends /ch cycle (0.1.65)
        net.camacraft.camafy.client.chattabs.ChatTabsClient.init(forgeBus); // a chat history per channel, tabs on the chat screen (0.1.152, patch chat_tabs)
        net.camacraft.camafy.client.skin.SkinLookupRetries.init(forgeBus); // a skin lookup that failed is asked for again (0.1.68)
        if (net.camacraft.camafy.compat.ModPresence.isLoaded("jei")) net.camacraft.camafy.client.compat.jei.JeiNetworkFolder.init(forgeBus); // JEI's folder: the entry the player joined by, on every server of a network (0.1.158, patch jei_network_folder)
        net.camacraft.camafy.client.compat.jei.start.JeiBeside.init(forgeBus); // JEI starts beside the game (0.1.165, patch jei_background_start)
        net.camacraft.camafy.client.compat.jer.JerLootAhead.init(forgeBus); // Just Enough Resources' loot tables, loaded while the client connects (0.1.165, patch jer_loot_ahead)
        net.camacraft.camafy.client.bans.BansClient.init(forgeBus, modBus); // item bans: the synced list, the creative tabs, JEI (0.1.70)
        net.camacraft.camafy.client.leak.LeftWorlds.init(forgeBus); // worlds left on the client let go by the mods that held them (0.1.121, patch client_worlds_released)
        net.camacraft.camafy.client.enchant.EnchantClient.init(forgeBus); // enchantment control: the synced rules, books left out of JEI and the tabs (0.1.109)
        net.camacraft.camafy.client.itemstats.ItemStatsClient.init(forgeBus); // item stats: the server's rules, for tooltips and mining (0.1.134, patch item_stats)
        net.camacraft.camafy.client.darkness.DarknessPin.init(forgeBus); // True Darkness's settings held to the server's while connected (0.1.74)
        net.camacraft.camafy.client.compat.spiffyhud.SpiffyHudOrder.init(forgeBus); // Spiffy HUD's elements over the vignette without Gnetum's cache (0.1.103; nothing without Spiffy x Gnetum)
        net.camacraft.camafy.client.screen.ServerScreenClient.init(forgeBus); // screens the server sends (0.1.95; nothing until a server opens one)
        net.camacraft.camafy.client.tooltip.CleanTooltips.init(forgeBus); // plain tooltips on items a server marks, [tooltips] hideLines (0.1.132; nothing until a server marks one or the list names a line)
        net.camacraft.camafy.client.screen.MerchantButtonsClient.init(forgeBus); // buttons a server adds to the merchant screen (0.1.116; nothing until a server sends them)
        net.camacraft.camafy.client.field.FieldsClient.init(forgeBus, modBus); // fields the server shows: the energy wall and the screen tint (0.1.100; nothing until a server sends one)
        net.camacraft.camafy.client.portal.DyedPortalsClient.init(forgeBus, modBus); // dyed nether portals: the dyes the server sends, the portal's model and textures (0.1.128, patch dyed_portals)
        net.camacraft.camafy.client.social.DisplayNamesClient.init(forgeBus); // shown names the server sends, on name tags (0.1.134; nothing until a server sends one)
        net.camacraft.camafy.client.restraint.ClientBoundPlayers.init(forgeBus); // bound players: the pose, no hands, the chain's pull and its drawing (0.1.158; nothing until a server binds one)
        net.camacraft.camafy.client.textfilter.ClientTextFilter.init(forgeBus); // the server's word lists applied where text is drawn, in the player's own mode (0.1.143; nothing until a server sends lists)
        net.camacraft.camafy.client.cursor.CursorShapes.init(forgeBus); // the cursor's shape over boxes, buttons and links (0.1.143, patch cursor_shapes)
        net.camacraft.camafy.client.text.TextSelection.init(forgeBus); // text boxes select by dragging and double clicks (0.1.146, patch text_selection)
        net.camacraft.camafy.client.browser.InGameBrowser.init(forgeBus); // web links open in the in-game browser on Rinku (0.1.147, patch browser_links)
        net.camacraft.camafy.client.skin.PlayerSkinsClient.init(forgeBus); // skins the server gives listed players, swapped at once (0.1.134; nothing until a server sends one)
        net.camacraft.camafy.client.protection.LoginProtectionClient.init(forgeBus); // login protection: tells a server running it when the world is drawn and the first key (0.1.129; nothing until a server asks)
        net.camacraft.camafy.client.map.MapMarkersClient.init(forgeBus); // places a server shows on the maps, as Xaero waypoints (0.1.136; nothing until a server sends a group)
        net.camacraft.camafy.client.compat.invmove.InvMoveScreens.init(modBus); // server screens and dashboards hold the player still under InvMove (0.1.137; nothing without InvMove)
        net.camacraft.camafy.client.minigame.MatchUiClient.init(forgeBus, modBus); // a match's ability keys, HUD widgets and waypoints (0.1.94; nothing until a server sends them)
        net.camacraft.camafy.client.compat.ironsspellbooks.ManaHud.init(forgeBus, modBus); // Iron's Spells' mana as orbs, a ring or a bar (0.1.139, patch irons_mana_hud; nothing without Iron's)
        net.camacraft.camafy.client.compat.pointblank.PointBlankFrameGuns.init(forgeBus); // a right click puts a Point Blank gun in an empty item frame (0.1.152, patch pointblank_frame_guns; nothing without Point Blank 2.2)
        forgeBus.addListener((TickEvent.RenderTickEvent event) -> {
            if (event.phase == TickEvent.Phase.START) GuiEntityRender.resetFrame();
        });
    }
}
