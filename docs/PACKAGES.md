# Packages

For mod developers. Everything is in `net.camacraft.camafy`. The Javadoc of each class has the details, and the sources jar is published with the library.

Every feature that depends on another mod is safe to call without that mod. You get an empty or default answer.

## Basics

| Package | What it's for | Start with |
|---|---|---|
| `network` | Channels where each message has a fixed direction, and checks for values from clients | `CamafyChannel`, `Packets`, `NetValidate`, `Codecs` |
| `network` | Why a player left: by choice, by a lost connection or by a kick | `Disconnects` |
| `config` | Safe config reads, lists of ids with tags and wildcards, `id=value` lists, moving old defaults to new ones | `ConfigUtil`, `IdMatcher`, `KeyValueList`, `ConfigMigrator` |
| `data` | Saved data, NBT helpers, and data per player that is cleared on logout | `SavedDataUtil`, `NbtCodecs`, `PlayerSessions` |
| `permission` | Permissions for commands and actions, with an operator level as the default | `Permissions`, `Bypasses` |
| `command` | Adds your command to `/camafy` | `CamafyCommands.add` |
| `patch` | Whether a patch is on | `Patches.isOn` |
| `util.math` | Rotations, frames and unit conversions | `EntityRotation`, `QuaternionUtil`, `Rotation24`, `Units` |
| `util.color`, `util.anim` | Colors and easing | `Argb`, `Ease`, `Easing`, `Approach` |
| `util.io`, `util.text`, `util.log` | JSON files, number formats, log lines that appear once | `JsonStore`, `Fmt`, `LogOnce` |

## Other mods

| Package | What it's for | Start with |
|---|---|---|
| `compat` | Checks for a mod, also from a mixin plugin. Loads an integration only when its mod is there and turns it off when it fails | `ModPresence`, `SoftDep` |
| `compat.vs` | Valkyrien Skies ships, see [SHIPS.md](SHIPS.md) | `Ships`, `ShipRef` |
| `compat.gravity` | The direction and strength of gravity. Gravity mods register a `GravityProvider` | `Gravity`, `GravityFrame` |
| `compat.scale` | The size of an entity next to its normal size, and speeds for resized entities | `EntityScale` |
| `compat.genesis` | VS Genesis planets, moons and stars: place, size, gravity and world | `Celestials`, `CelestialSettings` |
| `compat.space` | Whether there is air, and whether a space suit is complete and supplies air | `Air`, `SpaceSuits` |
| `compat.thirst` | Thirst Was Taken, and drinking any liquid by hand | `Thirst`, `LiquidDrinks` |
| `compat.fantasy` | Worlds that are made and deleted while the server runs | `FantasyWorlds.whenAdded`, `whenDeleting` |
| `compat.pingwheel` | Ping Wheel pings from the server | `Pings` |
| `inventory` | Item slots outside the normal inventory, such as Curios | `ExtraSlots` |

## Physics and entities

| Package | What it's for | Start with |
|---|---|---|
| `physics` | Fall speed and damage as in vanilla, fast raycasts, collision checks, bounces, an entity with all its riders | `VanillaFall`, `FastRaycast`, `Collisions`, `Impacts`, `EntityStack` |
| `physics` | Which mod moves an entity right now, and pushes for entities another mod moves | `PhysicsOwnership`, `Impulses` |
| `physics` | The damage tag `#camafy:is_impact` | `ImpactTags` |
| `weight` | The mass of entities, items and blocks in kilograms | `Weights` |
| `charge`, `client.charge` | Holding a button to charge: strain, aim error, shaking hand and charge bar | `HoldStrain`, `AimScatter`, `HandTremor`, `ChargeBar` |
| `npc` | Shows any living entity as a player with a skin | `NpcLooks` |
| `skin` | Gives a player another skin | `PlayerSkins` |
| `restraint` | Ties a player's hands and leads them on a chain | `BoundPlayers` |
| `protection` | Protects a player from damage for a short time | `LoginProtection` |
| `mob.herd` | Herds of animals: members, leader, panic | `Herds` |

## World

