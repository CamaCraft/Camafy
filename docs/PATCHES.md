# Patches

Camafy can fix bugs in other mods and in Minecraft. It also has a few gameplay features. Each of these is a patch, and all patches are off by default.

## Turning patches on

The settings are in the `[patches]` section of `config/camafy-common.toml`. Use the same settings on the server and on every client, because many patches need both. Restart after a change.

| You want | Settings |
|---|---|
| All patches | `disablePatches = false` |
| Only some | `disablePatches = true`, `enabledPatches = ["ship_redstone", "jei_delete_click"]` |
| All but some | `disablePatches = false`, `disabledPatches = ["local_chat", "combat_logging"]` |

A patch turns itself on when one of your mods needs it. The last column of the list shows which mods those are. `disabledPatches` turns it off even then. `match_rule_hooks` and `waystones_prices` are on in every client by default, but only do something on servers that use them.

`/camafy patches` shows which patches are on and why. `/camafy patches <id>` shows a single one.

A patch for another mod is written for the version line it was tested with, for example Create 6.0. With another version of that mod, Camafy leaves the patch out even when it is on: the game still starts, and the mod runs without the patch. A few simple patches work with any version.

For a test you can override the file with JVM arguments: `-Dcamafy.disablePatches=false`, `-Dcamafy.enabledPatches=a,b` and `-Dcamafy.disabledPatches=a,b`.

## Patches with more settings

The sections in the second column are in `config/camafy-common.toml`, unless it says client. That means `config/camafy-client.toml`. The JSON files are in `config`. [COMMANDS.md](COMMANDS.md) has more on the files and the commands.

| Patches | Settings | Command |
|---|---|---|
| Valkyrien Skies patches | `[valkyrienSkies]` in both files | |
| VS Genesis patches | `[genesis]` | `/planet` |
| Distant Horizons patches | `[render]` (client) | |
| `ship_shadows`, `bedrock_fog` | `[render]` (client) | |
| `serene_seasons_clock` | `[seasons]` | `/seasons` |
| `create_flywheels` | `[create]` | |
| `champion_stages` | `[champions]` | |
| `warzone_graves` | `[graves]` | |
| `darkness_pinning` | `[darkness]` | |
| `ping_wheel_circle` | `[pingWheel]` | |
| `waterframes_links` | `[waterframes]` | |
| `irons_mana_hud` | `[manaHud]` (client) | |
| `browser_links` | `[browser]` (client) | |
| `update_notices_hidden` | `[updateNotices]` (client) | |
| `chat_history`, `chat_smooth_scroll` | `[chat]` (client) | |
| `local_chat` | `[chat]` | `/ch` |
| `chat_control` | | `/chat` |
| `team_voice` | `[voice]` in both files | `/teamvoice` |
| `combat_logging` | `[combat]` | `/combat` |
| `login_protection` | `[loginProtection]` | `/camafy protection` |
| `serverbound_limits`, `rate_limit_by_clock`, `join_timeout_grace` | `[network]` | |
| `summon_multiples` | `[commands]` | `/summon` |
| `kill_credit` | `camafy-killcredit.json` | `/killcredit` |
| `herd_panic`, `herd_fight_back`, `herd_baby_carry` | `camafy-herds.json` | `/herds` |
| `mob_equipment` | `camafy-mobequipment.json` | `/mobequipment` |
| `item_stats` | `camafy-itemstats.json` | `/itemstats` |
| `ore_rates` | `camafy-oregen.json` | |
| `dimension_tickets` | `camafy-portals.json` | `/portalticket` |
| `water_purity_by_place` | `camafy-waterpurity.json` | `/waterpurity` |
| `ship_cushions` | entity type tag `camafy:ship_furniture` | |

`throwing_disc_materials` needs a KubeJS startup script. Create the disc item first, then call `ThrowingDiscs.define(item, damage, enchantability, repairTag)` from `net.camacraft.camafy.compat.throwingdisc`.

## Adding a patch

1. Add a `p(...)` entry to `Patches.ALL`. It has the id, a description, the mods it acts on, its mixins, its older switches and the mods that need it. Keep the description short, because `/camafy patches <id>` shows it in the game.
2. In code that isn't a mixin, check `Patches.isOn("<id>")`. Mixins listed in the entry are left out while the patch is off.
3. Run `python tools/patch_table.py --write` to update the list below. `--check` tells you if it is out of date.

