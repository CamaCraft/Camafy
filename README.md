# Camafy

Camafy is the shared library behind the CamaCraft mods for Minecraft Forge 1.20.1. It holds the code those mods would otherwise each carry a copy of: facades over Valkyrien Skies, gravity and VS Genesis; liquids and fluid-logging; local weather and seasons; the tick rate; dynamic lights; physics claims; teams, chat and friends; match rules for minigames; staff permissions; the economy hook and the shared storage; server screens, fields and announcements. It adds no blocks, items or other content, and its network channels are optional on both sides: a vanilla client joins a server running it, and a client with it joins any server.

It also carries **patches**: repairs of bugs in other mods and in the game, tweaks of them, and gameplay and visual features of its own (ship redstone and fire, local chat, combat tags, herds, dyed portals, item bans and more). **Every patch is off by default**, so a pack that adds Camafy for a mod built on it gets nothing it didn't ask for; the library itself does nothing until a mod or the pack maker uses it.

- **Mod id** `camafy` · **package** `net.camacraft.camafy` · **licence** GPL-3.0 (`LICENSE`) · **version** 0.1.151 ([CHANGELOG.md](CHANGELOG.md))
- **Needs** Minecraft 1.20.1 and Forge 47.4 or newer. Valkyrien Skies 2.4.11+ is optional (the ship utilities fall back to plain-world behaviour without it); every other mod it touches is optional too and found at run time.
- **Sides:** client only, server only or both (`displayTest = IGNORE_ALL_VERSION`).
- **Versioning:** SemVer. While Camafy is 0.x a minor bump may break the API, so a mod declares `[0.1.<floor>,0.2)`, the floor being the version that added what it uses.

## Install

Put the release jar (`camafy-<version>.jar`, the one that bundles its libraries) into `mods` on every side that runs a mod built on Camafy. On first start it writes `config/camafy-common.toml` (server and client) and `config/camafy-client.toml` (client); the JSON files under *Configuration* appear as their features are first used. To turn the patches on, set `[patches] disablePatches = false` in `camafy-common.toml` on the server **and** on every client, or keep it `true` and name the ones wanted in `enabledPatches`; the settings are read once, before anything is patched, so a change takes a restart. `/camafy patches` shows what is on and why.

## Build

```
./gradlew build                 # compile, checkIsolation, reobf jar -> build/libs/camafy-<version>-all.jar
./gradlew publishToMavenLocal   # make it available to the mods that build on it
./gradlew runClient             # dev client, with Valkyrien Skies loaded (patches on; -PpatchesOff for a pack's default)
```