| Package | What it's for | Start with |
|---|---|---|
| `world` | What kind a dimension is, closed dimensions, redirects, and marks on block positions | `Dimensions`, `ClosedDimensions`, `DimensionRedirects`, `BlockMarks` |
| `weather` | Local weather, see [WEATHER.md](WEATHER.md) | `Weathers`, `WeatherType` |
| `season` | The season, and temperature and precipitation at a place | `Seasons` |
| `tick` | The tick rate, and whether the world is frozen | `TickRates.of(level)` |
| `liquid` | Properties of liquids, reactions between two liquids, and the direction they fall | `Liquids`, `LiquidProperties`, `LiquidReactions`, `LiquidGravity` |
| `liquid.coating` | Entities and ships covered in a liquid | `Coatings` |
| `liquid.logging` | Any liquid in blocks that can be waterlogged | `FluidLogging` |
| `light` | Dynamic lights. Lively Lighting draws them | `DynamicLights`, `DynamicLightProvider`, `LightSource` |
| `region` | Boxes, cylinders and spheres in JSON, and a selection tool | `Region`, `RegionSelections` |
| `field` | A visible wall around an area, with a screen tint on the wrong side | `Fields`, `Field` |
| `map` | Markers on Xaero's maps from the server | `MapMarkers` |
| `portal`, `portal.ticket` | Dyed Nether portals, and an item that opens portals | `DyedPortals`, `DimensionTickets` |

## Players and servers

| Package | What it's for | Start with |
|---|---|---|
| `combat` | Whether a player is in combat, and the bodies of players who logged out in combat | `Combat`, `CombatBodies` |
| `combat.blame` | Credit for kills by lava, fire, traps and falling blocks | `KillCredit`, `BlamedKillEvent` |
| `minigame` | The rules of a running match. A minigame host registers a `MatchPolicy` | `MatchPolicies` |
| `minigame` | Minigames another mod can host | `Minigames`, `MinigameProvider` |
| `minigame.ui` | HUD widgets, waypoints and banners for a match | `MatchUi` |
| `team` | Who is on whose team. A mod with teams registers a `TeamProvider` | `Teams` |
| `chat` | Local chat, channels, private messages, word filters. A mod with chat rules registers a `ChatRouter` | `LocalChat`, `ChatChannels`, `PrivateMessages`, `TextFilters` |
| `social` | Friends, parties, badges, nicknames, player settings and hidden staff | `Friends`, `Parties`, `Badges`, `DisplayNames`, `PlayerSettings`, `Vanish` |
| `economy` | The currency, see [ECONOMY.md](ECONOMY.md) | `Economy`, `Price` |
| `storage` | Records for one server or a whole network, see [SHARED_STORAGE.md](SHARED_STORAGE.md) | `Storage` |
| `servers` | The other servers of a network and moving players there | `ServerNetwork` |
| `announce`, `schedule` | Messages to every player, and opening times | `Announcements`, `Schedule` |
| `news` | News from a website, see [NEWS.md](NEWS.md) | `News` |
| `screen` | Screens a server opens on the client, see [SERVER_SCREENS.md](SERVER_SCREENS.md) | `ServerScreens` |
| `screen` | Buttons in the villager trading screen | `MerchantButtons` |
| `tooltip` | Tooltips with only the name and lore, or with some lines hidden | `PlainTooltips` |
| `bans`, `enchant`, `itemstats` | Item bans, enchantment rules and changed item stats | `ItemBans`, `EnchantControl`, `ItemStats` |
| `clientmods` | The mods on a player's client | `ClientMods` |

## Client

| Package | What it's for | Start with |
|---|---|---|
| `client.gui.hud` | The slot of the experience bar, bars, hints and overlays | `XpBarSlot`, `HudBar`, `HudHint`, `HudOverlays` |
| `client.gui.theme` | Menus in the shared look, links between menus, a color picker | `DashboardScreen`, `ThemedButton`, `DashboardLinks`, `ColorPickerScreen` |
| `client.input` | Whether a key is held, and which key belongs to a mapping | `Keys`, `KeyResolver` |
| `client.render` | Whether an entity is being drawn in a menu | `GuiEntityRender` |
| `client.camera`, `client.sound` | Camera shake and muffled sound | `CameraShake`, `AudioEffects` |
| `client.anim` | Values that fade at any frame rate | `AnimatedFloat`, `Blink` |
| `client.weather` | How a weather looks and sounds | `WeatherRenderer` |
| `client.browser` | Web pages in the game, with Rinku | `InGameBrowser`, `LinkRouting` |
| `client.texture` | Textures recolored from other mods' textures | `Recolours` |