## All patches

<!-- patches:start -->

This list is generated from `patch/Patches.java`. Don't edit it here.

*Acts on* is the mod a patch changes. `minecraft` is the game itself. *Older switch* is a JVM argument from earlier versions. Most of them turn off the patch or a part of it with `-D<name>=false`, but `disabledPatches` always works. *Needed by* lists the mods that turn it on by themselves.

### Valkyrien Skies (25)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `ship_redstone` | Redstone signals cross between ships and the world, and from ship to ship. | `valkyrienskies` | `camafy.locksRedstone` |  |
| `ship_fire` | Ships can catch fire, spread it and smother flames under them. | `valkyrienskies` |  |  |
| `ship_jukebox` | A jukebox keeps playing when it becomes part of a ship. | `valkyrienskies` |  |  |
| `ship_currents` | Ships drift with the current of the water. | `valkyrienskies` |  |  |
| `ship_shadows` | Ships cast a soft shadow on the ground, and entities cast theirs on the deck. | `valkyrienskies` |  |  |
| `ship_placement_rotation` | Cushions, sign posts, hat stands and similar items face the right way when you place them on a turned ship. | `valkyrienskies` |  |  |
| `ship_cushions` | Vanilla Backport's cushions stay on the deck and move with the ship. Riders keep their seat when VS Genesis moves the ship between a planet and space. | `valkyrienskies` `vanillabackport` `genesis` |  |  |
| `vs_terrain_scan` | Valkyrien Skies checks fewer chunks each tick, so many loaded chunks cost less. | `valkyrienskies` | `camafy.vsTerrainScanTrace` |  |
| `vs_shipyard_chunks` | Making a new ship holds the server up much less. Light on ships is right at chunk borders. | `valkyrienskies` | `camafy.shipyardGenTrace` |  |
| `vs_ship_carry` | Players and mobs turn with the ship they stand on and are let go when they leave it. Boats on deck stay put when someone touches them. Mobs no longer keep jumping on deck. Works over slow connections too. | `valkyrienskies` | `camafy.wallContactFinishesTheMove` |  |
| `vs_getting_out` | Getting out of a vehicle or a seat on a moving ship leaves you right there, not blocks ahead of it or behind. | `valkyrienskies` |  | `fullstop` |
| `vs_vehicles_aboard` | Boats on a moving ship no longer shake, and on a turned ship they face the right way. | `valkyrienskies` |  |  |
| `vs_reach_aboard` | On a fast ship you can use its doors and levers, break its blocks, reach the mobs on deck and pick up what lies at your feet. | `valkyrienskies` |  |  |
| `vs_dimension_moves` | Ships keep their blocks when they change dimension. Worlds made while the server runs can have ships. | `valkyrienskies` |  |  |
| `antixray_ship_moves` | AntiXray no longer crashes the server when a ship changes dimension. | `antixray` `valkyrienskies` | `camafy.antiXrayShipMoves` |  |
| `vs_packets_on_game_threads` | Players on moving ships no longer crash the server now and then with a ConcurrentModificationException. | `valkyrienskies` |  | `gravityunbound` |
| `vs_ship_physics` | Fixes for ship physics: collisions, air drag on scaled ships, unfrozen ships and moving pistons. Ships stay visible after you respawn. | `valkyrienskies` |  |  |
| `vs_hanging_entities` | Item frames and paintings stay on a turning ship. | `valkyrienskies` |  |  |
| `vs_client_ships` | Client fixes for ships: reloading, faster chunk lookups, upright players in the inventory and the right biome. | `valkyrienskies` | `camafy.blockEntityVisualRenderOrigin` |  |
| `ship_sky_light` | Ships in caves and underground are dark instead of lit by the sky. | `valkyrienskies` | `camafy.shipSkyLight` |  |
| `vs_instanced_ships` | Many ships of the same design are drawn faster. | `valkyrienskies` |  |  |
| `ship_graphics_memory` | Each ship takes much less graphics memory. | `embeddium` `valkyrienskies` | `camafy.shipGraphicsMemory` |  |
| `clockwork_fixes` | Empty Clockwork controllers no longer spin small scaled ships, and Clockwork's F3 lines no longer break the clouds. | `vs_clockwork` |  |  |
| `vmod_fixes` | Two quick pastes in VMod both release their ships, and the schematic preview has textures. | `the_vmod` |  | `valkyriengarages` `gamestart` |
| `ad_astra_ship_gravity` | Ships follow the gravity of Ad Astra's planets. | `ad_astra` |  |  |