Java 17 (the Gradle daemon's JDK is pinned to 17 in `~/.gradle/gradle.properties`). The `-all` jar is the one to ship: it nests MixinExtras, the MariaDB driver and Flywheel ([docs/BUNDLED_LIBRARIES.md](docs/BUNDLED_LIBRARIES.md)). `checkIsolation` fails the build when another mod's classes are named outside the one place allowed for them (`compat/vs/impl` and `mixin/vs` for Valkyrien Skies, `compat/vs/impl`, `mixin/vmod` and `client/vs/vmod` for VMod, `compat/thirst/impl` for Thirst Was Taken, `compat/create` and `client/create` for Create, `client/compat/jei` for JEI, `compat/voicechat/impl` and `client/voicechat` for Simple Voice Chat, `client/browser/rinku` for Rinku and Chromium, `storage/DatabaseBackend` for the MariaDB driver, `client/weather/dh`, `client/season/dh` and `mixin/client/distanthorizons` for Distant Horizons' API; each with its mixins), and when a package that runs on dedicated servers names client classes.

## Using Camafy in a mod

1. Publish Camafy locally. Run this from this folder after every Camafy change:
   ```
   ./gradlew publishToMavenLocal
   ```
2. In the mod's `gradle.properties`:
   ```properties
   camafy_version=0.1.151
   camafy_version_range=[0.1.151,0.2)   # the floor is the version that added what the mod uses
   forge_version_range=[47.4,)
   ```
3. In the mod's `build.gradle`:
   ```groovy
   repositories { mavenLocal() }
   dependencies { implementation fg.deobf("net.camacraft.camafy:camafy:${camafy_version}") }
   ```
   Also add `camafy_version_range: camafy_version_range` to the `processResources` `replaceProperties` map.
4. In the mod's `mods.toml`:
   ```toml
   [[dependencies.${mod_id}]]
       modId="camafy"
       mandatory=true
       versionRange="${camafy_version_range}"
       ordering="AFTER"
       side="BOTH"   # CLIENT for client-only mods, SERVER for server-only mods
   ```

If a mod doesn't pick up a freshly published Camafy, run its build once with `--refresh-dependencies`.

## What's inside

Each package is one area, wired up from its own `init`; client halves live under `client.<package>`, and nothing that may run on a dedicated server is under `client`. Facades over other mods (`compat.<mod>`) are safe to call when the mod is absent. The longer description of each package, with what it replaced in the mods, is [docs/PACKAGES.md](docs/PACKAGES.md).

| Package | What it is for | Entry point | Since |
|---|---|---|---|
| `patch` | Every patch by id, the `[patches]` master switch read before Mixin runs, `/camafy patches` | `Patches`, `PatchCommand` | 0.1.110 |
| `network` | Channels that force a direction on every message, main-thread handling, NaN-safe reading of client input, per-player packet limits, why each player left | `CamafyChannel`, `Packets`, `NetValidate`, `ServerboundLimits`, `Disconnects` | 0.1.1 |
| `config`, `data`, `util` | Safe config reads, id matchers (`#tags`, wildcards, `/regex/`), `id=value` lists, migrations; saved data, NBT codecs, per-player session state; maths (rotation, quaternions, units), colours, easing, atomic JSON, locale-safe numbers, log-once | `ConfigUtil`, `IdMatcher`, `KeyValueList`, `SavedDataUtil`, `PlayerSessions`, `EntityRotation`, `Argb`, `Ease`, `JsonStore`, `LogOnce` | 0.1.1 |
| `compat` | Mod presence at mixin time; optional integrations that switch themselves off on failure | `ModPresence`, `SoftDep` | 0.1.1 |
| `compat.vs` | Valkyrien Skies: ships, handles, riders, forces, collisions on every backend, joints, fire, redstone, schematics, ship paths, furniture kept on decks (`#camafy:ship_furniture`) ([docs/SHIPS.md](docs/SHIPS.md)). Only `compat.vs.impl` names VS classes | `Ships`, `ShipRef`, `ShipEntities`, `ShipForces`, `ShipCollisions`, `ShipJoints`, `ShipSchematics`, `ShipPaths`, `ShipFurniture` | 0.1.1; paths 0.1.82; furniture 0.1.146 |
| `compat.gravity` | The gravity bridge Gravity Unbound provides; vanilla gravity without a provider | `Gravity`, `GravityFrame` | 0.1.1 |
| `compat.genesis`, `compat.space` | VS Genesis: bodies, space, travel, rockets, star heat; space suits and air | `Celestials`, `CelestialSettings`, `RocketDestinations`, `SpaceSuits`, `Air` | 0.1.50 |
| `compat.thirst`, `compat.scale` | Thirst Was Taken and liquids drunk by hand; an entity's size next to its type's (Pehkui included) | `Thirst`, `LiquidDrinks`, `EntityScale` | 0.1.21 |
| `compat.<mod>` | One package per other mod Camafy bridges or repairs (`create`, `chunksfadein`, `enigmaticgraves`, `voicechat`, `xaero`, `pingwheel`, `champions`, `waystones`, `fantasy`, `multiworld`, ...) | see the patch table | |
| `weight` | Mass in kg for every entity and item: hitbox volume times density, overrides, carried items (`camafy-weight.toml`) | `Weights`, `EntityMass` | 0.1.1 |
| `physics` | Vanilla-exact falls, raycasts, collisions, impacts, impulses on scripted entities, and `PhysicsOwnership`: which mod holds which aspect of an entity's motion | `PhysicsOwnership`, `Impulses`, `VanillaFall`, `FastRaycast` | 0.1.1 |
| `liquid`, `liquid.coating`, `liquid.logging` | The liquid API (properties, registry with water and lava, reactions, gravity), coats a liquid leaves on bodies and ships, fluid-logging with any liquid | `Liquids`, `LiquidProperties`, `LiquidReactions`, `Coatings`, `FluidLogging` | 0.1.17, 0.1.33, 0.1.22 |
| `weather`, `client.weather` | Local weather: types, cells, vanilla following them, wind, shelter, spawning, `/weather`; the look on the client ([docs/WEATHER.md](docs/WEATHER.md)) | `Weathers`, `WeatherType`, `Wind`, `Shelter`, `ClientWeathers` | 0.1.1 |
| `season`, `client.season` | One season clock for the pack, Serene Seasons driven by it, seasonal temperature and precipitation | `Seasons`, `SeasonState` | 0.1.59 |
| `tick` | 1.20.4's `/tick` on 1.20.1; a mod's tick loop asks `TickRates.of(level).runsNormally()` | `TickRates` | 0.1.57 |
| `light` | Dynamic lights: a mod registers a provider, Lively Lighting draws them; a light's colour may run round the rainbow (0.1.155) | `DynamicLights`, `DynamicLightProvider`, `LightSource`, `Rainbow` | 0.1.84 |
| `world` | Block marks one mod leaves for another; `Dimensions.kind` and `matches` for worlds made at run time; closed and redirected dimensions; ore rates | `BlockMarks`, `Dimensions`, `ClosedDimensions` | 0.1.40 |
| `charge`, `client.charge` | Hold-to-charge: strain, aim scatter, hand tremor, the charge bar | `HoldStrain`, `AimScatter` | 0.1.13 |
| `client.gui`, `client.input`, `client.sound`, `client.camera`, `client.render`, `client.anim` | The XP-bar slot and HUD bars, key state and the key resolver, one arbiter of low-pass filters, camera shake, GUI portraits, frame-rate-independent fades | `XpBarSlot`, `Keys`, `AudioEffects`, `CameraShake`, `GuiEntityRender`, `AnimatedFloat` | 0.1.1 |
| `client.gui.theme`, `client.texture` | The dashboard look menus share (its grouped header since 0.1.146); textures recoloured at run time from other mods' art by a table | `DashboardScreen`, `DashboardHeader`, `DashboardTheme`, `Recolours` | 0.1.107 |
| `client.text`, `client.cursor`, `client.emoji`, `client.chat` | Text boxes and the chat as newer versions have them: selecting by dragging and double clicks, the cursor's shapes, Modern UI's emoji shortcodes in every box, a longer chat history and smooth scrolling (patches `text_selection`, `cursor_shapes`, `emoji_shortcodes`, `chat_history`, `chat_smooth_scroll`) | `TextSelection`, `CursorShapes`, `EmojiShortcodes`, `ChatView` | 0.1.143, 0.1.146 |
| `client.browser` | The in-game browser: web links opened in a screen over the game on Rinku's Chromium, payment and sign-in pages sent to the system browser, downloads refused (patches `browser_links`, `rinku_downloads`; `[browser]` in camafy-client.toml); only `client.browser.rinku` names Rinku | `InGameBrowser`, `LinkRouting`, `BrowserSettings` | 0.1.147 |
| `combat`, `combat.blame` | Combat tags and the body a player who logs out in combat leaves; kills by hazards credited to the player who set them | `Combat`, `CombatBodies`, `KillCredit` | 0.1.51, 0.1.112 |
| `npc` | Living entities shown to clients as skinned players (Camafy NPCs' bodies) | `NpcLooks` | 0.1.51 |
| `restraint`, `client.restraint` | Bound players: a server mod binds a player (hands behind or in front, seen by everyone), leads them on a chain everyone sees (past its length their own game draws them after the holder), and their own game stops their hands (no swing or attack, Better Combat's included), sprint and climbing (`-Dcamafy.boundPlayers=false`) | `BoundPlayers` | 0.1.158 |
| `minigame`, `minigame.ui` | The contract between minigames and a host; match rules every mod asks (`MatchPolicies`: may X harm Y, may this block change, may this mechanic be used); a match's HUD, waypoints and banner on clients; staff bypass | `MatchPolicies`, `MatchUi`, `MechanicGates` | 0.1.1; ui 0.1.94 |
| `team`, `chat`, `social` | Who is on whose team; local chat and shouting, chat routers, every channel under `/ch` (`ChatChannels`) and a history per channel on clients (`ChatTabs`), private messages, the word filter other mods ask, staff chat control (`/chat`); friends, parties, badges, display names, player settings, vanish | `Teams`, `LocalChat`, `PrivateMessages`, `TextFilters`, `ChatControl`, `Friends`, `Parties`, `Badges`, `Vanish` | 0.1.65; social 0.1.123; filters 0.1.136 |
| `permission` | Staff permission nodes beside the operator level (`/camafy permissions`) | `Permissions` | 0.1.89 |
| `economy` | The economy hook every mod reads and changes the currency through; a stand-in on the storage until an economy mod registers ([docs/ECONOMY.md](docs/ECONOMY.md)) | `Economy`, `EconomyProvider` | 0.1.96 |
| `storage` | Shared records about players and the network: files, the network's hub or a database ([docs/SHARED_STORAGE.md](docs/SHARED_STORAGE.md)) | `Storage`, `StorageNamespace` | 0.1.98 |
| `servers` | The server network for other mods (CamaCraft Networking provides it) | `ServerNetwork` | 0.1.51 |
| `screen`, `client.screen` | Server screens: a server-only mod opens real screens on clients ([SERVER_SCREENS.md](SERVER_SCREENS.md)); buttons on the merchant screen | `ServerScreens`, `MerchantButtons` | 0.1.95 |
| `field`, `client.field` | Areas shown as a see-through energy wall (a zone's edge, a capture area) | `Fields`, `Field` | 0.1.100 |
| `announce`, `schedule` | Announcements to a server or the network, message rules (joins, deaths, advancements), the server-list text; opening times in the server's zone | `Announcements`, `AnnounceRules`, `Schedule` | 0.1.108 |
| `news` | News and patch notes from the network's website on server screens: `/news` (tabs of posts, each opening its text and pictures), `/patchnotes`, a "what's new" screen once per player after an update; a news.json, a JSON Feed, RSS or Atom fetched by the server and kept on disk; nothing until `[news] url` is set ([docs/NEWS.md](docs/NEWS.md)) | `News`, `NewsPost` | 0.1.147 |
| `bans`, `enchant`, `itemstats`, `mobequipment` | Item bans by kind with groups and bypasses; enchantment rules; tool, weapon and armour values changed live; what mobs spawn with | `ItemBans`, `EnchantControl`, `ItemStats`, `MobEquipment` | 0.1.70, 0.1.109, 0.1.134 |
| `mob.herd`, `portal`, `protection`, `interact` | Herds that panic together and fight back; dyed nether portals; protection after a login until the player is in control; a refused use puts the item back | `Herds`, `DyedPortals`, `LoginProtection`, `RefusedUses` | 0.1.112, 0.1.128, 0.1.138 |
| `clientmods` | Required, forbidden and allowed client mods; refusals logged | `ClientMods` | 0.1.74 |
| `region`, `map`, `skin`, `inventory`, `tooltip` | Regions and the staff selection tool; places shown as map waypoints; another skin on a player; other mods' slots on a player; plain tooltips and hidden lines | `Region`, `RegionSelections`, `MapMarkers`, `PlayerSkins`, `ExtraSlots`, `PlainTooltips` | 0.1.89 to 0.1.136 |
| `command` | `/camafy`, every command in one place; `/summon` with counts and riding stacks | `CamafyCommands`, `SummonMultiples` | 0.1.50 |
| `mixin` | Camafy's mixins (`camafy.mixins.json`): a patch's mixins are listed in `Patches` and left out while it is off; the rest serve the library where no event exists | `CamafyMixinPlugin` | |

## Patches

The switch is `[patches]` in `config/camafy-common.toml`, read on the server and on every client (several patches have a client half):

- **All on:** `disablePatches = false`. **Some on:** keep `disablePatches = true` and name them, `enabledPatches = ["ship_redstone", "jei_delete_click"]`. **All but some:** `disablePatches = false` and `disabledPatches = ["local_chat", "combat_logging"]`.
- A patch one of the loaded mods relies on (*Needed by*) is on whatever `disablePatches` says, unless `disabledPatches` names it. On a client `match_rule_hooks` and `waystones_prices` are always on: their client halves act only on what a server running Game Start or CamaCraft Economy sends.
- A patch's older switch still turns it off on top (`-Dcamafy.<name>=false`, or its key in `camafy-common.toml` or `camafy-client.toml`). For a test run `-Dcamafy.disablePatches=true|false` overrides the master switch, `-Dcamafy.enabledPatches=a,b` and `-Dcamafy.disabledPatches=a,b` add to the lists.
- `/camafy patches` (permission `camafy.command.camafy.patches`) lists every patch, on or off and why; `/camafy patches <id>` shows one. The log says at startup how many are on and how many mixins were left out. A patch into another mod applies only to the versions it was written against, so an update of that mod makes it lapse instead of crashing.

The longer notes per patch (commands, files, guides) are in [docs/PATCHES.md](docs/PATCHES.md); the causes and numbers of each in [CHANGELOG.md](CHANGELOG.md).

<!-- patches:start -->

Generated from `patch/Patches.java` by `tools/patch_table.py` (`--write` replaces this block, `--check` compares it): edit the code, then run the script.
*Acts on* is the mod a patch needs loaded (`minecraft`: the game itself); *Older switch* a system property (`-D<name>=false`) or config key that also turns it off; *Needed by* the mods that have it on whatever the master switch says.

### Valkyrien Skies (20)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `ship_redstone` | Redstone signals cross between Valkyrien Skies ships and the world (blocks Locks Reforged has locked still ignore redstone). | `valkyrienskies` | `camafy.locksRedstone` |  |
| `ship_fire` | Ships smother the fire under them, catch fire, and fire spreads between ships and the world. | `valkyrienskies` |  |  |
| `ship_jukebox` | A jukebox assembled into a ship while it plays goes on playing there. | `valkyrienskies` |  |  |
| `ship_currents` | Ships drift with the current of the water they float in. | `valkyrienskies` |  |  |
| `ship_shadows` | Ships cast shadows on the world, and entities on a deck cast theirs on it. | `valkyrienskies` |  |  |
| `ship_placement_rotation` | An item used on a ship's block reads the player's facing in the ship's frame, so Vanilla Backport's cushions, Supplementaries' sign posts and hat stands and anything else placed by the player's yaw face the way the player does on a turned ship. | `valkyrienskies` |  |  |
| `ship_cushions` | Vanilla Backport's cushions put on a ship stay on its deck: kept with the ship's blocks as Valkyrien Skies keeps item frames and seats, they move and turn with it, are sat on there, are saved with it, go into the garage and between worlds with it, and come along when the blocks they rest on are assembled into a ship (more entity types through #camafy:ship_furniture); whoever sits on a seat kept with a ship (a cushion, a Create seat) is seated on it again when VS Genesis takes the ship between a planet and space. | `valkyrienskies` `vanillabackport` `genesis` |  |  |
| `vs_terrain_scan` | Valkyrien Skies' terrain feed looks only at the chunks with a ticket of their own each tick, the only ones it takes, instead of at every chunk the world holds (its cost grew with every chunk a pre-generator kept in hand). | `valkyrienskies` | `camafy.vsTerrainScanTrace` |  |
| `vs_shipyard_chunks` | Shipyard chunks: reads that don't load them, generated alone without a halo of chunk holders (no freeze for every new ship), relit at chunk borders. | `valkyrienskies` | `camafy.shipyardGenTrace` |  |
| `vs_ship_carry` | Bodies on a deck: carried with its turn and spin, let go of once they leave it, steps turn with it, mobs don't hop on it, moves against a hull finish. | `valkyrienskies` | `camafy.wallContactFinishesTheMove` |  |
| `vs_dimension_moves` | Ships changing dimension keep their blocks and heightmaps, ship chunks stay in their own world, and worlds made while the server runs get ships. | `valkyrienskies` |  |  |
| `antixray_ship_moves` | AntiXray's chunk hooks are told which chunk Valkyrien Skies is emptying when a ship changes dimension (they read it from a thread-local only a chunk's constructor sets, and the server stopped with a NullPointerException as a ship flew into space). | `antixray` `valkyrienskies` | `camafy.antiXrayShipMoves` |  |
| `vs_ship_physics` | Ship physics: the contact governor, scaled ships' drag, unfrozen ships woken and at rest, moving pistons and light blocks pass through, spectators and respawns. | `valkyrienskies` |  |  |
| `vs_hanging_entities` | Item frames, paintings and other hanging things stay on a turning ship: their overlap with the ones beside them is judged on the ship, not on the turned box in the world. | `valkyrienskies` |  |  |
| `vs_client_ships` | Client ships: a resent ship replaces the loaded one, an unloading ship keeps the world's chunks, faster chunk lookups, upright GUI portraits, the world's biome on ships. | `valkyrienskies` | `camafy.blockEntityVisualRenderOrigin` |  |
| `ship_sky_light` | A Valkyrien Skies ship is lit by the sky only as much as the world round it is: a ship taken into a cave or under the ground goes dark (its blocks live in the shipyard under an open sky, so it was drawn at full daylight anywhere), one half out of a cave mouth between; its torches and the night as before. | `valkyrienskies` | `camafy.shipSkyLight` |  |
| `vs_instanced_ships` | Ships of one design drawn as instances of one model while they are unchanged (Embeddium and Flywheel). | `valkyrienskies` |  |  |
| `clockwork_fixes` | Clockwork: its empty balloon and wander controllers come off scaled ships, and its F3 debug lines leave the depth test on. | `vs_clockwork` |  |  |
| `vmod_fixes` | VMod: a second paste within ten ticks lets every pasted ship go, and the schematic preview draws its blocks' textures. | `the_vmod` |  | `valkyriengarages` `gamestart` |
| `ad_astra_ship_gravity` | Ad Astra's planets' gravity applies to Valkyrien Skies ships. | `ad_astra` |  |  |

### VS Genesis (10)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `genesis_clock` | VS Genesis: orbits and spins turned in double precision, nearest-star searches cached, /time shows the time of day, each planet its own time. | `genesis` | `camafy.genesisNearestStarCache` | `spaceevents` |
| `genesis_ground_face` | VS Genesis: a ship leaving a planet comes out over the face its world lies on, and the planet below shows that face. | `genesis` | `camafy.genesisGroundFace` | `spaceevents` |
| `genesis_travel` | VS Genesis: travel keeps ships' and bodies' motion, spin and physgun holds, scales carried bodies' offsets, and ships enter where the body looks as it will. | `genesis` |  |  |
| `star_heat` | VS Genesis: stars heat what comes near them (burning, melting blocks) unless it wears a space suit. | `genesis` |  |  |
| `space_suit_air` | A body in a whole space suit that gives air does not drown: under water or in any liquid it would drown in, the suit's air keeps its air bar full (on the player's screen too) and fills it again; an Ad Astra suit gives air while its tank holds oxygen and draws on the tank at Ad Astra's own rate, a suit without a tank (VS Genesis') always does. Full Stop's thin air, vacuum and deep-water drain ask the same rule (SpaceSuits.suppliesAir). | `minecraft` |  |  |
| `body_landing` | VS Genesis: entities that fall onto a body in space land on its world. | `genesis` |  |  |
| `genesis_riders` | VS Genesis: whoever stands on a ship travelling between a planet and space arrives on its deck at their own spot with the ship's motion (several players at once), instead of being thrown by the ship's jump between the worlds. | `genesis` | `camafy.genesisRiders` |  |
| `ad_astra_genesis` | Ad Astra's rockets reach VS Genesis' bodies, and its orbits and planets lead into Genesis' worlds (the default worlds.redirectedDimensions). | `ad_astra` `genesis` |  |  |
| `genesis_willow_planks` | VS Genesis' Withering Willow planks get a texture, so other mods' blocks of that wood (Every Compat, Supplementaries) have one. | `genesis` | `camafy.genesisWillowPlanks` |  |
| `genesis_sleep_morning` | VS Genesis: a night slept through ends at the sunrise of the world slept in, the overworld too (vanilla wakes at the next whole day of the clock, which Genesis' Earth drifts from: on a server some months old that fell at dusk, and night came again soon after). | `genesis` | `camafy.genesisSleepMorning` |  |

### Seasons and Distant Horizons (19)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `serene_seasons_clock` | Serene Seasons counted and driven by Camafy's one season clock (right under VS Genesis' sky clock), its weather timers left to the local weather. | `sereneseasons` | `camafy.driveSereneSeasons` `camafy.sereneSeasonsClientDrive` | `moreweathers` |
| `serene_seasons_color_cache` | Serene Seasons' grass and foliage colours cached per biome, colour and season. | `sereneseasons` |  |  |
| `out_of_season_bone_meal` | Bone meal that Serene Seasons refuses on a crop out of season tells the player so in the action bar, with the seasons the crop grows in (it was used up without a word). | `sereneseasons` |  |  |
| `dh_season_colors` | Distant Horizons' LODs take Serene Seasons' colours. | `distanthorizons` `sereneseasons` |  |  |
| `dh_lod_block_colors` | Distant Horizons' LODs take the game's block colours (other mods' block tints). | `distanthorizons` | `camafy.dhLodsTakeBlockColors` |  |
| `dh_lod_near_clip` | Distant Horizons' LODs start where it fades the terrain into them, and hide while the camera is in a liquid. | `distanthorizons` | `camafy.dhLodsStartAtVanillaFade` `camafy.dhLodsHiddenInFluids` |  |
| `dh_lods_follow_changes` | Distant Horizons' LODs take the blocks that change in a loaded chunk (flowing water, a waterfall, growing crops), not only the chunk as it arrived. | `distanthorizons` | `camafy.dhLodsFollowChanges` |  |
| `dh_liquid_colors` | Distant Horizons' LODs show other mods' liquids in their own colour, not their texture's grey (through DH's colour override API). | `distanthorizons` |  |  |
| `dh_tint_blocks` | A block colour that looks at the blocks round it (the Aether's for grass and ferns) gets them from Distant Horizons' own LOD data: DH 3.4 asked the client's level from a worker thread, and one failed read left that block grey on every LOD until the game was restarted. | `distanthorizons` | `camafy.dhTintBlocks` |  |
| `dh_lod_columns` | What floats stays floating on Distant Horizons' LODs: a column with more vertical slices than DH 3.4 draws lost them by stretching the lowest floating slice down to the ground (a column of leaves under a giant tree's crown); it gives up its plants and smallest scraps instead. | `distanthorizons` | `camafy.dhLodColumns` `camafy.dhLodColumnGap` |  |
| `dh_weather_fog_terrain` | In a weather's fog with Distant Horizons nothing past the fog shows through it: Embeddium draws the chunks out to the render distance (its fog occlusion left a band with no terrain before the LODs), and the LODs fog to the frame's fog colour. | `distanthorizons` `embeddium` |  |  |
| `effect_fog_terrain` | Under darkness and blindness Embeddium draws the chunks past the effect's fog, whole in the fog's colour as the game does, instead of leaving out every chunk past it: what lay behind them (Distant Horizons' LODs) showed through the walls of a large cave, and the chunks left out came back late, with holes, when the effect ran out. | `embeddium` |  |  |
| `effect_sky_hidden` | Under darkness and blindness no sky is drawn, a dimension's own sky renderer included, as the game draws none of its own: VS Genesis' planets drew their day sky, the ground below the horizon and its clouds behind a darkness fog that had turned everything else black and showed in front of near blocks: near walls went see-through to a sunlit plain and clouds while a warden's darkness came on, and the foot of a room's walls stayed green. | `minecraft` |  |  |
| `chunksfadein_dh` | Chunks Fade In 3.0.25's Distant Horizons support repaired for DH 3.3 and 3.4 (as shipped it crashes either at startup); on DH 3.4 Camafy does its LOD renderer, LOD section and SSAO parts itself. Chunks Fade In 3.0.30 supports DH 3.4 on its own, and the patch stands aside for it. | `chunksfadein` | `camafy.chunksFadeInDhStandDown` `camafy.chunksFadeInDhRepair` |  |
| `chunksfadein_lod_uniform` | Chunks Fade In's per-LOD fade value goes only to Distant Horizons' own LOD program: where another program draws the LODs (Colorful Lighting's colored LODs, a shader pack's) every LOD buffer raised an OpenGL error that DH parsed, half the frame rate with DH's LODs in view. | `chunksfadein` | `camafy.chunksFadeInLodUniformsOnDhProgramOnly` |  |
| `renderscale_gui_scale` | RenderScale keeps the fraction of the GUI scale: it cast the GUI scale to a whole number even while not scaling, so with a fractional GUI scale (Modern UI's) every menu and the HUD were drawn smaller and toward the top left of where they were laid out, and the mouse met buttons below and to the right of where they were drawn. | `renderscale` | `camafy.renderScaleGuiScale` |  |
| `renderscale_opaque_copy` | RenderScale's finished picture replaces the last one: it was copied to the screen with blending left as it was found, so after something that leaves it on (VMod's physgun beam) every see-through part of the sky showed the frames before: trails in the sky while a ship was held. | `renderscale` | `camafy.renderScaleOpaqueCopy` |  |
| `zpl_server_ponder` | Zero Point Labs 1.5.0's Ponder mixin is left out on a dedicated server, where it names a client-only class and stopped every Clockwork heat node's tick (gas thrusters, ducts). | `zpl` |  |  |
| `zps_flames_wait_for_no_chunk` | Zero Point Systems 2.7.1 looks at its tracked flames and rooms only in chunks that are there: once a second it read the block of every flame it tracks, and a flame in a chunk still loading or being generated (beside a player exploring new land) made the server wait for that chunk, up to a fifth of the server's time and ticks of several seconds. | `zps` |  |  |

### Weather compat (13)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `particle_rain_local_weather` | Particle Rain and Pretty Rain show rain or snow by the local weather, not the biome. | `particlerain` | `camafy.particleRainFollowsLocalWeather` | `moreweathers` |
| `particle_rain_sprites` | Particle Rain 4.0's heavy rain and snow sprites start transparent instead of with leftover memory. | `particlerain` | `camafy.particleRainSpriteMemory` |  |
| `particle_rain_weather_pass` | Particle Rain 4.0.4's cancel of the whole weather pass is taken out: the local weather's sheets and the dimensions' weather renderers still draw, vanilla's rain and snow stay off. | `particlerain` | `camafy.particleRainWeatherPass` | `moreweathers` |
| `particle_rain_local_rain` | Particle Rain's drops are the rain round a weather cell: where it has the game's own rain or snow turned off, Camafy no longer draws the game's sheet of that kind round a cell beside them (two rains at once: a straight grey one and Particle Rain's, blown by its wind and tinted by the biome's water), nor the game's splashes where Particle Rain has them off; its drops and flakes thin out with the local rain and give way where a weather draws a rain of its own (acid rain, hail). | `particlerain` | `camafy.particleRainLocalRain` | `moreweathers` |
| `lightning_blend` | Lightning is drawn additive, as the game means it: after another mod's shader without a blend mode (VS Genesis' planets, Wakes, The Sift, Clockwork) the lightning shader's own blend mode put the plain see-through blend over its render type's, and bolts were drawn dark grey against the sky. | `minecraft` |  |  |
| `flash_under_clouds` | Lightning lights the world only for those under the clouds: over them the game's sky flash lit every chunk and every Distant Horizons LOD to full daylight at night, far from the storm; the bolts and the glow in the clouds still show. | `minecraft` |  |  |
| `thirst_local_rain` | Thirst Was Taken's rain drinking follows the local weather. | `thirst` |  | `moreweathers` |
| `carry_on_third_person` | Carry On 2.1 with Gravity Unbound: a carried mob is drawn in the carrier's arms in third person (Carry On zeroes its copy's old position and Gravity Unbound's ship-ride shift then moved it by minus its own place, far above and behind the camera). | `carryon` `gravityunbound` | `camafy.carryOnThirdPerson` |  |
| `thirst_carry_on` | Thirst Was Taken: a player carrying a block or a mob with Carry On doesn't drink water by hand (both arms are full). | `thirst` | `camafy.thirstCarryOn` |  |
| `water_purity_by_place` | Thirst Was Taken: the purity of the world's water follows rules by dimension, dimension kind, biome, biome tag and height (config/camafy-waterpurity.json; the first rule that fits decides, without one the mod does; /waterpurity). Water already in a bottle, bucket, tank or cauldron keeps its purity. | `thirst` |  |  |
| `thirst_drink_reach` | Thirst Was Taken: the server drinks water by hand only at a block that is loaded and within the player's reach (its drink message named any block, and the server read it with a loading call). | `thirst` |  |  |
| `thirst_untagged_water` | Thirst Was Taken: a water bucket or water bowl without any tag (from creative mode, a kit, a shop, another mod's recipe) in a furnace, smoker or campfire is read as the mod's default purity; the mod's own check threw a NullPointerException in the furnace's tick, which stops the server at every start while the item lies there. | `thirst` |  |  |
| `thirst_skyroot_bucket` | Thirst Was Taken with the Aether: a Skyroot bucket keeps the purity of the water it scoops, as a vanilla bucket does (it carried none, so dirty water poured from it into a cauldron came out clean), and the Skyroot water bucket counts as one of the mod's water containers (tooltip, cauldrons; this half only with thirst_untagged_water on). | `thirst` `aether` |  |  |

### Other mods (53)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `cataclysm_dart_traps` | L_Ender's Cataclysm's poison dart traps hold fire in a chunk whose blocks tick but whose entities don't (the ring beyond the simulation distance, the spawn chunks' edge): a dart shot there never flew, landed or despawned, and they piled up by the thousand. | `cataclysm` | `camafy.cataclysmDartTraps` |  |
| `throwing_disc_materials` | Lloyd's Throwing Disc: a disc the pack makes in another material (its startup script calls ThrowingDiscs.define) hits, enchants and repairs as that material; the speed, bounces and flight stay those of the disc tier it is made on. | `throwing_disc` | `camafy.throwingDiscMaterials` |  |
| `aether_dead_revival` | The Aether: a dead player stays dead; the health it saved at logout is not put back on them (a player killed in their first ticks after a login, or saved dead, was brought back on a death screen whose Respawn did nothing). | `aether` | `camafy.aetherDeadStayDead` |  |
| `jade_locked_storage` | Jade: a container Locks Reforged keeps locked shows nothing of what it holds (Jade says the inventory is locked) until it is opened; held on the server. | `jade` `locks` | `camafy.jadeLockedStorage` |  |
| `smooth_movement_tick_rate` | Smooth Movement judges the server's lag against the rate /tick set, and stands down while the game is frozen, stepped or sprinting (it took every tick over 50 ms for lag, so a world slowed with /tick rate kept its mobs at up to twice the pace of the rest). | `smoothmovement` | `camafy.smoothMovementTickRate` |  |
| `smooth_movement_item_gravity` | Smooth Movement: a dropped item under a turned gravity (a gravity core, plating) takes the velocity the server sends in its own frame on the client; Smooth Movement's item smoothing wrote it in world axes and the item shot off sideways. | `smoothmovement` `gravityunbound` | `camafy.smoothMovementItemGravity` |  |
| `smooth_movement_fast_ticks` | Smooth Movement draws mobs and other players in step while the server ticks faster than 20 a second (/tick rate above 20, /tick sprint): its client took the server's packets, which come sooner then, for a sign of a server ten times too slow and drew every mob and player gliding up to a second and a half behind, floating over steps and through jumps. | `smoothmovement` | `camafy.smoothMovementFastTicks` |  |
| `stream_splashes` | Streams Reflowing's splash particles end when they fall into a solid block (no black squares in riverbeds; 2.14 by its particle class, 2.17 by its particle type). | `streamsreflowing` |  |  |
| `jei_delete_click` | JEI 15: a click with an item on the cursor deletes it in cheat mode instead of giving another. | `jei` | `camafy.jeiDeleteClick` |  |
| `petrolpark_jei_plugin` | Petrolpark's Library 1.4 with JEI 15.75: its JEI mixin, which no longer fits JEI and stopped it from starting (and the game with it), is left out, and its JEI plugin (Petrol's Parts' categories) is handed to JEI with the others. | `petrolpark` `jei` | `camafy.petrolparkJeiPlugin` |  |
| `jei_network_folder` | JEI keeps bookmarks and lookup history in the folder of the server list's entry the player joined by, for every server of a network the player moves between without leaving (CamaCraft Networking), so bookmarks made on any of them are still there after a relog; once, the bookmarks JEI wrote into the network's other folders are added to it. Singleplayer, Realms and plain servers are as before. | `jei` |  |  |
| `jei_faster_start` | JEI 15.75 starts sooner after a join and keeps far less in memory, with the same items and recipes: equal tags of its ingredients are one object (Iron's Spells' arcane anvil alone made 2.7 million, about 700 MB), its brewing recipes find each other by their id instead of by reading all of them, its grindstone works a recipe out once instead of five times, and Iron's writes each spell's tag once instead of once per item. | `jei` | `camafy.jeiFasterStart` |  |
| `jei_background_start` | The player is in the world while JEI 15.75 still starts, instead of in front of a loading screen that stands still for it: JEI's start gets a turn at the end of each frame and does its work in the same order as always, never at the same time as the game. Its list and recipes are there some seconds later (inventories say so meanwhile). | `jei` | `camafy.jeiBackgroundStart` |  |
| `jer_loot_ahead` | Just Enough Resources reads every mod's loot tables while the client connects to a server, on the worker threads, instead of stopping the game for it in the middle of JEI's start. | `jeresources` | `camafy.jerLootAhead` |  |
| `twilight_indicator_blend` | Twilight Forest's quest ram indicator puts the HUD's blend function back. | `twilightforest` | `camafy.twilightIndicatorBlend` |  |
| `spiffy_hud_order` | Spiffy x Gnetum draws Spiffy HUD's elements over the vignette while Gnetum isn't caching the HUD. | `spiffyxgnetum` | `camafy.spiffyHudOrder` |  |
| `spear_icons` | Backported Spears' spear icons drawn once with Flerovium (not the long spear under the icon). | `flerovium` `spears` | `camafy.spearIconRepair` |  |
| `irons_mana_hud` | Iron's Spells 'n Spellbooks: its mana shown as ten orbs above the hunger row (or a ring by the crosshair, or a bar in the experience bar's place: [manaHud] in camafy-client.toml) instead of its own bar. | `irons_spellbooks` |  |  |
| `heracles_tutorial_off` | Heracles' "Discover Quests" toast off on a fresh install. | `heracles` | `camafy.heraclesTutorialOff` |  |
| `nerb_recipe_collections` | Other mods' recipe-book screens (Biomancy's Bio-Forge) keep their recipes under Not Enough Recipe Book. | `nerb` | `camafy.nerbRecipeCollections` |  |
| `stellar_view_skies` | Stellar View gives a world without a sky of its own its kind's sky. | `stellarview` |  |  |
| `flywheel_far_plane` | Flywheel 1.0's translucent pass works without a far plane (Create contraptions' glass under VS Genesis). | `flywheel` | `camafy.flywheelFarPlane` |  |
| `flywheel_light_sections` | Flywheel 1.0 collects light sections a section at a time and refreshes only their changed borders. | `flywheel` |  |  |
| `create_flywheels` | Create's flywheel stores energy and coasts, overruns and reverses like a real flywheel. | `create` |  |  |
| `create_smooth_speeds` | Create's turning parts keep their drawn angle through a speed change. | `create` |  |  |
| `worldedit_block_states` | WorldEdit 7.2.15 starts in a pack whose blocks have thousands of states: it made a map and a table for every state of every block as the server started, which filled the heap or ran past the watchdog's minute; a block's states are one compact grid instead. | `worldedit` | `camafy.worldEditBlockStates` |  |
| `c2me_storage_wake` | C2ME 0.2.0-alpha.13's storage thread is woken after every request (chunks no longer wait up to a second). | `c2me` |  |  |
| `twilight_worldgen_threads` | Twilight Forest 4.3.2508 generated on C2ME's parallel threads: a labyrinth's maze is laid one chunk at a time (two chunks drew from its one random at once and the server stopped with "Accessing LegacyRandomSource from multiple threads"), and each thread gets its own stone picker for lich towers and strongholds (no holes in their walls). | `twilightforest` | `camafy.twilightWorldgenThreads` |  |
| `fantasy_worlds` | Nucleoid Fantasy (Multiworld): its worlds get Forge's load and unload events, are ticked from the start, and keep their own data (/planet create needs it). | `multiworld` |  |  |
| `multiworld_list_per_save` | Multiworld opens a world of its list only in the save that has it. | `multiworld` |  |  |
| `multimine_guard` | Multimine's server takes digging progress only for a loaded block in reach, no faster than by hand. | `multimine` | `camafy.multimineGuard` |  |
| `multimine_digging` | Digging a block that stays when broken (HT's TreeChop's chopped logs): every dig of it starts afresh (Jade shows its progress), Multimine's record of it ends when it is broken or chopped and a refused record leaves no crack behind, a resumed dig counts what Multimine held, and a dig another break ended breaks nothing more (no chop before the dig is finished). | `multimine` `treechop` | `camafy.digSync` |  |
| `backpack_nesting` | No backpack inside a backpack by way of a shulker box or a bundle (Useful Backpacks). | `usefulbackpacks` | `camafy.backpackNesting` |  |
| `prone_view_pose` | A player lying on land (Go Prone) looks and aims along their view. | `goprone` | `camafy.proneLooksAlongTheView` |  |
| `match_rule_hooks` | A minigame host can switch other mods' mechanics off per player: Carry On, Vein Mining, Multimine, Waystones, Go Prone, Combat Roll, Ping Wheel, Iron's Spells' allies. | `carryon` `veinmining` `multimine` `waystones` `goprone` `combatroll` `pingwheel` `irons_spellbooks` | `camafy.carryOnRules` `camafy.veinMiningRules` `camafy.multimineRules` `camafy.waystonesRules` `camafy.goProneRules` `camafy.combatRollRules` `camafy.pingWheelRouting` `camafy.ironsSpellsAllies` | `gamestart` |
| `ping_wheel_circle` | Ping Wheel: a ping in the default channel is shown to the pinger's party, faction and friends (in a match, their team) instead of to everyone on the server; [pingWheel] circle says who counts. | `pingwheel` | `camafy.pingWheelCircle` |  |
| `ping_wheel_waypoints` | Ping Wheel's pings are waypoints on Xaero's minimap and World Map for as long as their marker shows: named after the player who pinged, in their team's colour, moving with a pinged mob; Xaero draws no second mark in the world and saves nothing. | `pingwheel` `xaerominimap` | `camafy.pingWaypoints` |  |
| `ping_wheel_ships` | Ping Wheel: a ping on a Valkyrien Skies ship stays on the block it was put on and moves and turns with the ship, for everyone who has the ship loaded. | `pingwheel` `valkyrienskies` | `camafy.pingsOnShips` |  |
| `particular_breath_needs_air` | Particular: cold breath only as far as there is air for it: none in space or on the Moon, less and less above the clouds where Full Stop's air thins. | `particular` | `camafy.breathNeedsAir` |  |
| `living_horizon_pack` | Living Horizon (players drawn past the entity range): a vanished player is left out, and a mount is sent without its inventory, owner and other saved data. | `livinghorizon` | `camafy.livingHorizonPack` |  |
| `waystones_prices` | Waystones' list shows the price of each trip, as the server's economy priced it. | `waystones` | `camafy.waystonesPrices` | `camaeconomy` |
| `champion_stages` | Champions makes champions by the nearest player's Majrusz's Progressive Difficulty stage. | `champions` `majruszsdifficulty` | `camafy.championStages` |  |
| `warzone_graves` | Enigmatic Graves: a grave in CamaCraft Frontiers' Warzone can be robbed of part of its materials after a day. | `enigmaticgraves` | `camafy.graveRules` |  |
| `grave_finder_new_graves` | Enigmatic Graves gives a grave finder after a respawn only when that death made a grave: with keepInventory on, after a match's own death or a death whose items another mod took, it handed out a finder to an old, often emptied grave. | `enigmaticgraves` |  |  |
| `world_border_far_plane` | The game's world border is drawn with VS Genesis: its walls reached to the far plane's distance above and below the camera, which Genesis makes infinite, so they were never seen (only the red vignette near them). | `genesis` |  |  |
| `grave_tooltips` | Jade shows whose an Enigmatic Graves grave is (your grave, or the owner's name), how old it is, how to get the items back (right-click it or sneak onto it; only the owner can) and, in CamaCraft Frontiers' Warzone, when it can be robbed. | `enigmaticgraves` `jade` |  |  |
| `darkness_pinning` | True Darkness's settings held to the server's on every client while connected. | `darkness` |  |  |
| `vanilla_backport_dry_foliage` | Vanilla Backport's leaf litter takes its dry foliage colour without a new tint cache per block (each left a kilobyte behind in the chunk builder that drew it). | `vanillabackport` |  |  |
| `vanilla_backport_bundle_packets` | Vanilla Backport's bundles tell the server 'nothing selected' only for a bundle that had an item selected, once, when the cursor leaves it, instead of once a frame for every bundle shown in a menu and not pointed at (with a few bundles in a chest, or the creative menu's bundles, the client sent thousands of packets a second and the server kicked it for the packet rate). | `vanillabackport` |  |  |
| `dimdoors_packet_direction` | Dimensional Doors' clientbound packets (the Monoliths' particles, pocket syncs, Limbo's decay cracks, item slot updates) are sent from a dedicated server instead of failing with an error line each. | `dimdoors` | `camafy.dimdoorsPackets` |  |
| `panorama_screens_spin` | Panorama Screens' panorama turns by the real time between frames: no fast spin on a loading screen after a stall (it added the last full frame's timer delta again on every loading frame). | `panorama_screens` |  |  |
| `panorama_wide_fov` | Panoramas (the game's, Panorama Screens' and FancyMenu's) keep their 16:9 width on a wider screen: an ultrawide monitor sees the 16:9 view with its top and bottom cut off, not corners stretched into streaks with the cube's seams showing. | `minecraft` `fancymenu` |  |  |
| `waterframes_links` | WaterFrames 3: the server keeps a list of the sites frames, TVs and projectors may show ([waterframes] in camafy-common.toml: WaterFrames 2's 34 sites by default, a site covering its subdomains; blacklistMode refuses the listed sites instead). A new link from another site, a local file or anything without a website is refused when a player saves it (the screen's link, every playlist entry, from the block or a bound remote, /waterframes edit): the block keeps its old link and the player is told; the URL box shows such a link as not allowed. Staff with camafy.waterframes.anylink (operators) may save any link; links already on blocks are left alone. | `waterframes` |  |  |

### The game itself (36)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `local_chat` | Local text chat: players' chat reaches only who is near, with shout, faction and team channels (/ch) and a channel key. | `minecraft` | `camafy.chatRouting` `camafy.localChat` |  |
| `chat_routing` | Player chat is delivered through Camafy, so a mod's chat rules (Game Start's matches) keep vanilla's signed messages. | `minecraft` | `camafy.chatRouting` | `gamestart` `camasocial` |
| `combat_logging` | Combat tags: a player who logs out in a fight leaves a body that can be killed, and some commands wait out the fight. | `minecraft` |  |  |
| `text_filters` | The chat filter's word lists also judge sign lines, book pages, anvil item names (name tags), waystone names and Open Parties and Claims party and claim names (a blocked line is emptied or starred, masked words stay masked). | `minecraft` `waystones` `openpartiesandclaims` |  | `camasocial` |
| `kill_credit` | A kill by a hazard a player made (lava, fire, falling blocks, TNT, traps, the ground broken under someone) counts as that player's, with its own death message (config/camafy-killcredit.json). | `minecraft` | `camafy.killCredit` | `gamestart` |
| `ore_rates` | Chosen ores generate more or less often (config/camafy-oregen.json: a factor per placed feature id or ore block, with wildcards, judged per vein from the world seed; new chunks only). | `minecraft` | `camafy.oreRates` |  |
| `team_voice` | Team voice over Simple Voice Chat: a key that talks to the player's faction or team only. | `voicechat` | `camafy.teamVoice` | `gamestart` |
| `liquid_coatings` | Bodies and ships stay covered in the liquid they were in for a while (wet from water: fire goes out, drips). | `minecraft` |  | `flowfun` |
| `herd_panic` | Herd animals panic together: a hurt cow, pig, sheep or horse alarms its herd, which runs away from the attacker behind a leader, one after another (config/camafy-herds.json). | `minecraft` |  |  |
| `herd_fight_back` | A hurt herd animal, or one beside it, sometimes turns on its attacker for a blow or two instead of running (config/camafy-herds.json). | `minecraft` |  |  |
| `herd_baby_carry` | A baby herd animal picked up with Carry On counts as an attack on it by the player: the adults of its herd beside it turn on the player, the rest of the herd runs (config/camafy-herds.json, fightBack.babyTaken). | `carryon` | `camafy.herdBabyCarry` |  |
| `dimension_tickets` | One item is the ticket to other dimensions (config/camafy-portals.json; nothing until the file names a ticket): fire in a Nether frame, water in an Aether frame and the Undergarden's own item open no portal by themselves; the ticket used on the prepared frame (the fire, the frame beside the water, the Undergarden's frame, the Twilight Forest's pool) opens it and is used up. Free in the dimensions the file lists (by default all but the overworld kind), where a flint and steel also lights an Undergarden frame or a Twilight pool, so a broken return portal keeps nobody; creative players need no ticket; portals that exist are never touched. | `minecraft` `aether` `undergarden` `twilightforest` | `camafy.dimensionTickets` |  |
| `summon_multiples` | /summon takes a count and lists (pig 12, zombie,spider 5). | `minecraft` |  |  |
| `refused_use_resync` | A block placed or an item used where the server refuses it (another player's claim, spawn protection) is put back in the player's hand at once, instead of looking used up until the slot is clicked. | `minecraft` |  |  |
| `sift_time_names` | The Sift's tides (thrive_tide, flow_tide, endure_tide) are taken out of /time set and its suggestions; the tides and The Sift's beds keep working. | `the_sift` |  |  |
| `enchant_command` | /enchant sets an enchantment's level on the held item instead of only adding one: level 0 takes it off (from an enchanted book's stored enchantments too), any other level replaces the level there, higher or lower; adding a new one still checks that the item takes it and nothing on it excludes it; any level up to 255 is taken, past the enchantment's own maximum (a max_level rule of the enchantment rules that lowers it still holds); suggestions for the level run from 0 to its maximum; each change is said (added, changed from one level to another, removed, already so, had none). | `minecraft` | `camafy.enchantCommand` |  |
| `generated_waystones` | Waystones a structure placed (Towns and Towers, Integrated Dungeons and Structures, Integrated Stronghold) count as generated: with Waystones' generatedWaystonesUnbreakable on, a waystone nobody owns can't be mined out of creative. | `waystones` | `camafy.generatedWaystones` |  |
| `multiworld_wand_staff` | Multiworld's portal wand (the wooden axe) works only for players who may make portals (multiworld.portal or multiworld.admin): no more "position 1 set" lines for players chopping with a wooden axe. | `multiworld` | `camafy.multiworldWandStaffOnly` |  |
| `camera_fluid_cache` | The camera's fluid worked out once per frame instead of on every question. | `minecraft` | `camafy.fluidInCameraOncePerFrame` |  |
| `skin_lookup_retries` | A skin lookup that failed is asked for again. | `minecraft` |  |  |
| `loading_error_screen` | A boot where a mod failed to construct shows Forge's error screen instead of vanilla's resource pack rollback. | `forge` |  |  |
| `tab_list_rule` | Vanilla's tab list rule in single player again (Forge 1.20.1 counts unlisted entries such as player NPCs'). | `forge` | `camafy.tabListCountsListedPlayers` | `camafynpcs` |
| `login_read_repair` | A login that connects and then hears nothing ("Timed out") is repaired: the race in the game's connect. | `minecraft` | `camafy.loginReadRepair` |  |
| `rate_limit_by_clock` | server.properties' rate-limit counts packets per second of the clock, not per 20 ticks (no kicks after a freeze). | `minecraft` |  |  |
| `join_timeout_grace` | A client that has just joined and is busy loading is not timed out by the keep-alive. | `minecraft` |  |  |
| `serverbound_limits` | What a client may send a server is held to the game's own packet sizes and a byte rate. | `minecraft` |  |  |
| `watchdog_stuck_tick_only` | A dedicated server's watchdog stops it only when one tick has run for max-tick-time: it measures from the start of the tick in hand when the server is behind its schedule, so many slow ticks in a row are no longer reported as one tick of 60 seconds (a tick that never ends is stopped as before). | `minecraft` |  |  |
| `client_worlds_released` | A world the client leaves is let go: Valkyrien Skies' client listeners, Point Blank's recipe memos and Sound Physics Perfected's sound maps kept every world left reachable. | `valkyrienskies` `pointblank` `sound_physics_perfected` | `camafy.clientWorldsReleased` |  |
| `mob_equipment` | Staff deny or replace the items and armour mobs spawn with (config/camafy-mobequipment.json: per item id, tag or pattern, mob, slot and dimension, a chance), applied once as each mob's spawn is finalized; the pack replaces Caverns and Chasms' copper gear with Vanilla Backport's. | `minecraft` |  |  |
| `item_stats` | Staff change a tool's, weapon's or armour piece's values while the server runs (/itemstats: attack damage, speed and knockback, armour, toughness, knockback resistance, durability, mining speed and level, enchantability; per item, tag or id pattern; config/camafy-itemstats.json), and every client's tooltips follow. | `minecraft` |  |  |
| `dyed_portals` | Nether portals can be dyed: a creative player, or staff with camafy.portal.dye, right-clicks one with a dye and the whole portal takes its colour (sneaking clears it); every client with Camafy sees it, particles too, the swirl over the screen of a player standing in it, and with Colorful Lighting 2.14.4 or newer its light. | `minecraft` `colorful_lighting` |  |  |
| `bedrock_fog` | Bedrock fog: deep down near the bottom of an overworld-kind world, away from the sky light, a dark fog closes the view in, as the old void fog did (from about 28 blocks above the bottom to some 11 standing on the bedrock; not in creative or spectator; Distant Horizons' LODs close in with it). The sky closes in with it and is not drawn once the fog is whole, as under blindness, so no bright sky shows past the fog in a large cave. It comes and goes over about a second from the eye as drawn, never in a step (a jump across its line moves it by small steps), and the sky's sun, moon and stars fade with it before the sky is left out. Client option render.bedrockFog. | `minecraft` | `camafy.bedrockFogEase` |  |
| `login_protection` | A player who logs in (a network's server hop too) or changes dimension can't be hurt, targeted by mobs or knocked back until they are in control: until they act, press a movement key, walk off or stand idle with the world drawn, at most maxSeconds ([loginProtection]). | `minecraft` |  |  |
| `pointblank_shown_guns` | Point Blank 2.2's guns and grenades are drawn where no player holds them: on a pedestal (Supplementaries', Iron's Spells'), in an item frame, on an armor stand, in a mob's or an NPC's hand (Point Blank drew them only for a player and left them invisible there). | `pointblank` | `camafy.pointBlankShownGuns` |  |
| `pointblank_player_look` | Players holding a Point Blank 2.2 gun (other players, player NPCs) are drawn looking where they look, whatever this client's player holds: with Player Animator, Point Blank put the view's pitch and yaw back on a gun holder's head and arms only while the local player held a gun and no screen was open, so otherwise every gun holder's head pointed along its body, level. | `pointblank` `playeranimator` | `camafy.pointBlankPlayerLook` | `camafynpcs` |
| `pointblank_frame_guns` | A Point Blank 2.2 gun or grenade goes into an item frame: a right click with one on an empty frame (a glow frame, a frame on a ship) puts it in as any item goes in, with its ammunition and attachments, and nothing is fired. Point Blank took every right click while a gun was held for its aim, so the click never reached the frame. A frame that already holds something is left to Point Blank (a right click there aims). | `pointblank` | `camafy.pointBlankFrameGuns` |  |

### Chat and text boxes (0.1.143) (10)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `emoji_shortcodes` | Modern UI's emoji shortcodes (:fire:, :heart:) work in every text box, not only the chat box: an anvil's name (Easy Anvils' too, and its name tag editor), signs, books, server screens, waypoint and waystone names, and in the chat box the message text of a command (/msg, /r, /p, /me, a report's reason), with Modern UI's completions there; the table and the player's own switch are Modern UI's. | `modernui` | `camafy.emojiShortcodes` |  |
| `cursor_shapes` | The mouse cursor takes newer versions' shapes: a text cursor over a box, a pointing hand over buttons, sliders, tabs and links in the chat and in books, the arrow elsewhere (the system's own cursors; set only when the shape changes). Also over widgets no screen lists as its own: JEI's search box and arrows, a screen's buttons drawn by hand, other mods' buttons and fields by their class names, CreativeCore's controls (WaterFrames). Modern UI's, Resourceful Lib's (the quest book) and FancyMenu's screens keep their own. | `minecraft` | `camafy.cursorShapes` |  |
| `text_selection` | Text boxes select as newer versions' do: dragging the mouse over the text selects it, a double click selects the word under the mouse, a shift-click extends the selection by the shift key held at the click (the game read the last key pressed in the box, so a click after typing a capital letter selected). A click in a multi-line box moves its cursor (1.20.1's never did), and clicks land on the character clicked under Modern UI too. In the chat box, anvils, command blocks, the recipe book, JEI's search box and other mods' boxes built on the game's, one-line and multi-line. Books already did this; signs take no mouse in any version. | `minecraft` | `camafy.textSelection` |  |
| `chat_history` | The chat keeps more messages to scroll back through (camafy-client.toml [chat] historyLines, 1000; the game keeps 100). | `minecraft` | `camafy.chatHistory` |  |
| `chat_smooth_scroll` | The open chat scrolls smoothly, gliding to where the mouse wheel sends it (camafy-client.toml [chat] smoothScroll, smoothScrollMillis). | `minecraft` | `camafy.chatSmoothScroll` |  |
| `chat_tabs` | A chat history per channel: on a server that names its players' channels (CamaCraft Social's), the chat shows the picked channel's lines only, the others keep collecting meanwhile, and the open chat shows the channels as clickable tabs with a count of unread lines; lines of no channel (system lines, whispers, deaths, announcements) show in every tab. A switch between servers of a network (CamaCraft Networking) keeps every tab's lines and unread count. Nothing changes on other servers. | `minecraft` | `camafy.chatTabs` |  |
| `chat_shares_local` | Things a player shows in chat go where their chat goes: Quark's item sharing (Shift+T on a hovered item) reaches the players in talk range, the faction, team or party, or the readers of the channel the sharer talks on, instead of the whole server. | `quark` | `camafy.chatSharesLocal` |  |
| `emoji_presentation` | Emoji shown as emoji by default (the fire, wave, bow, bell and others the game's own font has small pictures for) are drawn from Modern UI's colour emoji font, as every other emoji is, in chat, on signs and everywhere else. | `modernui` | `camafy.emojiPresentation` |  |
| `update_notices_hidden` | Other mods' update notices are kept out of the chat: a line saying a newer version of a mod is out (The Sift, Vivecraft, Majrusz's library, SecurityCraft, Chunks Fade In) is dropped as it arrives, by a translation key in it or a piece of its text (camafy-client.toml [updateNotices] hiddenKeys, hiddenTexts: add a mod's line there), and noted in the log. The mods' own switches stay the first way to silence them. | `minecraft` | `camafy.hideUpdateNotices` |  |
| `chat_control` | Staff control the chat: /chat clear [players] empties players' chat on their screens, /chat off [time] [reason] and /chat on stop and start player chat (announced; staff with camafy.chat.bypass chat on), /chat slow <seconds> one message per player per so many seconds. | `minecraft` |  |  |

### The in-game browser (0.1.147) (2)

| Patch | What it does | Acts on | Older switch | Needed by |
|---|---|---|---|---|
| `browser_links` | Web links open in the in-game browser (Rinku's Chromium, which the pack starts with the game for FancyMenu) instead of the system browser: links in the chat, books, signs, server screens, FancyMenu's buttons and other mods' menus. The game's confirm screen still asks first and gets a third button, Open in my browser. Payment and sign-in pages go to the system browser, also when a page leads there (camafy-client.toml [browser] systemBrowserSites); [browser] blockedSites are opened nowhere; mailto:, discord: and file links go where they always went. | `rinku` | `camafy.browserLinks` |  |
| `rinku_downloads` | Rinku's pages refuse every download, the in-game browser's and FancyMenu's browser elements' alike: Rinku answers a download with Chromium's Save dialog, which a page drawn inside the game can't show, and the game crashed. The in-game browser names the refused file on its bottom line, and refuses downloads with this patch off too. | `rinku` | `camafy.rinkuDownloads` |  |

163 patches.

<!-- patches:end -->

## Configuration

| File | Sections | Notes |
|---|---|---|
| `config/camafy-common.toml` (both sides) | `[patches]`, `[valkyrienSkies]`, `[thirst]`, `[liquids]`, `[weather]`, `[c2me]`, `[genesis]`, `[air]`, `[worlds]`, `[create]`, `[commands]`, `[network]`, `[chat]`, `[voice]`, `[combat]`, `[economy]`, `[storage]` with `[storage.database]`, `[announce]`, `[schedules]`, `[bans]`, `[enchantments]`, `[clientMods]`, `[darkness]`, `[fields]`, `[screens]`, `[seasons]`, `[npcLooks]`, `[loginProtection]`, `[graves]`, `[champions]`, `[pingWheel]`, `[waterframes]`, `[news]` | Every key is commented in the file. `[network]` holds the per-player packet limits, the rate limit by the clock and the join timeout grace; `[storage]` the mode (`auto`, `local`, `network`, `database`). |
| `config/camafy-client.toml` | `[audio]`, `[render]`, `[compat]`, `[weather]`, `[valkyrienSkies]`, `[vmod]`, `[genesis]`, `[stellarView]`, `[manaHud]`, `[fields]`, `[playerList]`, `[screens]`, `[tooltips]`, `[voice]`, `[chat]`, `[browser]` | Looks and sounds on this client; `render.bedrockFog`, `[tooltips] hideLines`, `[fields] shaderPacksWithoutWorldDepth`, `[chat] historyLines`, `[browser] openLinksInGame`, `systemBrowserSites`, `blockedSites`. |
| `config/camafy-weight.toml` | `[general]`, `[entities]`, `[inventory]`, `[items]` | Densities, overrides and how much of a load counts. |
| `config/camafy-permissions.json` | | A level of the server owner's for any permission node (`/camafy permissions reload`). |
| `config/camafy-itembans.json` | | `/itemban`: the bans by kind (recipe, inventory, pickup, use, place, jei, creative, trade, open), in groups; transferable between servers. |
| `config/camafy-enchantments.json` | | `/enchantments`: an enchantment disabled, capped, shut out of a source, weighted or grouped. |
| `config/camafy-announcements.json` | | `/announce`: announcements at set times and the message rules (joins, deaths, advancements, the server-list text). |
| `config/camafy-herds.json`, `camafy-killcredit.json`, `camafy-mobequipment.json`, `camafy-itemstats.json`, `camafy-oregen.json`, `camafy-recolours.json`, `camafy-waterpurity.json` | | Each belongs to one patch or command (`/herds`, `/killcredit`, `/mobequipment`, `/itemstats`; ore rates; recolours; Thirst Was Taken's water purity by dimension and biome, `/waterpurity`), written with its defaults when missing. |
| `config/camafy-portals.json` | | Patch `dimension_tickets` (`/portalticket status\|reload`): the ticket item portals to other dimensions need (none by default: nothing is gated), the dimensions where lighting is free, the igniters that light an Undergarden frame or a Twilight pool there, per portal kind `needs_ticket`, `used_up`, `prepared`. |
| `config/camafy/screens/` | | Server screens defined as JSON ([SERVER_SCREENS.md](SERVER_SCREENS.md)). |

Pack-wide fixes have one switch each: a patch id, a config key or a `-Dcamafy.<name>` property named in the patch table and the changelog.

## Commands

`/camafy` lists every command Camafy and the mods built on it have; `/camafy <name> ...` is `/<name> ...` itself. Staff commands ask `permission.Permissions`: the operator level opens each, and a permissions mod (LuckPerms through Forge's permission API) can give its node `camafy.command.<name>` to staff who are not operators; `/camafy permissions` lists every node with its level.

| Command | What it does |
|---|---|
| `/camafy patches [id]`, `/camafy permissions [reload]`, `/camafy chunks` | The patches on or off and why; every permission node and its level (the file re-read); what holds each world's chunks in memory |
| `/camafy money [<player> [balance\|give\|take\|set ...]]` | The economy in use, a balance, a staff change with the reason `camafy:staff` |
| `/camafy storage status\|test\|migrate ...` | The shared storage's mode and health; a round trip; copying records between stores |
| `/camafy tooltip`, `/camafy portal color`, `/camafy protection` | Plain or hidden tooltip lines on a held item; a nether portal's dye; login protection |
| `/tick query\|rate\|freeze\|unfreeze\|step\|sprint` | 1.20.4's tick command |
| `/weather <type> [duration] [pos] [radius]`, `here`, `list`, `clear here\|all` | Local weather beside vanilla's `/weather` |
| `/seasons query\|set`, `/planet ...`, `/dimensions list\|close\|open` | The season; VS Genesis' bodies; worlds closed or redirected |
| `/combat ...` | Combat tags: status, tag, untag, the bodies of players who logged out, the settings |
| `/itemban ...`, `/enchantments ...`, `/itemstats ...`, `/mobequipment ...`, `/herds ...`, `/killcredit ...` | The rule files above, in game: add, remove, list, info, reload, a menu for bans |
| `/portalticket status\|reload` | Dimension tickets: the ticket in force, portals refused, the last one opened; the file read again |
| `/waterpurity [reload]` | Water purity by place: the purity of the water where you stand and the rule that decides it; the file read again |
| `/announce chat\|title\|actionbar\|countdown\|send\|list\|reload`, `/announce here ...` | Announcements to the network, or this server only |
| `/screen open\|show\|update\|close\|list\|reload` | Server screens |
| `/news [tab]`, `/news read <post>`, `/patchnotes`; staff `/news refresh\|status\|reset <players>\|whatsnew <players>` | News and patch notes from the website, only while `[news] url` is set (`camafy.command.news`, everyone; `camafy.command.news.admin`, level 2) |
| `/setwelcome network\|server [on\|off\|message\|title\|sound\|test]` | The first-join messages of the network and of this server (rules in `camafy-announcements.json`) |
| `/chat clear [players]`, `/chat off [time] [reason]`, `/chat on`, `/chat slow <seconds>\|off`, `/chat status` | Staff control of player chat (patch `chat_control`; `camafy.chat.bypass` chats through) |
| `/ch [<channel> [text]]`, `/ch hide\|show <channel>`, `[chat] shortcutCommands` (`/g`, `/staff`, `/pc`), `/teamvoice on\|off\|status`, `/msg` (`/w`, `/tell`) | Every chat channel in one command (talk, shout, faction, team and the ones a mod adds: CamaCraft Social's global, staff, party), each with `<mod>.channel.<id>.send` and `.read` permissions, one line or a switch; team voice over Simple Voice Chat; private messages, across the network through the mod that handles them |
| `/clientmods`, `/adminbypass`, `/shippath ...` | Refused clients; top staff pass every match refusal (other mods' admin modes follow it through `minigame.AdminBypassEvent`, 0.1.152) and, since 0.1.161, every cooldown and warm-up of a mod that asks `permission.Bypasses.waits` (also given to a rank by `camafy.bypass.waits`) and the combat timer; ship paths |
| `/summon pig*12`, `/summon zombie,spider*5` | Vanilla's `/summon` with counts and riding stacks (`[commands]`) |

## Network channels

All optional on both sides, registered through `network.CamafyChannel` with a fixed direction per message: `camafy:weather`, `thirst`, `fluidlog`, `coat`, `tick`, `seasons`, `field`, `screen`, `matchui`, `matchview`, `mechanics`, `bans`, `enchantments`, `itemstats`, `portals`, `protection`, `session`, `travel`, `markers`, `names`, `skin`, `darkness`, `genesis`, `jukebox`, `shipfire`, `shippath`, `voice`, `chatcontrol`, `textfilter`, `waterframes`, `bound`. A serverbound packet is a client's word: its handler checks everything against what the server knows, and what a client can send every tick has a per-player limit (`[network]`).

## Testing

- **Gametests** (`./gradlew runGameTestServer`, each set opt-in so none is compiled into the jar): `-PweatherTests` for the weather, chat, team voice, storage, economy, announcements, item bans, enchantments, herds, kill credit, screens, patches and the rest (`src/weatherTest`); `-Pcreate` for Create's flywheels (`src/createTest`); `-PadAstra` for Ad Astra's ship gravity (`src/adAstraTest`). `-PgameTestDir=run-game-test-<name>` runs a second set at the same time; `-PpatchesOff` runs as a pack that leaves the patches off. Publishing is refused while a test flag is on.
- **The pack harness** drives the real pack with Camafy's jar swapped in (`TESTING\PACK HARNESS` in the workspace): the scenarios and their lessons are in `DOCS\testing\HARNESS_SCENARIOS.md`, the set to run per area in `DOCS\testing\REGRESSION_SETS.md`.
- A new mixin into a core vanilla class is run in the main pack before it ships and the log grepped for "Mixin apply failed" and "conflict".

## Ground rules (the build enforces the first two)

- Only `compat/vs/impl/` (and VS's own mixins) may reference Valkyrien Skies classes, only `compat/thirst/impl/` Thirst Was Taken's, and each other optional mod's classes only the packages named under *Build*. The `checkIsolation` task fails the build otherwise.
- Nothing under `util/`, `weather/`, `charge/`, `liquid/`, `compat/thirst/`, `compat/create/`, `compat/voicechat/`, `compat/genesis/` or `compat/fantasy/` may reference client classes, because they run on dedicated servers (the weather's client half is `client/weather`, the charge mechanic's is `client/charge`, drinking by hand's is `client/thirst`; the liquid API has no client half).
- Camafy's mixins (`camafy.mixins.json`, package `mixin`) exist only where no event can do the job: into vanilla where it has no hook, and into other mods to repair them or let the pack's systems reach them. `CamafyMixinPlugin` applies a mixin into another mod only when that mod is loaded, and a repair only for the versions it was written against, so an update of that mod makes the repair lapse instead of crashing; every pack-wide fix has one switch (a config key or a `-Dcamafy...` property). Common and vanilla-client mixins are plain Mixin (no MixinExtras), never a contested `@Redirect` or `@ModifyConstant`, never `@ModifyArgs`. The config is not `required`, so a moved target is logged, not fatal.
- Client-only code lives under `client/` and is only reached from client-side code.
- Code joins Camafy when a second mod needs it, or when it fixes a bug that exists in two or more copies.
- Versioning is SemVer. While Camafy is 0.x, a minor bump (0.1 → 0.2) may break the API, so consumers declare `[0.1.<floor>,0.2)`, the floor being the version that added what they use.

## Cross-mod rules

- **Camera angles:** handlers that *set* yaw/pitch/roll outright run at `HIGH` or above; handlers that *add* to them (shakes, bounces) run at `NORMAL` or below. Camafy's `CameraShake` runs at `LOW`.
- **XP-bar slot:** claim `XpBarSlot` rather than cancelling vanilla overlays.
- **Physics:** before scripting an entity's motion, claim the aspects you take over (`PhysicsOwnership`). Before acting on an entity, respect other mods' claims.
- **Damage rules:** test damage tags (`#minecraft:is_fall`, `#camafy:is_impact`, …), never exact vanilla damage types. Full Stop replaces vanilla fall damage.
- **Blocks and players outside normal events:** ask `MatchPolicies.mayAlter` / `canHarm` first.

## Documents

- [CHANGELOG.md](CHANGELOG.md): every version, newest first. The workspace's `DOCS\history\CAMAFY_HISTORY.md` has the same from 0.1.78 on, with the causes and numbers.
- [SERVER_SCREENS.md](SERVER_SCREENS.md): server screens for developers: the JSON format, the Java API, live updates, what the server checks.
- `docs/`: [WEATHER.md](docs/WEATHER.md), [ECONOMY.md](docs/ECONOMY.md), [SHARED_STORAGE.md](docs/SHARED_STORAGE.md), [SHIPS.md](docs/SHIPS.md), [PATCHES.md](docs/PATCHES.md), [PACKAGES.md](docs/PACKAGES.md), [BUNDLED_LIBRARIES.md](docs/BUNDLED_LIBRARIES.md), [NEWS.md](docs/NEWS.md).
- The workspace's plans: `DOCS\plans\CAMAFY_PLAN.md`, `SEASONS_PLAN.md`, `WEATHER_LIFE_PLAN.md`, `CELESTIAL_PLAN.md`, `COMMS_PLAN.md`; the rules every mod follows and the evidence behind them: `DOCS\LESSONS.md`.

## Licence

GPL-3.0 (`LICENSE`). The nested libraries keep their own licences: MixinExtras and Flywheel MIT, MariaDB Connector/J LGPL-2.1 ([docs/BUNDLED_LIBRARIES.md](docs/BUNDLED_LIBRARIES.md)).
