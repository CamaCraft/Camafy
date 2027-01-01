# Camafy changelog

Newest version first. Most repairs and gameplay features are patches, and every patch is off by default. "Patch:" names the one to turn on. [docs/PATCHES.md](docs/PATCHES.md) shows how.

## 0.1.172

- Distant Horizons 3.5 no longer fills the memory in dimensions whose ground gives light, such as Dimensional Doors' Limbo, where the game froze for a second at a time. Patch: `dh_chunk_garbage`.

## 0.1.171

- Dimensional Doors makes its dimensional copy of every mod's doors, whatever order the mods load in. A player whose game left out a mod the server has could be refused with "Missing registry data" for doors the two disagreed on. The server and every player need this version at the same moment. Patch: `dimdoors_every_door`.

## 0.1.170

- Distant Horizons 3.5 draws its LODs with Chunks Fade In 3.0.30 installed. The LOD shader no longer fails to compile. Patch: `chunksfadein_dh35`.
- Players on moving ships no longer crash the server now and then with a `ConcurrentModificationException`. The fix comes from Gravity Unbound and works without it now. Patch: `vs_packets_on_game_threads`.
- With C2ME, chunks no longer lose their last changes when they load again right after they unloaded, when the land beside them is still being made, or when one block in them can't be saved. Places built in new land right before players arrived lost their blocks that way. Patch: `c2me_chunk_saves`.
- With C2ME, containers that keep their items the Forge way, such as Quark's crates, no longer come back empty. It took no more than a chunk that unloaded within 20 seconds of being loaded. Locks Reforged keeps its locks on newly generated chests. Patch: `c2me_chunk_saves`.
- Quark's crates keep their items when Locks Reforged is installed. Everything a player put into one was gone as soon as they closed it. Patch: `quark_crate_storage`.
- Quark's crates also keep their items when a rope or a pulley of Supplementaries moves them, and when a hopper in the next chunk filled them. Machines that take items out of a crate, such as Ad Astra's, no longer get copies. Patch: `quark_crate_storage`.
- With C2ME, the server no longer freezes when blocks such as pneumatic tubes look at others while their chunks are saved. Patches: `c2me_chunk_saves`, `c2me_spare_time_saves`.
- With C2ME, changed chunks are saved within about 20 seconds, as C2ME means to, also where a farm or a hopper changes something all the time. It skipped most of them, so a crash could cost up to five minutes of building. `save-off` now stops these saves too. Patch: `c2me_spare_time_saves`.
- The game no longer stops at the start beside Fluidlogged. With that mod installed, Camafy leaves liquids inside blocks to it.
- Nor does it stop beside other mods that change the same line of the game as Camafy, such as a longer chat history.
- Fixed an error in the log beside mods that change how the HUD is drawn.
- Walking on a fast turning ship goes where you look. Patch: `vs_ship_carry`.
- Sneaking on the spot, or getting up from a seat with the sneak key held, no longer lets go of you on a moving ship. Patch: `vs_ship_carry`.
- Over a slow connection the server knows who stands on a fast ship. They can reach things there, and others see them on deck. Patch: `vs_ship_carry`.
- A boat on a moving ship no longer shoots off when someone stands on it or bumps into it, and neither do they. Stepping off a boat or a car's roof keeps you on the ship as well, and so does standing on one when the ship starts or climbs. Patch: `vs_ship_carry`.
- A boat or mount you ride off a moving deck keeps the ship's speed. Mobs and items that drop to a lower deck no longer slide, and what goes over the stern of a fast ship no longer stops in the air. Patch: `vs_ship_carry`.
- Whatever falls or is knocked off a moving ship always keeps its speed and turn. Now and then it lost one of them. Patch: `vs_ship_carry`.
- A fleeing animal no longer turns round for a moment as it picks its next way. Patch: `herd_panic`.
- Getting out of a car or boat, or up from a seat, on a moving ship leaves you right there. You could land blocks ahead or behind, even beside the ship. The server and players need this version. Patch: `vs_getting_out`.
- On fast ships you can use doors and levers, break blocks, hit mobs on deck and pick up items. The server refused them as out of reach. Patch: `vs_reach_aboard`.
- Falling Trees 1.0 works together with HT's TreeChop: you chop through a tree log by log, and it falls over at the last chop. Patch: `fallingtrees_treechop`.
- What a falling tree does to somebody counts as done by whoever felled it, so PvP rules and protected zones apply (Falling Trees 1.0). Patch: `fallingtrees_damage`.
- Carry On 2.1.6 works on Valkyrien Skies ships without an add-on. You can pick things up on fast ships, blocks you set down face the right way, and what you drop when you are hit stays aboard. Patch: `carryon_on_ships`.
- With Smooth Movement, bees, parrots and other flying mobs no longer sink to the ground while the server lags. Mobs on moons fall as slowly as they should. Patch: `smooth_movement_pull`.
- Glass and slime of a ship no longer vanish behind another ship of the same design, and what is behind a see-through ship can be seen through it. Without Create: Propulsion, the world's water and glass still vanish behind it. Patch: `vs_instanced_ships`.
- Create: Propulsion no longer has contraptions, machines and ships drawn twice in every frame. That cost speed, and made see-through parts too solid. Patch: `propulsion_draws_once`.
- A small ship takes about 1 MB of graphics memory instead of up to 48. Patch: `ship_graphics_memory`.
- A ship flung far out of the world can no longer freeze the server.
- Filled chests on a ship that was just built or taken out of a garage no longer get random locks from Locks Reforged. Patch: `locks_on_ships`.
- Boats on a moving ship no longer shake, and on a turned ship they face the right way. Patch: `vs_vehicles_aboard`.
- With RenderScale and Fabulous graphics, water, glass, clouds, particles and dropped items no longer vanish. Patch: `renderscale_fabulous`.
- Joining a pneumatic tube on a ship with one on the ground no longer freezes the game (Petrol's Parts), and a changed client can't stop a server that way. Patch: `pneumatic_tube_guard`.
- The patch `chat_routing` switches itself on beside CamaCraft Essentials (jail mutes) and CamaCraft Frontiers (faction chat).
- Shared storage: changes a mod makes to one record right after each other are always carried out in that order.
- New API: `ShipEntities.stepOff` keeps whoever gets out of a vehicle on a flying ship on its deck.

## 0.1.169

- Fixed settings that could be lost when an update moved a config file to its new defaults.
- The Distant Horizons patches work with version 3.5 too: grass colors, floating blocks, and where the far terrain starts.
- Sounds of worlds you left are let go with Sound Physics Perfected 1.18 too. Patch: `client_worlds_released`.
- New API: `ShipFireRender.parts` says which parts of a ship burn.

## 0.1.168

- With Particle Rain, it no longer rains around you while you fly above the clouds. Patch: `particle_rain_local_rain`.
- Lightning no longer lights up the land for players above the clouds. Patch: `flash_under_clouds`.
- The shadow under a rider no longer flickers on fast ships or vanishes on tilted and plated ones.
- The server log says when Valkyrien Skies' ship physics falls behind, and what held it up.

## 0.1.167

- Ping Wheel pings on a ship stay on the block you pinged and move with the ship. The server needs this version too. Patch: `ping_wheel_ships`.
- RenderScale no longer leaves trails in the sky. Patch: `renderscale_opaque_copy`.
- Redstone between ships and the world works on dedicated servers with Locks Reforged. Patch: `ship_redstone`.
- `/vs teleport` with a velocity keeps its speed next to another ship or the ground. Patch: `vs_ship_physics`.
- Acting while you fall after a login no longer makes the landing deadly. Patch: `login_protection`.
- Living Horizon no longer shows vanished players. Patch: `living_horizon_pack`.
- With Particular, breath fades above the clouds and is gone in space. Patch: `particular_breath_needs_air`.
- New API: `Air.visibleBreath`, `Air.thinAirRule`, `ShipEntities.reportedOnShip`.

## 0.1.166

- The clouds fit Space Events' new view of the planet below you, at every height. Needs Space Events 0.1.11 and Backported Clouds 1.0.11.
- Arriving from VS Genesis' space, the planet looks the same size before and after.
- New API: `LodFog.thin` thins Distant Horizons' fog for a moment.

## 0.1.165

- You can play while JEI 15.75 is still loading. Its item list appears when it is done. Patch: `jei_background_start`.
- JEI starts faster and uses much less memory. Patch: `jei_faster_start`.
- Just Enough Resources reads its loot tables while you connect. Patch: `jer_loot_ahead`.
- Recipes of banned items no longer show up in JEI after a join.

## 0.1.164

- Ping Wheel's pings are waypoints on Xaero's minimap and world map while they last. Patch: `ping_wheel_waypoints`.

## 0.1.163

- Menus and buttons line up with the mouse again when RenderScale is installed. Patch: `renderscale_gui_scale`.

## 0.1.162

- Bone meal refused on an out-of-season crop now says so and names the seasons it grows in. Patch: `out_of_season_bone_meal`.

## 0.1.161

- With Smooth Movement, mobs and players no longer seem to float when `/tick rate` is above 20. Patch: `smooth_movement_fast_ticks`.
- Grass and ferns no longer turn gray on Distant Horizons' LODs. Patch: `dh_tint_blocks`.
- Tree crowns and floating islands no longer grow columns down to the ground on Distant Horizons' LODs. Patch: `dh_lod_columns`.
- `/adminbypass` also lifts cooldowns, warm-ups and the combat timer. New permission: `camafy.bypass.waits`.
- New API: `ColorPickerScreen`, a color picker for menus. `MatchRoom` and `MatchPolicies.bring` let a mod bring a party into a match.
- New API: `Bypasses.waits`, `AdminBypass.set`, `Air.breathableWorld`, `MatchPolicies.sameMatch` and `PrivateMessages.Handler.layout`. `MatchPolicies.mayUse` takes any entity.

## 0.1.160

- WorldEdit 7.2.15 no longer freezes a server at startup in packs with many blocks. Patch: `worldedit_block_states`.

## 0.1.159

- The bedrock fog fades in and out smoothly, and the sun, moon and stars fade with it. Patch: `bedrock_fog`.
- On VS Genesis' planets, walls no longer turn see-through under darkness or blindness. Patch: `effect_sky_hidden`.

## 0.1.158

- A full space suit gives air: you no longer drown in one. Ad Astra suits use the oxygen in their tank. Patch: `space_suit_air`.
- `/enchant` takes any level up to 255. Enchantment rules leave such levels alone unless a `max_level` rule lowers them. Patch: `enchant_command`.
- Other players see you jump on a ship. Patch: `vs_ship_carry`.
- Particle Rain and the local weather no longer draw two rains at once. Patch: `particle_rain_local_rain`.
- JEI bookmarks survive a relog on a network of servers. Patch: `jei_network_folder`.
- Vanilla Backport's bundles no longer get you kicked for sending too many packets. Patch: `vanilla_backport_bundle_packets`.
- New API: `BoundPlayers` ties a player's hands and leads them on a chain.
- New API: `SpaceSuits.suppliesAir`, `ShipEntities.isAboard`, `ServerNetwork.departures`.

## 0.1.157

- New event: `CombatBodyKilledEvent`, posted when the body of a player who logged out in combat is killed.

## 0.1.156

- Zero Point Systems 2.7 no longer makes the server wait for chunks that are still being generated. Patch: `zps_flames_wait_for_no_chunk`.

## 0.1.155

- New API: lights that run through the rainbow, `LightSource.rainbow(seconds, phase)`.

## 0.1.154

- One item can be the ticket to the Nether, Aether, Undergarden and Twilight Forest: portals open only with it. Set it in `config/camafy-portals.json`. Patch: `dimension_tickets`.
- New command: `/portalticket status|reload`.
- Thirst Was Taken's water purity can depend on dimension, biome and height. See `config/camafy-waterpurity.json` and `/waterpurity`. Patch: `water_purity_by_place`.
- Drinking by hand works only within reach. Patch: `thirst_drink_reach`.
- A water bucket from creative mode or a shop no longer crashes the server in a furnace. Patch: `thirst_untagged_water`.
- The Aether's Skyroot bucket keeps the purity of its water. Patch: `thirst_skyroot_bucket`.
- A dedicated server's watchdog no longer stops a server that is slow but still running. Patch: `watchdog_stuck_tick_only`.

## 0.1.153

- Every chat tab keeps its lines when you switch between servers of a network. Patch: `chat_tabs`.

## 0.1.152

- The chat shows a tab for each channel, with a count of unread lines. Emoji keep their colors. Patches: `chat_tabs`, `emoji_presentation`.
- `/ch <channel> [text]` covers every channel. Each one has `send` and `read` permissions, and `shortcutCommands` adds short commands like `/g`.
- Items shared with Quark reach only the readers of your channel. Mods' update messages stay out of the chat. Patches: `chat_shares_local`, `update_notices_hidden`.
- `/enchant` can change an existing level, and level 0 removes the enchantment. Patch: `enchant_command`.
- Fixes server crashes from Twilight Forest labyrinths with C2ME and from refused WaterFrames links. Patches: `twilight_worldgen_threads`, `waterframes_links`.
- A night slept through under VS Genesis ends at sunrise. Patch: `genesis_sleep_morning`.
- Herds defend a baby taken with Carry On. Point Blank guns fit in item frames. Patches: `herd_baby_carry`, `pointblank_frame_guns`.
- The word filter finds words inside longer or split ones. New API: `AdminBypassEvent`, `PlayerSkins.seenIn`, and item cards with `line_rows`, `dim` and `accent`.

## 0.1.151

- The bedrock fog covers the sky, so a large cave stays dark when you look up. Patch: `bedrock_fog`.
- Distant Horizons' LODs no longer show through cave walls under darkness or blindness. Patch: `effect_fog_terrain`.

## 0.1.150

- A download in the in-game browser or in FancyMenu's web pages is refused instead of crashing the game. Patch: `rinku_downloads`.

## 0.1.149

- Swimming at the surface in foggy weather no longer makes the fog jump back and forth.
- JEI's search box keeps its focus when you drag a selection out of it. Patch: `text_selection`.

## 0.1.148

- Chunks Fade In 3.0.30 no longer halves the frame rate with Distant Horizons and Colorful Lighting. Patch: `chunksfadein_lod_uniform`.

## 0.1.147

- `/news` and `/patchnotes` show posts from your website, and new updates open once per player. Set `[news] url`; see [docs/NEWS.md](docs/NEWS.md).
- Staff commands for it: `/news refresh|status|reset|whatsnew`.
- Web links open in a browser inside the game (needs Rinku). Its options are under `[browser]` in `camafy-client.toml`. Patch: `browser_links`.
- Payment and sign-in pages still open in your own browser.

## 0.1.146

- Text boxes select text by dragging, double click and shift-click. Patch: `text_selection`.
- Emoji codes like `:fire:` work in `/msg`, `/r` and the messages of other commands. Patch: `emoji_shortcodes`.
- Lightning bolts are no longer dark gray by day. Patch: `lightning_blend`.
- Vanilla Backport's cushions stay on ships. The entity tag `#camafy:ship_furniture` takes other mods' furniture. Patch: `ship_cushions`.
- New API: `DashboardHeader`, the grouped header of dashboard screens.

## 0.1.145

- Works with Distant Horizons 3.4, also together with Chunks Fade In 3.0.25. Patches: `dh_lod_near_clip`, `chunksfadein_dh`.
- Works with FancyMenu 3.11. Patch: `panorama_wide_fov`.
- JEI 15.75 starts when Petrolpark's Library is installed. Patch: `petrolpark_jei_plugin`.
- The cursor shapes work with JEI 15.75. Patch: `cursor_shapes`.
- `/camafy hub` and other aliases of commands without arguments no longer keep players from joining.

## 0.1.144

- Players with a Point Blank gun are drawn looking where they look. Patch: `pointblank_player_look`.
- The mouse cursor also changes over JEI's search box and other mods' buttons and text boxes. Patch: `cursor_shapes`.
- `/chat` commands answer once instead of twice. Patch: `chat_control`.
- Servers can list the sites WaterFrames 3 may show, under `[waterframes]`. The permission `camafy.waterframes.anylink` allows any link. Patch: `waterframes_links`.
- New API: `CursorShapes.Hint` and `CursorShapes.Source` for screens that draw their own buttons.

## 0.1.143

- Experimental patch `genesis_riders`, meant to keep you on deck when VS Genesis takes your ship to or from space.
- Cushions, sign posts and hat stands face the right way when placed on a ship. Patch: `ship_placement_rotation`.
- The chat keeps 1000 messages and scrolls smoothly. Patches: `chat_history`, `chat_smooth_scroll`.
- Staff can clear, slow down or switch off the chat with `/chat`. Patch: `chat_control`.
- Emoji codes work in every text box, and the mouse cursor changes over buttons, links and text. Patches: `emoji_shortcodes`, `cursor_shapes`.
- Fixes Point Blank guns that were invisible on pedestals and in item frames, and the invisible world border with VS Genesis. Patches: `pointblank_shown_guns`, `world_border_far_plane`.
- Enigmatic Graves gives a grave finder only after a death that left a grave. Jade shows whose grave it is. Patches: `grave_finder_new_graves`, `grave_tooltips`.
- `config/camafy-permissions.json` sets the operator level of any permission. New API: `CarryOn.refuseBlocks`, `MechanicRules`, `Area.ofShip`, `ClientTextFilters`.

## 0.1.142

- A dark fog closes in near the bottom of the world, like in old versions of Minecraft. Patch: `bedrock_fog`.

## 0.1.141

- Item bans can be sorted into groups with `/itemban group`. The permission `camafy.itembans.bypass.<group>` lets a player past one group.
- New kinds of item ban: `trade` (traders don't offer the item) and `open` (its placed block can't be used or broken).
- Typing in the search of `/itemban menu` no longer lags.
- New API: a text input on a server screen can set a `pause`.

## 0.1.140

- Iron's Spells' mana orbs show only while you use magic. Patch: `irons_mana_hud`.
- New API: `social.Badges`, badges on player profiles.

## 0.1.139

- Iron's Spells' mana shows as orbs above the hunger bar, or as a ring or bar. Set it under `[manaHud]` in `camafy-client.toml`. Patch: `irons_mana_hud`.
- Ping Wheel's pings reach only your party, faction, friends and match team. New option: `[pingWheel] circle`. Patch: `ping_wheel_circle`.
- Waystones' protection of generated waystones covers other mods' structures, and Multiworld's wand works only for staff. Patches: `generated_waystones`, `multiworld_wand_staff`.
- New API: server screens take `markdown` text and pictures from a `url`. `ThrowingDiscs.define` sets a throwing disc's material (patch `throwing_disc_materials`).

## 0.1.138

- Ships on a path straighten up after a push and carry on after a server restart. New command: `/shippath base`.
- Fleeing animals no longer turn back and forth. New setting in `config/camafy-herds.json`: `commitTicks`. Patches: `herd_panic`, `herd_fight_back`.
- A block or item that the server refuses comes back to your hand at once. Patch: `refused_use_resync`.
- Fixes digging TreeChop's logs, mobs carried with Carry On in third person, and The Sift's tides in `/time set`. Patches: `multimine_digging`, `carry_on_third_person`, `sift_time_names`.

## 0.1.137

- Zero Point Labs works on dedicated servers. Patch: `zpl_server_ponder`.
- `config/camafy-oregen.json` makes ores rarer or more common in new chunks. Patch: `ore_rates`.
- The text filter also covers signs, books, anvils, Waystones and claim names. Patch: `text_filters`.
- New commands: `/adminbypass`, `/setwelcome` and `/shippath view`. `/announce` can play a sound.

## 0.1.136

- New API: `TextFilters` checks text that players write for others to read.
- New API: `MapMarkers` shows a server's places on Xaero's maps.

## 0.1.135

- New API: `Economy` handles several currencies. `Price` reads an amount with its currency from a config.
- New API: `EconomyResult.amount()` is what was really paid. `EconomyControl` can freeze accounts and limit or tax income.

## 0.1.134

- `/itemstats` changes an item's damage, armor or durability while the server runs. `config/camafy-mobequipment.json` sets what mobs spawn with. Patches: `item_stats`, `mob_equipment`.
- Fixes daylight on ships underground, outdated Distant Horizons LODs, and Jade listing what locked containers hold. Patches: `ship_sky_light`, `dh_lods_follow_changes`, `jade_locked_storage`.
- Valkyrien Skies takes less server time when many chunks are loaded. Patch: `vs_terrain_scan`. `/camafy chunks` shows what keeps chunks loaded.
- New API: `Region`, `Area`, `ChatFormatter`, `DisplayNames`, `PlayerSkins`, `Vanish`, `PlayerSettings`, `TickStretch`.

## 0.1.133

- Server screens with a Close button no longer show a second × in the corner.
- The swirl inside a dyed portal has the portal's color. Patch: `dyed_portals`.

## 0.1.132

- Server screens have a Back button, and their buttons are wide enough for their labels.
- Hide tooltip lines with `[tooltips] hideLines` in `camafy-client.toml`. `/camafy tooltip` does it for a single item.
- New API: `PlainTooltips.mark` limits an item's tooltip to its name and lore.

## 0.1.131

- Dyed portals give light in their color. Needs Colorful Lighting 2.14.4 or newer. Patch: `dyed_portals`.

## 0.1.130

- Panorama Screens' panorama no longer spins wildly on loading screens. Patch: `panorama_screens_spin`.
- Menu panoramas are no longer stretched on ultrawide screens. Patch: `panorama_wide_fov`.

## 0.1.129

- After a login or a change of dimension, nothing can hurt you until you move or act. Settings: `[loginProtection]`. Patch: `login_protection`.
- New staff command: `/camafy protection`.
- New API: `LoginProtection`, `LoginProtectionEvent`, `MatchPolicy.loginProtection`.

## 0.1.128

- Right-click a nether portal with a dye to color it. Sneak to clear the color. Outside creative mode this needs the permission `camafy.portal.dye`. Patch: `dyed_portals`.
- New command: `/camafy portal color`.

## 0.1.126

- Minigames can switch off Xaero's minimap and world map with the mechanics `xaerominimap:minimap` and `xaeroworldmap:world_map`.

## 0.1.125

- With the Aether installed, players who die right after joining can respawn. Patch: `aether_dead_revival`.
- New API: `social.Parties`, `MatchPolicies.inQueue`, `LocalChat.mayHearRelayed`, `PrivateMessages.handled`.

## 0.1.123

- New API: `PrivateMessages` runs `/msg` for a mod that adds ignore lists, replies or whispers across servers.
- New API: `social.Friends` and `MatchPolicies.matchName`.

## 0.1.122

- Cataclysm's dart traps no longer write to the server log every minute. Patch: `cataclysm_dart_traps`.

## 0.1.121

- The game frees the memory of worlds and servers you have left. Patch: `client_worlds_released`.
- Banned items that Create Connected adds to JEI stay hidden.

## 0.1.120

- Fixes black snow with Colorful Lighting.
- Local weather shows when Particle Rain turns off vanilla's rain and snow. Patch: `particle_rain_weather_pass`.

## 0.1.119

- Players, mobs and ships no longer drip while they are in a liquid. Patch: `liquid_coatings`.

## 0.1.118

- Servers with AntiXray no longer crash when a ship changes dimension. Patch: `antixray_ship_moves`.
- Darts from Cataclysm's traps no longer pile up at the edge of the simulation distance. Patch: `cataclysm_dart_traps`.

## 0.1.117

- New API: `Screens.number` is a text box for whole numbers on a server screen.

## 0.1.116

- New API: `MerchantButtons` adds buttons to the trading screen.

## 0.1.115

- Dimensional Doors' Monoliths no longer fill the server log, and players see their particles. Patch: `dimdoors_packet_direction`.
- Local weather stays out of dimensions without a natural sky. New options under `[weather]`: `naturalDimensionsOnly`, `alsoIn`, `neverIn`.

## 0.1.114

- Vanilla Backport's leaf litter no longer fills the memory while you explore. Patch: `vanilla_backport_dry_foliage`.
- A fleeing herd follows a leader, and its animals set off one after another. Patch: `herd_panic`.
- `/itemban menu` lists the banned items and lets staff take them. New commands: `/itemban take` and `/itemban bypass`.

## 0.1.113

- Fixes black splashes with Streams Reflowing 2.17. Patch: `stream_splashes`.

## 0.1.112

- A kill by lava, a trap, TNT or a similar hazard counts for the player who caused it. Settings: `config/camafy-killcredit.json`. Patch: `kill_credit`.
- A hurt animal alarms its herd, which runs or fights back. Settings: `config/camafy-herds.json`. Patches: `herd_panic`, `herd_fight_back`.
- Item frames and paintings no longer fall off turning ships. Patch: `vs_hanging_entities`.
- New API: `KillCredit.blame` and `BlamedKillEvent`.

## 0.1.111

- Announcements can react to players: a join, a death, an advancement, a new dimension or a command. Rules go in `config/camafy-announcements.json`.
- Modded liquids have their color on Distant Horizons' LODs. Patch: `dh_liquid_colors`.
- You can't drink water by hand while you carry something with Carry On. Patch: `thirst_carry_on`.

## 0.1.110

- Repairs and gameplay changes are now patches, and patches are off by default. Set `[patches] disablePatches = false` in `camafy-common.toml` on the server and on every client.
- `/camafy patches` lists the patches and shows which are on.

## 0.1.109

- `config/camafy-enchantments.json` can disable enchantments, limit their level, or keep them out of tables, trades and loot. New command: `/enchantments`.
- Champions get more common and stronger with the stages of Majrusz's Progressive Difficulty. Settings: `[champions]`. Patch: `champion_stages`.

## 0.1.108

- New command: `/announce`. Timed announcements go in `config/camafy-announcements.json`.
- Spear icons in the hotbar stay correct for the whole session. Patch: `spear_icons`.
- New API: `Announcements`, and `Schedule` for opening times.

## 0.1.107

- Graves in CamaCraft Frontiers' Warzone can be robbed once a day has passed. Minigames decide whether a death leaves a grave. Settings: `[graves]`. Patch: `warzone_graves`.
- Waystones' list shows the price of each trip when an economy mod charges for it. Patch: `waystones_prices`.
- Fixes empty recipe screens with Not Enough Recipe Book, doubled spear icons with Flerovium, and a second Moon on Ad Astra's rocket screen. Patches: `nerb_recipe_collections`, `spear_icons`, `ad_astra_genesis`.
- `config/camafy-recolours.json` recolors textures of installed mods. Traders no longer offer items that are banned from recipes.

## 0.1.106

- Ad Astra's rockets reach VS Genesis' planets and moons. New options: `genesis.rocketsReachGenesisBodies` and `genesis.rocketTiers`. Patch: `ad_astra_genesis`.
- Other players see you look and aim the right way while you lie down. Patch: `prone_view_pose`.
- Item bans also work in single player.
- Withering Willow planks have a texture. Backpacks no longer fit into each other inside a shulker box or bundle. Patches: `genesis_willow_planks`, `backpack_nesting`.

## 0.1.105

- Fixes garbled snowflakes in thunderstorms with Particle Rain. Patch: `particle_rain_sprites`.

## 0.1.104

- Ships no longer get a second shadow under shader packs that draw shadows. New client option: `render.shipShadowsUnderShaderPacks`. Patch: `ship_shadows`.

## 0.1.103

- Spiffy HUD's elements are drawn on top of the HUD again when Gnetum's cache is off. Patch: `spiffy_hud_order`.
- Under shader packs, terrain hides field walls behind it. New client option: `[fields] shaderPacksWithoutWorldDepth`.

## 0.1.102

- Text boxes on server screens keep showing their whole text after an update.

## 0.1.101

- Fixes washed-out status effect icons with Twilight Forest. Patch: `twilight_indicator_blend`.

## 0.1.100

- New API: `Fields` shows an area as an energy wall that players can walk through. Walls can be round or square, and they can move.
- New client options under `[fields]`: `detail`, `screenTint`, `opacity`.

## 0.1.99

- Heracles no longer shows its quest hint on a new install. Patch: `heracles_tutorial_off`.
- New API: `Thirst.set`, `Thirst.setRunning` and `Economy.onChange`.

## 0.1.98

- Shared storage keeps players' records in files, on the network's hub or in MySQL or MariaDB. See [docs/SHARED_STORAGE.md](docs/SHARED_STORAGE.md).
- New commands: `/camafy storage status`, `test` and `migrate`.
- Balances live in the shared storage, so all servers of a network share them.
- New API: `Storage`, and `ServerNetwork.request`, `serve` and `notice` between servers.

## 0.1.97

- With Multi Mine, two players dig a block about twice as fast as one. Patch: `multimine_guard`.
- The server log says whether a player quit, lost the connection or was kicked. New API: `Disconnects`.

## 0.1.96

- Hacked clients can no longer use Multi Mine to break blocks from afar or at once. Patch: `multimine_guard`.
- New API: `Economy`, one currency for all mods. Camafy keeps the balances while no economy mod is installed. Settings: `[economy]`.
- New staff command: `/camafy money`.

## 0.1.95

- New API: `ServerScreens` opens screens that the server defines, from Java, KubeJS or JSON files in `config/camafy/screens`. New command: `/screen`.
- Minigames can switch off or tune Combat Roll, Go Prone, Carry On, Vein Mining, Multimine, Waystones and Ping Wheel. Patch: `match_rule_hooks`.
- In a match, Iron's Spells' attacks spare your team and its heals reach only your team. Patch: `match_rule_hooks`.
- A match's waypoints appear on Xaero's maps. The minigame ability keys are gone.

## 0.1.94

- New API: `MatchUi` gives minigames a HUD with objectives, timers, bars, scores, a kill feed and waypoints.

## 0.1.93

- New API: `MatchPolicies.mayUse` lets a minigame forbid a mod's mechanic.
- New API: `VoiceMutes` mutes a player in Simple Voice Chat.

## 0.1.92

- Players are no longer kicked while their game still loads after joining. New option: `[network] joinTimeoutGraceSeconds`. Patch: `join_timeout_grace`.
- Fixes joins that randomly ended in "Timed out". Patch: `login_read_repair`.
- Mobs in minecarts and boats stay seated when their ship is stored and placed again.
- New API: `ShipCargo` lets a mod's own data travel with a copied ship.

## 0.1.91

- Burning ships follow the fire rules of the zone they are in. Patch: `ship_fire`.
- New API: `MatchPolicies.mayReach`, `MatchPolicies.fireMayTakeHold`, and `CopyOptions` for `ShipSchematics.copy`.

## 0.1.90

- A new ship no longer freezes the server when Streams Reflowing is installed. Patch: `vs_shipyard_chunks`.
- Lag spikes on the server no longer get players kicked by `rate-limit`. New option: `[network] rateLimitByTheClock`. Patch: `rate_limit_by_clock`.

## 0.1.89

- Staff commands have permissions that LuckPerms can hand out. `/camafy permissions` lists them. Operators can still use every command.
- Servers drop connections that send far too large packets. Settings: `[network]`. Patch: `serverbound_limits`.
- Item bans and combat bodies include Curios slots.
- New API: `Permissions` and `ExtraSlots`.

## 0.1.88

- Servers with `[clientMods]` rules refuse clients whose mod list can't be real. New option: `refuseUnreadable`.
- You can't drink a liquid through a wall.

## 0.1.87

- Stained glass, ice, slime and honey show up on Create contraptions with VS Genesis. Patch: `flywheel_far_plane`.

## 0.1.86

- The Sift's ichor can be scooped from waterlogged blocks again.

## 0.1.85

- New API: `LightSource.glow` lights up the entity that carries a light.

## 0.1.84

- New API: `DynamicLights` lets a mod make things shine. Lively Lighting draws the light.

## 0.1.83

- Ships on a path can turn, tilt and change size along the way, or spin. New commands: `/shippath node set` and `/shippath spin`.
- New API: `ShipRef.setScale` and `ShipRef.teleport`.

## 0.1.82

- Ships can fly along a path. New command: `/shippath`. New API: `ShipPaths` and `ShipPathEvent`.
- New API: `MatchView` limits what a player sees in JEI during a match.

## 0.1.81

- Muffled sounds no longer leave their echo behind with Sound Physics Perfected. New client option: `audio.muffleReverb`.

## 0.1.80

- Ships that shrink in VS Genesis' space no longer tumble when Clockwork is installed. Patch: `clockwork_fixes`.

## 0.1.79

- When a ship spins too fast, the log shows its last three seconds of physics.

## 0.1.78

- Arriving at a planet from space no longer makes the view jump back. New option: `genesis.entryMatchesTheView`. Patch: `genesis_travel`.
- Storm clouds are white when seen from above. New client option: `render.stormCloudsWhiteFromAbove`.
- The planet below you, the sky and the way into space agree on which side of the planet you are. Patch: `genesis_ground_face`.
- The log names ships that start to spin too fast.

## 0.1.77

- Chests open their lid again when Flywheel draws them. Patch: `vs_client_ships`.
- Servers can refuse clients by their mods: `[clientMods] forbidden`, `allowedOnly` and `allowed`. Refusals go to a log and to operators.
- New commands: `/clientmods refused` and `/clientmods mods`.

## 0.1.76

- In cheat mode, clicking JEI's item list deletes the item on your cursor, up to JEI 15.62. Patch: `jei_delete_click`.

## 0.1.75

- Fixes black splashes at Streams Reflowing's waterfalls. Patch: `stream_splashes`.

## 0.1.74

- Servers can require mods they don't run themselves: `[clientMods] required`.
- Servers can require True Darkness and set its options for everyone. Settings: `[darkness]`. Patch: `darkness_pinning`.

## 0.1.73

- VS Genesis uses less processor time and memory. Patch: `genesis_clock`.

## 0.1.72

- Serene Seasons' grass and leaf colors cost less frame rate. Patch: `serene_seasons_color_cache`.

## 0.1.71

- Banning or unbanning an item no longer freezes every client.

## 0.1.70

- `/itemban` removes items from recipes, inventories, JEI and the creative menu, or blocks their use. The list is `config/camafy-itembans.json`.

## 0.1.69

- Walking along a wall no longer makes you fall at extreme speed with Valkyrien Skies. Patch: `vs_ship_carry`.

## 0.1.68

- A skin that failed to load is requested again. Patch: `skin_lookup_retries`.

## 0.1.67

- Chunks Fade In no longer costs frame rate when Colorful Lighting draws Distant Horizons' LODs. Patch: `chunksfadein_lod_uniform`.
- Near and far water no longer meet in a hard edge. Patch: `chunksfadein_dh`.

## 0.1.66

- NPCs no longer appear in name suggestions. New option: `[npcLooks] hiddenFromPlayerList`.
- In single player, Tab no longer opens an empty player list. New client option: `[playerList] tabListCountsListedPlayers`. Patch: `tab_list_rule`.

## 0.1.65

- Local chat with talk, shout, faction and team channels. Switch with `/ch`, or start a line with `!`, `#` or `@`. Settings: `[chat]`. Patch: `local_chat`.
- With Simple Voice Chat, hold a key to talk to your faction or match team only. Settings: `[voice]`. New command: `/teamvoice`. Patch: `team_voice`.
- New API: `Teams`, `TeamProvider`, `ChatRouter`.

## 0.1.64

- Weather that brings rain or snow follows the seasons. New API: `WeatherType.Builder.snowLine`.
- A ship held with VMod's physgun stays in your grip on the way to space and back. Patch: `genesis_travel`.
- Distant Horizons' LODs no longer show through water, lava or powder snow while you are in it. Patch: `dh_lod_near_clip`.
- Particle Rain and Pretty Rain follow Camafy's local weather. Patch: `particle_rain_local_weather`.

## 0.1.63

- Grass and leaves on Distant Horizons' LODs match the chunks around you. Patch: `dh_lod_block_colors`.
- Carpets, fences and iron bars no longer look like full blocks a little way off. Patch: `dh_lod_near_clip`.
- A ship that was frozen while spinning stays still when you let it go. New option: `valkyrienSkies.unfrozenShipsStartAtRest`. Patch: `vs_ship_physics`.

## 0.1.62

- With Serene Seasons, chunks and LODs no longer show two different seasons. Patch: `serene_seasons_clock`.
- Clouds fade out as VS Genesis' planet below you fades in.

## 0.1.61

- Clouds no longer reach past the edge of VS Genesis' planet below you.

## 0.1.60

- Weather can start gray and dry, and rain can build up and ease off. New API: `WeatherType.Builder.overcast` and `ServerWeatherCell.setStrengthTarget`.
- Snow piles up as fast as it falls.

## 0.1.59

- Serene Seasons, VS Genesis and More Weathers share one season. New command: `/seasons`. Settings: `[seasons]`. Patch: `serene_seasons_clock`.
- Distant Horizons' LODs change color with the season. Patch: `dh_season_colors`.
- Chunks Fade In 3.0.25 works with Distant Horizons 3.3. Patch: `chunksfadein_dh`.
- New API: `Seasons` answers season, temperature and precipitation.

## 0.1.58

- When a mod fails to load, Forge's error screen says which one. Patch: `loading_error_screen`.

## 0.1.57

- New command: `/tick`, as in Minecraft 1.20.3. Ships and Create's trains follow it. New option: `commands.tickCommand`.
- New API: `TickRates` tells a mod whether its world is frozen.

## 0.1.56

- Shadows stay round on tilted ships. Patch: `ship_shadows`.

## 0.1.55

- With Gravity Unbound, players and mobs on a wall or ceiling have their shadow at their feet.

## 0.1.54

- With Backported Clouds, clouds fade with distance again. Storm clouds have softer edges.

## 0.1.53

- `/summon` takes counts and riding stacks, such as `pig*12` or `zombie,spider`. New options: `[commands] summonMultiples` and `summonLimit`. Patch: `summon_multiples`.

## 0.1.52

- NPCs turn with the gravity around them.

## 0.1.51

- Fighting another player puts you in combat. Teleport commands, Waystones and hub portals are off until it ends. Settings: `[combat]`. New command: `/combat`. Patch: `combat_logging`.
- A player who logs out in combat leaves a body behind. If it is killed, they are dead when they return.
- New API: `Combat`, `NpcLooks` and `ServerNetwork`.

## 0.1.50

- `/planet` creates, moves and deletes planets, moons and stars in VS Genesis' space.
- Stars burn players and melt ships. Whatever falls into a planet lands on it. Patches: `star_heat`, `body_landing`.
- `/dimensions close` shuts a world to travelers. Each save has its own list of Multiworld worlds. Patch: `multiworld_list_per_save`.
- New API: `Celestials`, `CelestialSettings`, `SpaceSuits`, `Melting`.

## 0.1.49

- A solar eclipse on a Multiworld planet no longer draws a huge cube in the sky.

## 0.1.48

- The server does less work while no local weather is around.

## 0.1.47

- Multiworld's worlds no longer run at double speed in the session they were made in. Patch: `fantasy_worlds`.
- On VS Genesis' other planets, `/time set` and sleeping use the local time. New option: `genesis.localTimeOnPlanets`. Patch: `genesis_clock`.
- Stellar View's stars show in Multiworld's worlds. Patch: `stellar_view_skies`.

## 0.1.46

- Worlds that Multiworld makes while the server runs work without a restart, also with Distant Horizons. Patch: `fantasy_worlds`.
- Multiworld's worlds can be planets in VS Genesis' space. New option: `genesis.runtimeWorldPlanets`.
- Planets without a picture look like Earth or the Moon. New client option: `genesis.planetTextureFallback`.
- A ship that moves to another dimension is saved there. Patch: `vs_dimension_moves`.

## 0.1.45

- Making or deleting a Multiworld world no longer crashes the game with Valkyrien Skies. Patch: `vs_dimension_moves`.
- Vanilla rain stays out of Multiworld's worlds while a weather mod replaces it.
- New API: `Dimensions` tells what kind of world a dimension is and reads dimension lists from a config.

## 0.1.44

- New API: `ShipSchematics` copies, removes and pastes ships through VMod, with a preview.
- New API: `DashboardScreen`, `DashboardTheme`, `ThemedButton` and `DashboardLinks` for menus in the CamaCraft look.
- New API: `MatchPolicies.shipsUnprotected` and `ShipRef.setSlug`.

## 0.1.43

- Create's flywheels in a row change direction one by one and pass on their momentum. New options under `[create]`: `flywheelReversal` and `flywheelsExchangeMomentum`. Patch: `create_flywheels`.
- Walking on a turning ship is smooth, and jumping off keeps you turning. Patch: `vs_ship_carry`.
- Mobs no longer jump all the time while they walk on a ship. Patch: `vs_ship_carry`.
- Barrier and light block markers no longer drift in the wind.

## 0.1.42

- Removing the motor from a row of Create's flywheels no longer crashes the game. Patch: `create_flywheels`.
- Particles drift with the wind. New client options under `weather`: `particlesDriftWithWind`, `particleDriftStrength`, `particleDriftExcluded`.
- With Distant Horizons, weather fog closes in smoothly and LODs hide the lightning behind them.
- Drinking by hand follows Thirst Was Taken's `canDrinkByHand`. New option: `thirst.handDrinkingFollowsThirst`.

## 0.1.41

- Weather fog works with Distant Horizons. New client option: `render.weatherFogWithDistantHorizons`.

## 0.1.40

- New API: `BlockMarks` lets mods leave marks on blocks for each other.

## 0.1.39

- Colored lightning lights up the land in its color.
- Storm clouds look dark from far away. New option: `weather.cloudShadeSyncRange`.
- Machines behind one of Create's flywheels speed up and slow down with the wheel. New option: `[create] flywheelFarSideFollowsWheel`. Patch: `create_flywheels`.

## 0.1.38

- Ships no longer turn invisible after you die, and they take on the colors of the biome they are in. Patches: `vs_client_ships`, `vs_ship_physics`.
- Create's flywheels in a row work as one, and spinning them up takes more stress. New options under `[create]`: `flywheelLagSeconds` and `flywheelSpinUpOverstresses`. Patch: `create_flywheels`.
- Clouds overhead stay visible in a thunderstorm, and storm clouds hide the stars.
- New API: `SpawnRules.Builder.farDistance` starts weather far from players, and `WeatherRenderer.boltColor` colors lightning.

## 0.1.37

- Flying a ship into VS Genesis' space no longer freezes the picture. Patches: `vs_client_ships`, `vs_dimension_moves`.
- Create's flywheels slow down faster under load, and changing a motor's speed no longer breaks it. New option: `[create] flywheelStoredEnergy`. Patch: `create_flywheels`.
- Ships no longer drag spectators along or end an elytra flight. Patches: `vs_ship_physics`, `vs_ship_carry`.
- Clouds fade into weather fog. New API: `Air` tells whether a place has air. New option: `air.airlessDimensions`.

## 0.1.36

- Create's flywheels store energy and drive their machines for a while without a motor. Create's parts no longer twitch when their speed changes. Patches: `create_flywheels`, `create_smooth_speeds`.
- Ships drift with rivers, spread fire to each other and take playing jukeboxes along. Patches: `ship_currents`, `ship_fire`, `ship_jukebox`.
- Ships no longer drag players who only come near or walk off. Patch: `vs_ship_carry`.
- Storm clouds look dark from far away, and weather no longer crashes with AsyncParticles. New client option: `render.stormClouds`. New API: `RainDrink`.

## 0.1.35

- Ships soaked in fuel catch fire from a flame nearby, and soaked ships drip. Patches: `ship_fire`, `liquid_coatings`.

## 0.1.34

- A burning ship lights the fuel around it, and burning fuel lights a ship. Patch: `ship_fire`. New API: `LiquidFire.ignite`.

## 0.1.33

- A ship takes a moment to catch fire. The fire then spreads and burns whoever stands on it. Patch: `ship_fire`.
- Liquids leave a coat on players, mobs and ships. Fuel makes them burn easily, water puts them out. New option: `liquids.coatings`. Patch: `liquid_coatings`. New API: `Coatings`.
- Identical ships that are drawn together have the right light. Patch: `vs_instanced_ships`.

## 0.1.32

- Making, loading or joining many ships at once no longer freezes the game or fills its memory. Patch: `vs_shipyard_chunks`.
- C2ME no longer hangs the server while it reads chunks. Patch: `c2me_storage_wake`.

## 0.1.31

- Identical ships are drawn together for better FPS (experimental). New client option: `valkyrienSkies.instancedShips`. Patch: `vs_instanced_ships`.

## 0.1.30

- Automobility's cars weigh as much as real cars.

## 0.1.29

- Fire and explosions near ships no longer freeze the server. Patch: `vs_shipyard_chunks`.

## 0.1.28

- Ships put out the fires they are set down on, and wooden ships catch fire. New options under `valkyrienSkies`: `shipsSmotherFire` and `shipsCatchFire`. Patch: `ship_fire`.
- Buttons, torches and fences on a ship no longer cast a shadow. Patch: `ship_shadows`.

## 0.1.27

- Every group of touching blocks on a ship casts its own shadow. Patch: `ship_shadows`.
- Light blocks in water no longer weigh ships down. Patch: `vs_ship_physics`.

## 0.1.26

- Better FPS in worlds with many ships. New client option: `valkyrienSkies.fastShipChunkLookups`. Patch: `vs_client_ships`.
- Light blocks no longer lift ships out of the water. New option: `valkyrienSkies.weightlessLightBlocks`. Patch: `vs_ship_physics`.

## 0.1.25

- Moving lights near Create's contraptions no longer slow the game down. New client option: `render.flywheelFastLightSections`. Patch: `flywheel_light_sections`.

## 0.1.24

- Camafy contains Flywheel 1.0.6, so Create's contraptions are no longer black next to Vanillin.

## 0.1.23

- New API: `PhysicsOwnership.heldOutrightByOther` tells whether another mod controls all of an entity's motion.

## 0.1.22

- Slabs, stairs, fences and the like hold a mod's liquid as they hold water. New option: `liquids.fluidLogging`. New API: `FluidLogging`, `FluidLogHost`.
- A redstone block on a ship powers the dust or rail it rests on. Patch: `ship_redstone`. New API: `ShipRedstone.sameCellSignal`.

## 0.1.21

- Players can drink a mod's liquids by hand with Thirst Was Taken. Settings: `[thirst]`. New API: `Thirst`, `LiquidDrink`.

## 0.1.20

- Redstone works between ships and the world, and from ship to ship. New option: `valkyrienSkies.redstoneBridge`. Patch: `ship_redstone`.
- Each ship has one round shadow that sits right under it. Patch: `ship_shadows`.
- New API: `LiquidProperties.solidAboveMps` for liquids that act solid when hit at speed.

## 0.1.19

- Pistons no longer fling ships. New option: `valkyrienSkies.movingPistonsPassThrough`. Patch: `vs_ship_physics`.
- Fixes a crash when blocks change where a ship was before it moved to another dimension. Patch: `vs_dimension_moves`.
- VMod's physgun no longer throws ships out of lava. Patch: `vs_ship_physics`.
- New API: `Ships.connected` and `Ships.joined` tell which ships are held together.

## 0.1.18

- Small ships no longer launch themselves, and collisions no longer give ships extra speed. New options under `valkyrienSkies`: `scaledShipFixes` and `contactGovernor`. Patch: `vs_ship_physics`.
- Ships cast a shadow, and players and mobs cast theirs on the deck. New client options under `render`: `shipShadows` and `entityShadowsOnShips`. Patch: `ship_shadows`.
- New API: `ShipRef.physicalMass`, `ShipCollision.Contact.approachBeforeMps` and `LiquidFire`.

## 0.1.17

- New API for liquids: `LiquidProperties`, `Liquids`, `LiquidReactions` and `LiquidGravity`.
- New API: `Gravity.cardinalDownAt` and `Gravity.strengthAt` tell which way and how hard gravity pulls at a place.

## 0.1.16

- Local weather grows and shrinks smoothly, and several weather sounds together are no louder than one.
- New command: `/weather influence`. New API: `Influences` lets mods affect each other's weather.
- New API: `WeatherType.Builder.skyCover`, `Weathers.skyCoverAt` and `BlobShadow`.

## 0.1.15

- Muffled sounds no longer click in VS Genesis' space. New client option: `audio.foreignMuffledDimensions`.
- New API: `AudioEffects.setChannelLowPass`, `Weathers.skyDarkeningAt`, `ShipRef.slug` and `ShipRef.customName`.

## 0.1.14

- What a resized player carries is as light or heavy as the player's size.

## 0.1.13

- New API for throws and casts that are charged: `HoldStrain`, `AimScatter`, `HandTremor` and `ChargeBar`.
- Less server lag near ships.

## 0.1.12

- New API: `ShipEntities.letGo` frees an entity from the ship that carries it. `Gravity.ridesShipField` tells whether gravity holds it there.
- Fixes a server crash with local weather and mods that use fake players.

## 0.1.11

- Local weather: a mod's weather can cover only a part of the world. New API: the `weather` package. `/weather` starts, lists and clears it.

## 0.1.10

- New API: `ShipJoints` glues ships to each other or to the ground.

## 0.1.8

- Ships feel Ad Astra's gravity on its planets and in orbit. New option: `valkyrienSkies.adAstraShipGravity`. Patch: `ad_astra_ship_gravity`.

## 0.1.7

- `Gravity.strength` includes Ad Astra's planets, VS Genesis' space and the entity's own gravity.
- New API: `Gravity.acceleration`, `Gravity.isWeightless`, `Gravity.ambientStrength`, `GravitySources` and `ShipRef.gravity`.

## 0.1.6

- The weight of players and mobs follows their size, for example with Pehkui.
- New API: `EntityScale`.

## 0.1.5

- New API: `Impulses` changes the speed of an entity that another mod moves.

## 0.1.4

- Carried items weigh far less. New option: `carriedWeightFraction`.
- The player in the inventory stays upright on a ship's seat.

## 0.1.3

- New API: `Gravity.isAnchored`, `GuiEntityRender` and `ShipEntities.drawnWithShipTransform`.