### VS Genesis (10)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `genesis_clock` | Smooth orbits, faster star lookups, and /time works with the time of day on each planet. | `genesis` | `camafy.genesisNearestStarCache` | `spaceevents` |
| `genesis_ground_face` | Ships leave a planet on the side their world is on, and the planet below shows that side. | `genesis` | `camafy.genesisGroundFace` | `spaceevents` |
| `genesis_travel` | Ships and entities keep their speed and spin when they travel between a planet and space. | `genesis` |  |  |
| `star_heat` | Stars burn everything that comes close. Space suits and heat-resistant armor lower the damage. | `genesis` |  |  |
| `space_suit_air` | You don't drown in a complete space suit while it has air. | `minecraft` |  |  |
| `body_landing` | Entities that fall onto a planet in space arrive in the sky of its world. | `genesis` |  |  |
| `genesis_riders` | Experimental. Meant to keep players on the deck when a ship travels between a planet and space. | `genesis` | `camafy.genesisRiders` |  |
| `ad_astra_genesis` | Ad Astra's rockets fly to the planets of VS Genesis. | `ad_astra` `genesis` |  |  |
| `genesis_willow_planks` | Withering Willow planks have a texture that other mods can use. | `genesis` | `camafy.genesisWillowPlanks` |  |
| `genesis_sleep_morning` | Sleeping through the night ends at sunrise in the world you sleep in. | `genesis` | `camafy.genesisSleepMorning` |  |

### Seasons and Distant Horizons (22)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `serene_seasons_clock` | Serene Seasons follows Camafy's season clock and leaves the weather to local weather. | `sereneseasons` | `camafy.driveSereneSeasons` `camafy.sereneSeasonsClientDrive` | `moreweathers` |
| `serene_seasons_color_cache` | The colors of grass and leaves cost less with Serene Seasons. | `sereneseasons` |  |  |
| `out_of_season_bone_meal` | When bone meal doesn't work on a crop out of season, a message says which seasons the crop needs. | `sereneseasons` |  |  |
| `dh_season_colors` | Distant terrain has the colors of the season. | `distanthorizons` `sereneseasons` |  |  |
| `dh_lod_block_colors` | Distant terrain has the colors other mods give to blocks. | `distanthorizons` | `camafy.dhLodsTakeBlockColors` |  |
| `dh_lod_near_clip` | Distant terrain starts where the near terrain fades out, and is hidden while you are in a liquid. | `distanthorizons` | `camafy.dhLodsStartAtVanillaFade` `camafy.dhLodsHiddenInFluids` |  |
| `dh_lods_follow_changes` | Distant terrain updates when blocks change, for example flowing water or crops. | `distanthorizons` | `camafy.dhLodsFollowChanges` |  |
| `dh_liquid_colors` | Liquids from other mods have their own color in the distance. | `distanthorizons` |  |  |
| `dh_tint_blocks` | Grass and ferns of some mods no longer turn gray in the distance. | `distanthorizons` | `camafy.dhTintBlocks` |  |
| `dh_lod_columns` | Floating blocks and treetops no longer stretch down to the ground in the distance. | `distanthorizons` | `camafy.dhLodColumns` `camafy.dhLodColumnGap` |  |
| `dh_chunk_garbage` | Distant Horizons no longer fills the memory where the ground itself gives light, such as Dimensional Doors' Limbo. | `distanthorizons` | `camafy.dhChunkGarbage` |  |
| `dh_weather_fog_terrain` | Distant terrain no longer shows through the fog of a weather. | `distanthorizons` `embeddium` |  |  |
| `effect_fog_terrain` | Distant terrain no longer shows through walls during darkness and blindness. | `embeddium` |  |  |
| `effect_sky_hidden` | The sky is hidden during darkness and blindness, also on the planets of VS Genesis. | `minecraft` |  |  |
| `chunksfadein_dh` | Chunks Fade In 3.0.25 works with Distant Horizons 3.3 and 3.4. Later versions don't need this. | `chunksfadein` | `camafy.chunksFadeInDhStandDown` `camafy.chunksFadeInDhRepair` |  |
| `chunksfadein_dh35` | Distant Horizons 3.5 draws its LODs with Chunks Fade In 3.0.30 installed. | `chunksfadein` |  |  |
| `chunksfadein_lod_uniform` | Better frame rates with Chunks Fade In, Distant Horizons and Colorful Lighting or a shader pack. | `chunksfadein` | `camafy.chunksFadeInLodUniformsOnDhProgramOnly` |  |
| `renderscale_gui_scale` | Menus have the right size and position with RenderScale and a fractional GUI scale. | `renderscale` | `camafy.renderScaleGuiScale` |  |
| `renderscale_fabulous` | Water, glass, clouds, particles and dropped items show with RenderScale and Fabulous graphics. | `renderscale` |  |  |
| `renderscale_opaque_copy` | The sky no longer shows trails of earlier frames with RenderScale. | `renderscale` | `camafy.renderScaleOpaqueCopy` |  |
| `zpl_server_ponder` | Clockwork's gas thrusters and ducts work on a dedicated server with Zero Point Labs 1.5.0. | `zpl` |  |  |
| `zps_flames_wait_for_no_chunk` | Flames of Zero Point Systems no longer slow the server down while chunks load. | `zps` |  |  |