## Examples

A network channel:

```java
public static final CamafyChannel NET = CamafyChannel.create(id("main"), "1");

NET.serverbound(ThrowMessage.class, ThrowMessage::encode, ThrowMessage::decode, ThrowMessage::handle);
NET.clientbound(SyncMessage.class, SyncMessage::encode, SyncMessage::decode, SyncMessage::handle);
NET.toTrackingAndSelf(player, new SyncMessage(player));
```

`createOptional` makes a channel that either side can lack. Use `Packets` in the handlers to run them on the main thread.

An optional mod:

```java
interface FishHooks { float scale(ItemStack stack); }

static final FishHooks HOOKS = SoftDep.load("aquaculture",
        "com.example.compat.FishHooksImpl", FishHooks.class, stack -> 1.0F);
```

Only `FishHooksImpl` may use classes of the other mod.

A command with a permission:

```java
Commands.literal("arena").requires(Permissions.require("mymod", "command.arena", 2))
```

A claim on an entity your mod moves. Repeat it every tick:

```java
PhysicsOwnership.claim(entity, id("rope"), PhysicsAspect.bits(PhysicsAspect.MOTION), 3);
```

## Rules for mods that share a game

- Before you move an entity by script, claim it with `PhysicsOwnership`. Before you push one, check `claimedByOther`.
- To push an entity another mod moves, use `Impulses.add` instead of `setDeltaMovement`.
- Claim `XpBarSlot` to draw in the place of the experience bar. Don't cancel the vanilla overlay.
- Camera handlers that set angles run at priority `HIGH` or above. Handlers that add to them run at `NORMAL` or below.
- Check damage with tags such as `#minecraft:is_fall` and `#camafy:is_impact`. Other mods replace the vanilla damage types.
- Before you hurt a player or change blocks outside the normal events, ask `MatchPolicies.canHarm` or `mayAlter`.
- If you move things from a tick event, check `TickRates.of(level).runsNormally()` first.
- Give lights to `DynamicLights` instead of placing light blocks.
- Turn the position of a block on a ship into its place in the world before you compare it with anything. See [SHIPS.md](SHIPS.md).

## Rules for code in Camafy

- Code belongs here when two mods need it.
- Classes of another mod may only appear in the package made for that mod. The `checkIsolation` task checks this in every build. The list of packages is in `build.gradle`.
- Client classes only appear under `client`. Packages such as `util`, `weather` and `liquid` also run on dedicated servers.
- A fix or a gameplay feature is a patch, see [PATCHES.md](PATCHES.md#adding-a-patch).
- Mixins into Minecraft use plain Mixin, because mods that build on Camafy run them in development without MixinExtras. Mixins into other mods may use MixinExtras.
- Don't use `@ModifyArgs`. It crashes Forge 1.20.1 at startup.
- Avoid `@Redirect` and `@ModifyConstant` where another mod may change the same instruction. Only one of them can win, and the other mod may crash.
- A mixin for another mod lists the versions it was made for in `CamafyMixinPlugin`.
- Handlers for messages from clients check every value against what the server knows.
- Until 1.0, a new minor version may change the API.

## Tests

`./gradlew runGameTestServer` runs the game tests. Each set has a flag:

| Flag | Tests |
|---|---|
| `-PweatherTests` | Weather, chat, storage, economy, item bans, screens and most other features |
| `-Pcreate` | Create |
| `-PadAstra` | Gravity from Ad Astra |

`-PpatchesOff` runs them with all patches off. `-PgameTestDir=run-game-test-2` uses another folder, so two sets can run at once. You can't publish while one of the first two flags is set.