### Weather compat (14)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `particle_rain_local_weather` | Particle Rain and Pretty Rain follow the local weather. | `particlerain` | `camafy.particleRainFollowsLocalWeather` | `moreweathers` |
| `particle_rain_sprites` | Heavy rain and snow of Particle Rain 4.0 no longer show bits of other textures. | `particlerain` | `camafy.particleRainSpriteMemory` |  |
| `particle_rain_weather_pass` | Local weather is visible together with Particle Rain 4.0.4. | `particlerain` | `camafy.particleRainWeatherPass` | `moreweathers` |
| `particle_rain_local_rain` | Only one kind of rain is drawn in local weather with Particle Rain. | `particlerain` | `camafy.particleRainLocalRain` | `moreweathers` |
| `lightning_blend` | Lightning is bright again when another mod's shader makes it dark gray. | `minecraft` |  |  |
| `flash_under_clouds` | Lightning doesn't light up the whole world for players above the clouds. | `minecraft` |  |  |
| `thirst_local_rain` | Drinking rain follows the local weather. | `thirst` |  | `moreweathers` |
| `carry_on_third_person` | Mobs you carry with Carry On are in your arms in third person with Gravity Unbound. | `carryon` `gravityunbound` | `camafy.carryOnThirdPerson` |  |
| `carryon_on_ships` | Carry On 2.1.6 works on ships: blocks you set down face the right way, and what you drop when you are hit stays aboard. | `carryon` `valkyrienskies` |  |  |
| `thirst_carry_on` | You can't drink by hand while you carry something with Carry On. | `thirst` | `camafy.thirstCarryOn` |  |
| `water_purity_by_place` | Rules for how clean the water is by dimension, biome and height. They are in config/camafy-waterpurity.json. | `thirst` |  |  |
| `thirst_drink_reach` | The server only lets players drink from water within reach. | `thirst` |  |  |
| `thirst_untagged_water` | Water buckets from creative mode, kits or shops no longer crash the server in a furnace. | `thirst` |  |  |
| `thirst_skyroot_bucket` | The Aether's Skyroot bucket keeps the purity of the water you scoop up with it. | `thirst` `aether` |  |  |

### Other mods (63)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `cataclysm_dart_traps` | Dart traps don't shoot in chunks where darts can't move, so darts no longer pile up. | `cataclysm` | `camafy.cataclysmDartTraps` |  |
| `throwing_disc_materials` | A startup script can make throwing discs from other materials. | `throwing_disc` | `camafy.throwingDiscMaterials` |  |
| `aether_dead_revival` | Players who die right after joining stay dead, so the Respawn button works. | `aether` | `camafy.aetherDeadStayDead` |  |
| `jade_locked_storage` | Jade doesn't show what is inside a container locked with Locks Reforged. | `jade` `locks` | `camafy.jadeLockedStorage` |  |
| `smooth_movement_tick_rate` | Mobs move at the right speed with Smooth Movement when you change the tick rate. | `smoothmovement` | `camafy.smoothMovementTickRate` |  |
| `smooth_movement_pull` | Flying mobs no longer sink, and mobs on moons no longer drop too fast, with Smooth Movement on a lagging server. | `smoothmovement` | `camafy.smoothMovementPull` |  |
| `smooth_movement_item_gravity` | Dropped items no longer fly off sideways under turned gravity with Smooth Movement. | `smoothmovement` `gravityunbound` | `camafy.smoothMovementItemGravity` |  |
| `smooth_movement_fast_ticks` | Mobs and players no longer lag behind with Smooth Movement when the server runs faster than normal. | `smoothmovement` | `camafy.smoothMovementFastTicks` |  |
| `stream_splashes` | Splashes of Streams Reflowing no longer leave black squares in riverbeds. | `streamsreflowing` |  |  |
| `jei_delete_click` | In JEI's cheat mode, a click with an item on the cursor deletes it. | `jei` | `camafy.jeiDeleteClick` |  |
| `petrolpark_jei_plugin` | JEI 15.75 starts with Petrolpark's Library 1.4 and shows its recipes. | `petrolpark` `jei` | `camafy.petrolparkJeiPlugin` |  |
| `jei_network_folder` | JEI's bookmarks are the same on every server of a network. | `jei` |  |  |
| `jei_faster_start` | JEI 15.75 starts faster and uses less memory. | `jei` | `camafy.jeiFasterStart` |  |
| `jei_background_start` | You can play while JEI 15.75 is still loading. Its recipes appear a few seconds later. | `jei` | `camafy.jeiBackgroundStart` |  |
| `jer_loot_ahead` | Just Enough Resources loads its data while you connect, so the game doesn't stop for it later. | `jeresources` | `camafy.jerLootAhead` |  |
| `twilight_indicator_blend` | Twilight Forest's quest ram icon no longer makes the effect icons on the HUD look washed out. | `twilightforest` | `camafy.twilightIndicatorBlend` |  |
| `spiffy_hud_order` | Spiffy HUD is drawn above the vignette with Spiffy x Gnetum. | `spiffyxgnetum` | `camafy.spiffyHudOrder` |  |
| `spear_icons` | Spears of Backported Spears have one icon with Flerovium. | `flerovium` `spears` | `camafy.spearIconRepair` |  |
| `irons_mana_hud` | Iron's Spells' mana is shown as ten orbs above the hunger bar, as a ring or as a bar. | `irons_spellbooks` |  |  |
| `heracles_tutorial_off` | No "Discover Quests" message on a new install. | `heracles` | `camafy.heraclesTutorialOff` |  |
| `nerb_recipe_collections` | Recipe books of other mods keep their recipes with Not Enough Recipe Book. | `nerb` | `camafy.nerbRecipeCollections` |  |
| `stellar_view_skies` | Worlds without a sky of their own get a matching one with Stellar View. | `stellarview` |  |  |
| `flywheel_far_plane` | Glass on Create contraptions is visible with VS Genesis. | `flywheel` | `camafy.flywheelFarPlane` |  |
| `flywheel_light_sections` | Flywheel updates light faster. | `flywheel` |  |  |
| `propulsion_draws_once` | Create: Propulsion no longer has everything Flywheel shows drawn twice in every frame. | `createpropulsion` `flywheel` | `camafy.propulsionDrawsOnce` |  |
| `create_flywheels` | Create's flywheels store energy and run on after the power stops. | `create` |  |  |
| `create_smooth_speeds` | Create's turning parts no longer jump when their speed changes. | `create` |  |  |
| `worldedit_block_states` | WorldEdit 7.2.15 starts in packs with blocks that have thousands of states. | `worldedit` | `camafy.worldEditBlockStates` |  |
| `c2me_storage_wake` | Chunks no longer wait up to a second to load with C2ME 0.2.0-alpha.13. | `c2me` |  |  |
| `c2me_chunk_saves` | Chunks keep their last changes, and their containers what is in them, with C2ME 0.2.0-alpha.13, which lost some while it saved chunks on other threads. The threads no longer lock each other up. | `c2me` |  |  |
| `c2me_spare_time_saves` | C2ME 0.2.0-alpha.13 saves changed chunks in the server's spare time, as it means to, and no longer freezes the server there. | `c2me` |  |  |
| `twilight_worldgen_threads` | Twilight Forest's labyrinths and towers no longer crash the server or get holes with C2ME. | `twilightforest` | `camafy.twilightWorldgenThreads` |  |
| `fantasy_worlds` | Worlds made with Multiworld tick from the start and keep their data. /planet create needs this. | `multiworld` |  |  |
| `multiworld_list_per_save` | Multiworld only opens a world in the save it belongs to. | `multiworld` |  |  |
| `multimine_guard` | Multimine only accepts digging within reach and at normal speed. | `multimine` | `camafy.multimineGuard` |  |
| `pneumatic_tube_guard` | A pneumatic tube between a ship and the ground no longer freezes the game, and nobody can stop a server with one. | `petrolpark` | `camafy.pneumaticTubeGuard` |  |
| `quark_crate_storage` | Quark's crates keep their items beside Locks Reforged and on Supplementaries' ropes, and machines no longer copy items out of them. | `quark` |  |  |
| `locks_on_ships` | Locks Reforged no longer puts random locks on the filled chests of a ship that was just built or taken out of a garage. | `locks` `valkyrienskies` |  |  |
| `fallingtrees_treechop` | Falling Trees 1.0 works with TreeChop: a tree is chopped through log by log and falls over at the last chop. | `fallingtrees` `treechop` |  |  |
| `fallingtrees_damage` | What a tree of Falling Trees 1.0 does to somebody counts as done by whoever felled it, so PvP rules and protected zones apply. | `fallingtrees` |  |  |
| `multimine_digging` | Multimine and TreeChop work together without broken progress or leftover cracks. | `multimine` `treechop` | `camafy.digSync` |  |
| `backpack_nesting` | Useful Backpacks can't be put inside each other through a shulker box or a bundle. | `usefulbackpacks` | `camafy.backpackNesting` |  |
| `prone_view_pose` | Players who lie down with Go Prone aim where they look. | `goprone` | `camafy.proneLooksAlongTheView` |  |
| `match_rule_hooks` | Minigames can turn off mechanics of other mods for a player, for example Carry On or Waystones. | `carryon` `veinmining` `multimine` `waystones` `goprone` `combatroll` `pingwheel` `irons_spellbooks` | `camafy.carryOnRules` `camafy.veinMiningRules` `camafy.multimineRules` `camafy.waystonesRules` `camafy.goProneRules` `camafy.combatRollRules` `camafy.pingWheelRouting` `camafy.ironsSpellsAllies` | `gamestart` |
| `ping_wheel_circle` | Pings in the default channel only reach your party, faction, friends or team. | `pingwheel` | `camafy.pingWheelCircle` |  |
| `ping_wheel_waypoints` | Pings show up on Xaero's Minimap and World Map. | `pingwheel` `xaerominimap` | `camafy.pingWaypoints` |  |
| `ping_wheel_ships` | A ping on a ship moves with the ship. | `pingwheel` `valkyrienskies` | `camafy.pingsOnShips` |  |
| `particular_breath_needs_air` | No cold breath where there is no air, such as in space. | `particular` | `camafy.breathNeedsAir` |  |
| `living_horizon_pack` | Living Horizon doesn't show hidden staff or the inventory of mounts. | `livinghorizon` | `camafy.livingHorizonPack` |  |
| `waystones_prices` | The Waystones menu shows the price of each trip. | `waystones` | `camafy.waystonesPrices` | `camaeconomy` |
| `champion_stages` | Champions are fewer and weaker near players at an early stage of Majrusz's Progressive Difficulty. | `champions` `majruszsdifficulty` | `camafy.championStages` |  |
| `warzone_graves` | Other players can take part of the materials from a grave in the Warzone after a day of real time. | `enigmaticgraves` | `camafy.graveRules` |  |
| `grave_finder_new_graves` | You only get a grave finder when your death made a grave. | `enigmaticgraves` |  |  |
| `world_border_far_plane` | The world border is visible with VS Genesis. | `genesis` |  |  |
| `grave_tooltips` | Jade shows who owns a grave, how old it is and how to open it. | `enigmaticgraves` `jade` |  |  |
| `darkness_pinning` | Every player has the server's True Darkness settings. | `darkness` |  |  |
| `vanilla_backport_dry_foliage` | Vanilla Backport's leaf litter uses less memory. | `vanillabackport` |  |  |
| `vanilla_backport_bundle_packets` | Bundles of Vanilla Backport no longer get players kicked for sending too many packets. | `vanillabackport` |  |  |
| `dimdoors_packet_direction` | Particles and effects of Dimensional Doors work on dedicated servers. | `dimdoors` | `camafy.dimdoorsPackets` |  |
| `dimdoors_every_door` | Dimensional Doors copies every mod's doors, so a server and a client with other mod lists agree on them. | `dimdoors` |  |  |
| `panorama_screens_spin` | The panorama of Panorama Screens no longer spins fast after a pause in loading. | `panorama_screens` |  |  |
| `panorama_wide_fov` | Panoramas aren't stretched on ultrawide screens. | `minecraft` `fancymenu` |  |  |
| `waterframes_links` | Players can only save links from allowed websites in WaterFrames blocks. | `waterframes` |  |  |

### The game itself (36)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `local_chat` | Chat only reaches players nearby. /ch switches to the shout, faction and team channels. | `minecraft` | `camafy.chatRouting` `camafy.localChat` |  |
| `chat_routing` | Lets minigames and other mods decide who gets a chat message. | `minecraft` | `camafy.chatRouting` | `gamestart` `camasocial` `camaessentials` `frontiers` |
| `combat_logging` | Players who log out during a fight leave a body that others can kill. Some commands are blocked during fights. | `minecraft` |  |  |
| `text_filters` | The chat filter also checks signs, books, name tags, waystones and claim names. | `minecraft` `waystones` `openpartiesandclaims` |  | `camasocial` |
| `kill_credit` | Kills with lava, fire, TNT, traps and falling blocks count for the player who caused them. | `minecraft` | `camafy.killCredit` | `gamestart` |
| `ore_rates` | Makes chosen ores more or less common in new chunks. The rates are in config/camafy-oregen.json. | `minecraft` | `camafy.oreRates` |  |
| `team_voice` | A key to talk only to your faction or team in Simple Voice Chat. | `voicechat` | `camafy.teamVoice` | `gamestart` |
| `liquid_coatings` | Players, mobs and ships stay wet or covered in a liquid for a while. | `minecraft` |  | `flowfun` |
| `herd_panic` | When one animal of a herd is hurt, the whole herd runs away. | `minecraft` |  |  |
| `herd_fight_back` | A hurt herd animal sometimes attacks instead of running. | `minecraft` |  |  |
| `herd_baby_carry` | Picking up a baby animal with Carry On makes the adults beside it attack. The rest of the herd runs. | `carryon` | `camafy.herdBabyCarry` |  |
| `dimension_tickets` | New portals to the Nether, Aether, Undergarden and Twilight Forest need a ticket item. Set it in config/camafy-portals.json first. | `minecraft` `aether` `undergarden` `twilightforest` | `camafy.dimensionTickets` |  |
| `summon_multiples` | /summon can create several mobs at once, for example pig\*12 or zombie,spider\*5. | `minecraft` |  |  |
| `refused_use_resync` | An item comes back to your hand at once when the server doesn't let you use or place it. | `minecraft` |  |  |
| `sift_time_names` | Removes The Sift's tides from /time set and its suggestions. | `the_sift` |  |  |
| `enchant_command` | /enchant can change and remove enchantments and set levels up to 255. | `minecraft` | `camafy.enchantCommand` |  |
| `generated_waystones` | Waystones in structures of other mods can't be broken if Waystones protects generated ones. | `waystones` | `camafy.generatedWaystones` |  |
| `multiworld_wand_staff` | Only staff can use Multiworld's portal wand, so chopping with a wooden axe shows no messages. | `multiworld` | `camafy.multiworldWandStaffOnly` |  |
| `camera_fluid_cache` | The game checks only once per frame which liquid the camera is in. | `minecraft` | `camafy.fluidInCameraOncePerFrame` |  |
| `skin_lookup_retries` | A skin that failed to load is tried again. | `minecraft` |  |  |
| `loading_error_screen` | Forge's error screen is shown when a mod fails to load. | `forge` |  |  |
| `tab_list_rule` | The player list stays closed in singleplayer when there are player NPCs. | `forge` | `camafy.tabListCountsListedPlayers` | `camafynpcs` |
| `login_read_repair` | Fixes a rare "Timed out" while joining a server. | `minecraft` | `camafy.loginReadRepair` |  |
| `rate_limit_by_clock` | Players aren't kicked for too many packets after the server froze. | `minecraft` |  |  |
| `join_timeout_grace` | Players who are still loading after joining get more time before they time out. | `minecraft` |  |  |
| `serverbound_limits` | Limits how much data a client can send to the server. | `minecraft` |  |  |
| `watchdog_stuck_tick_only` | The watchdog only stops the server when a single tick is stuck, not after many slow ticks. | `minecraft` |  |  |
| `client_worlds_released` | Valkyrien Skies, Point Blank and Sound Physics Perfected no longer keep worlds in memory after you leave them. | `valkyrienskies` `pointblank` `sound_physics_perfected` | `camafy.clientWorldsReleased` |  |
| `mob_equipment` | Rules for the armor and items mobs spawn with. They are in config/camafy-mobequipment.json. | `minecraft` |  |  |
| `item_stats` | Staff can change the stats of weapons, tools and armor in the game with /itemstats. | `minecraft` |  |  |
| `dyed_portals` | Creative players and staff can dye Nether portals. | `minecraft` `colorful_lighting` |  |  |
| `bedrock_fog` | Dark fog near the bottom of the world, as in old versions of the game. | `minecraft` | `camafy.bedrockFogEase` |  |
| `login_protection` | Players can't be hurt for a short time after joining or changing dimension. It ends when they move or act. | `minecraft` |  |  |
| `pointblank_shown_guns` | Point Blank's guns are visible in item frames, on armor stands and in the hands of mobs. | `pointblank` | `camafy.pointBlankShownGuns` |  |
| `pointblank_player_look` | Other players with a Point Blank gun look where they aim. | `pointblank` `playeranimator` | `camafy.pointBlankPlayerLook` | `camafynpcs` |
| `pointblank_frame_guns` | Point Blank's guns can be put into item frames. | `pointblank` | `camafy.pointBlankFrameGuns` |  |

### Chat and text boxes (10)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `emoji_shortcodes` | Modern UI's emoji codes such as `:fire:` work in every text box, not only in the chat. | `modernui` | `camafy.emojiShortcodes` |  |
| `cursor_shapes` | The mouse cursor changes over text fields, buttons and links. | `minecraft` | `camafy.cursorShapes` |  |
| `text_selection` | You can select text with the mouse in text boxes. | `minecraft` | `camafy.textSelection` |  |
| `chat_history` | The chat keeps more messages to scroll back through. | `minecraft` | `camafy.chatHistory` |  |
| `chat_smooth_scroll` | The chat scrolls smoothly. | `minecraft` | `camafy.chatSmoothScroll` |  |
| `chat_tabs` | On servers with chat channels, the chat has a tab for each one with a count of unread messages. | `minecraft` | `camafy.chatTabs` |  |
| `chat_shares_local` | Items you share in chat with Quark only reach the players who can read your chat. | `quark` | `camafy.chatSharesLocal` |  |
| `emoji_presentation` | All emoji have color with Modern UI. | `modernui` | `camafy.emojiPresentation` |  |
| `update_notices_hidden` | Hides chat messages from mods about new versions. The list is in camafy-client.toml. | `minecraft` | `camafy.hideUpdateNotices` |  |
| `chat_control` | Staff can clear, turn off and slow down the chat with /chat. | `minecraft` |  |  |

### The in-game browser (2)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `browser_links` | Web links open in a browser inside the game. Payment and login pages still open in your normal browser. | `rinku` | `camafy.browserLinks` |  |
| `rinku_downloads` | Downloads in the in-game browser are blocked, because they crash the game. | `rinku` | `camafy.rinkuDownloads` |  |

182 patches.

<!-- patches:end -->
