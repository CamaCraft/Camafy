# Camafy

The shared library behind Camawama's mods (Forge 1.20.1). It adds no blocks, items or other content, and its one network channel carries local weather. It only holds the code every mod used to carry its own copy of. A bug fixed here is fixed in every mod that uses it.

- **Mod id:** `camafy` · **Package:** `net.camacraft.camafy` · **Licence:** GPL-3.0 (see `LICENSE`)
- **Needs:** Minecraft 1.20.1, Forge 47.4+. Valkyrien Skies 2.4.11+ is optional; the ship utilities fall back to plain-world behaviour without it.
- **Sides:** it works on the client only, the server only, or both (`displayTest = IGNORE_ALL_VERSION`). Server-only mods such as Game Start and Lively Lighting need vanilla clients to be able to join.

## Using Camafy in a mod

1. Publish Camafy locally. Run this from this folder after every Camafy change:
   ```
   ./gradlew publishToMavenLocal
   ```
2. In the mod's `gradle.properties`:
   ```properties
   camafy_version=0.1.7
   camafy_version_range=[0.1.1,0.2)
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

## Ground rules (the build enforces the first two)

- Only `compat/vs/impl/` may reference Valkyrien Skies classes. The `checkIsolation` task fails the build otherwise.
- Nothing under `util/` or `weather/` may reference client classes, because they run on dedicated servers (the weather's client half is `client/weather`).
- Camafy's mixins (`camafy.mixins.json`, package `mixin`) are few: they exist only where no event can do the job. Most are client-only; the weather ones in `mixin/weather` also run on servers (vanilla's weather getters have no event). The config is not `required`, so a moved target is logged, not fatal.
- Client-only code lives under `client/` and is only reached from client-side code.
- Code joins Camafy when a second mod needs it, or when it fixes a bug that exists in two or more copies.
- Versioning is SemVer. While Camafy is 0.x, a minor bump (0.1 → 0.2) may break the API, so consumers declare `[0.1.0,0.2)`.

## What's inside

| Package | What it's for | Replaces |
|---|---|---|
| `network` | `CamafyChannel` registers every message with the direction it may travel, and its send helpers are named for exactly who receives (`createOptional` for a channel neither side must have). Also `Packets` (main-thread handling and the handled flag), `NetValidate` (NaN-safe clamping of client input) and `Codecs`. | Nine hand-rolled channels; missing-direction and NaN bugs |
| `config` | `ConfigUtil` (safe reads before load), `IdMatcher` (ids, `#tags`, wildcards, `/regex/`), `KeyValueList` (`id=value`), `ConfigMigrator` (moves stale defaults forward). | WallJump BlockListMatcher, WeightRS parseMap, Nice Catch ConfigMigrations |
| `data` | `SavedDataUtil`, `NbtCodecs`, `PlayerSessions` (per-player state cleared on logout and server stop). | Session maps in Better Toss / Nice Catch |
| `compat` | `ModPresence` (safe at mixin time), `SoftDep` (optional integrations that disable themselves on failure instead of crashing). | About 25 reflection bridges |
| `compat.vs` | Valkyrien Skies utilities: ships, ship handles, entities riding ships, one shared force queue, and `ShipCollisions` (ship-vs-terrain and ship-vs-ship contacts, delivered on the server thread, on every VS physics backend: see below). See the javadoc. | VS compat in 9 mods |
| `compat.gravity` | A gravity bridge. Gravity Unbound registers a `GravityProvider`; other mods ask `Gravity`, which falls back to vanilla gravity when no provider is registered. `GravityFrame` does the frame maths. `Gravity.strength` is the real local gravity (0 in VS Genesis's space and Ad Astra's orbits; see 0.1.7). `Gravity.isAnchored` says whether the gravity mod holds an entity fast to its surface (standing on Gravity Unbound's plating, clinging with Surface Cling). | Full Stop / WallJump / MKW gravity reflection |
| `compat.scale` | `EntityScale`: an entity's size next to its type's normal size (read generically, so it sees babies, slimes and Pehkui alike), and Pehkui's motion scale, which a mod setting a velocity divides by (`velocityFor`) so a resized entity moves the real distance. | |
| `weight` | Mass in kg for every entity: hitbox volume × density, overrides, carried items, item and block mass. A block item weighs a litre of its placed block (`itemBlockMassMultiplier`), and `carriedWeightFraction` sets how much of a load counts. Configured in `camafy-weight.toml`. | WeightRS's model, Full Stop's EntityWeight |
| `physics` | `VanillaFall` (vanilla-exact fall speed and damage), `FastRaycast`, `Collisions`, `Impacts` (bounce and closing speed), `EntityStack`. | Full Stop / WallJump / WeightRS copies |
| `util.math` | `EntityRotation` (yaw/pitch/roll, look vectors, frames), `QuaternionUtil`, `Rotation24`, `Units`. | Gravity Unbound / MKW / Full Stop maths |
| `util.color`, `util.anim` | `Argb` (colour maths and parsing), `Ease` / `Easing` / `Approach`. | Duplicated colour and easing code |
| `util.io`, `util.text`, `util.log` | `JsonStore` (atomic UTF-8 JSON), `Fmt` (locale-safe numbers), `LogOnce`. | |
| `client.gui.hud` | `XpBarSlot` gives the XP-bar slot to one mod per frame, so bars never overlap. Also `HudBar` (the shared bar styles), `HudHint`, and `HudOverlays` (overlay registration with visibility gates). | Better Toss / Nice Catch / MKW bars |
| `client.input` | `Keys` (physical key state, display text), `KeyResolver` (No Conflict tells Camafy which physical key drives a mapping, and Binders asks). | Binders ↔ No Conflict reflection, three raw-key pollers |
| `client.sound` | `AudioEffects`: live low-pass filtering from several mods at once, where the strongest request wins. | Full Stop AudioFilterManager |
| `client.camera` | `CameraShake` (trauma model). | Space Events camera shake |
| `client.render` | `GuiEntityRender`: whether an entity is being drawn as a GUI portrait (the inventory paper doll and every screen using `InventoryScreen.renderEntityInInventory`). Camafy keeps portraits of entities seated on Valkyrien Skies ships upright; mods that turn models in the world check it. | Gravity Unbound's GuiRenderState |
| `client.anim` | `AnimatedFloat` (frame-rate-independent fades), `Blink`. | |
| `physics` (ownership) | `PhysicsOwnership`: mods claim *aspects* of an entity's physics (IMPACT, G_FORCE, BOUNCE, CONTACT, BLOCKS, MOTION, ENVIRONMENT), either with a standing claim function or a timed per-entity claim. Full Stop checks the claims before acting, and movement mods check them to decide who writes a player's motion. Also `markDiscontinuity` (a move that isn't real velocity) and the `camafy:is_impact` damage tag (`ImpactTags`). | MKW↔Full Stop, Grapple Unbound↔WallJump, Space Events blasts |
| `weather` | Local weather: weather types, cells in places (priority layering, drift, lifetimes), per-position queries (`Weathers.at`), vanilla's rain, thunder, snow, lightning and sleeping made local, the wind field (`Wind`), `Shelter`, natural spawning, `/weather` additions. See **Custom weather**. | |
| `client.weather` | How weather looks and sounds: `WeatherRenderer` hooks (sky, clouds, light, fog, precipitation, particles, world rendering, overlay, post effect, ambient loop), `PrecipitationSheet`, `ShaderPacks`. | |
| `minigame` | The contract between minigame mods (MKW's race) and a host (Game Start), and `MatchPolicies`: the host's rules (in a match? may X harm Y? may this block change?) for mods that act outside normal damage and break events. | MKW ↔ Game Start reflective bridge |

## Ship collisions on every VS backend

`ShipCollisions` hands every subscriber the same contacts, whichever physics backend Valkyrien Skies runs (`physicsBackend` in `<world>/serverconfig/valkyrienskies/vs-core-server.toml`):

- **`KRUNCH_PHYSX`, `KRUNCH_JOLT`:** VS fires collision events, and Camafy passes them on (`ShipCollisions.source() == NATIVE`).
- **`KRUNCH_CLASSIC`** (VS's default) fires none at all. Camafy's fallback detects the crashes itself (`FALLBACK`): a ship that suddenly loses speed has its surface hull blocks probed for terrain (or another ship's blocks) just ahead of them, and each hit becomes a contact in the same shape as VS's.
- The backend is read when the server starts, and the choice is logged once. If it can't be read, the fallback runs until VS fires its first event; after that only VS's events are used, so no crash is reported twice.
- Measured conventions (points, normals, before/after-solver speeds, points per hit) and the fallback's limits are in the `ShipCollisions` javadoc.
- `-Dcamafy.collisionFallback=auto|off|force|shadow` (default `auto`; `shadow` logs the fallback's contacts next to VS's for comparison), `-Dcamafy.vsPhysicsBackend=KRUNCH_CLASSIC|KRUNCH_PHYSX|KRUNCH_JOLT|unknown` (overrides the detection), `-Dcamafy.debugCollisions=true` (logs every collision, each fallback probe and its cost), `-Dcamafy.vsCollisionNormal=towardA|towardB`.
- `ShipCollisions.source()` is new in 0.1.2; a mod that calls it needs `camafy_version_range=[0.1.2,0.2)`.

## GUI portraits on ships

A player seated on a Valkyrien Skies ship (a helm, a VS or Create seat) is drawn turned with the ship, which is right in the world. VS applies the same turn to the inventory paper doll, so on a tilted or turned ship the doll swung around and over the rest of the inventory. Camafy's client mixin puts the doll's pose back to vanilla's for GUI portraits only, and `GuiEntityRender.active()` tells other mods (Gravity Unbound's gravity poses) when a portrait is being drawn.

The fix edits the pose matrices in place instead of popping and pushing (`client.render.PortraitPose`): other mods push their own poses at the same spot (Pehkui pushes two), and 0.1.3's pop/push undid Pehkui's copy instead of VS's transform whenever Pehkui's callback ran between VS's and Camafy's.

## Custom weather

Local weather in vanilla's style: a thunderstorm over one valley while the next is sunny, a sandstorm in the desert, a blizzard in the mountains. Camafy is the framework; the weathers come from a weather mod.

**Model.** A `WeatherType` has *cells*: circles in the world (every height, or a band of heights) with an intensity (fade × strength × a smooth falloff across the outer part of the radius), a lifetime with fade-in and fade-out, and an optional drift (random, or with the wind). A dimension holds any number of them. They are saved with it, indexed on a 128-block grid (a position query reads one bucket), and sent to the players near them. Where cells overlap they are layered by priority: each one replaces what is below it (blended by its intensity), or adds to it for `overlay()` types, so the highest priority wins at full strength. Wherever no cell is, vanilla's global clear/rain/thunder cycle is the *background*. `Weathers.setBackgroundMode(BackgroundMode.OFF)` stops that cycle from starting weather on its own, so all natural weather comes from cells.

**Vanilla follows the cells.** `isRainingAt(pos)` is answered for its position. Vanilla's position-less getters (`getRainLevel`, `getThunderLevel`, and through them `isRaining` and `isThundering`) are answered for the *weather context*:

| Where | Context | So, locally |
|---|---|---|
| Server, ticking a chunk | its centre | lightning strikes only under thunder (lightning rods, skeleton traps), snow layers, ice and cauldrons follow the local weather, and mobs spawn in local thunder's dark |
| Server, ticking an entity | its position | bees and foxes, trident channeling, and through `isRainingAt`: `isInRain`, riptide, endermen, fire on entities, fishing bites, farmland |
| Server, scheduled block tick | the block | fire burns out in local rain |
| Server, nothing ticking (vanilla's weather cycle, sleeping, login packets, other mods' level-wide checks) | none: the **background** | ask `Weathers.at(level, pos)`, or wrap vanilla calls in `Weathers.withContext(level, pos, …)` |
| Client | the camera | sky, clouds, fog colour, lightmap and sun/moon/stars darken by the cell's *sky darkening* (so rain can fall under a blue sky), shader packs' `rainStrength`, and any mod asking the client "is it raining?" |

Vanilla's rain and snow sheet, splashes and rain sounds are drawn per position whenever a cell is within reach of them. That uses vanilla's textures and snow in cold biomes, and cells fade out across their edges. Elsewhere vanilla's own code runs untouched. A `Precipitation.SNOW` cell (a blizzard) also settles snow and freezes water in biomes too warm for vanilla snow, at vanilla's rate and by vanilla's rules. **Sleeping:** where a cell covers the bed, the bed's own weather decides whether it is dark enough to sleep (vanilla's `isDay` sum with the local rain and thunder). Sleeping through the night resets the background as vanilla does, and ends the cells covering a sleeper whose type is `clearedBySleep` (by default the ones that rain or thunder). Storms nobody slept under carry on.

**Registering a weather (both sides, mod construction or common setup):**
```java
public static final WeatherType BLIZZARD = Weathers.register(WeatherType.builder(id("blizzard"))
        .rain(1).precipitation(Precipitation.SNOW)          // counts as rain; snow falls and settles
        .skyDarkening(1.5F)                                   // 0 none, 1 like rain, 2 like a thunderstorm
        .priority(10)                                         // wins where it overlaps lower priorities
        .radius(96, 192).falloff(0.3F).duration(6000, 12000).fade(300, 400)
        .drift(3, 8, WeatherType.Drift.WITH_WIND)             // m/s
        .wind(CellWind.vortex(14, 3))                         // adds to Wind.at inside the cell
        .windEffects(WindEffects.vanillaDrag())               // pushes arrows, items, boats, players
        .entityEffect(LivingEntity.class, 20, (level, entity, cell, intensity) -> {
            if (Shelter.isExposed(entity)) entity.setTicksFrozen(entity.getTicksFrozen() + (int) (40 * intensity));
        })
        .spawns(SpawnRules.builder().perDay(1.5).biomes(BiomeTags.IS_MOUNTAIN).surfaceHeight(90, 320).build())
        .build());
```
**Its look (client only, e.g. `FMLClientSetupEvent`):**
```java
ClientWeathers.register(BLIZZARD.id(), new WeatherRenderer() {
    public void fog(WeatherView view, ViewportEvent.RenderFog event) {
        event.setFarPlaneDistance(Mth.lerp(view.intensity(), event.getFarPlaneDistance(), 20F));   // denser toward the core
    }
    public Vec3 skyColor(WeatherView view, Vec3 color) { return color.lerp(new Vec3(0.85, 0.9, 1.0), view.intensity() * 0.5); }
    public AmbientSound ambientSound() { return new AmbientSound(MySounds.BLIZZARD_WIND.get(), 0.9F, 1F, 128); }   // heard 128 blocks out
});
```
Every `WeatherRenderer` hook defaults to nothing. *At the camera* (called while inside a cell, with its intensity there): `skyColor`, `cloudColor`, `skyBrightness` (the lightmap), `fogColor`, `fog`, `renderOverlay`, `renderPostEffect` (heat haze; never called while a shader pack is on). *Near the camera* (cells within `range()`): `renderPrecipitation` (inside vanilla's weather pass; `PrecipitationSheet` draws a vanilla-style sheet with your texture), `tickPrecipitation` (with vanilla's rain particles), `renderLevelStage` (every `RenderLevelStageEvent` stage: mirages, distant rain curtains), `clientTick`, `ambientSound`. Set `replacesVanillaPrecipitation()` when the type draws its own precipitation (hail): vanilla's rain then fades out across the cell's edge.

**Queries (both sides):** `Weathers.at(level, pos)` returns a `LocalWeather`: the background, the cells there with their intensities, the rain and thunder levels, what falls, `isRaining` / `isThundering` / `isSnowing`, whether the spot is out under the sky, and the wind. There is also `Weathers.intensity(level, pos, type)`, `rainLevelAt`, `isThunderingAt`, `isSnowingAt`, `cells`, `cellsNear`, `withContext` and `withoutContext`. On the server: `spawn(level, CellSpec.of(type).at(x, z).radius(r).duration(t))`, `endAll`, `endAt`, `serverCells`, and each `ServerWeatherCell`'s controls (`end`, `moveTo`, `setVelocity`, `setStrength`, `data()`). Events on the Forge bus: `WeatherEvent.CellStart` (cancelable), `CellEnd`, `BackgroundChange`.

**Wind.** `Wind.at(level, pos)` is the wind in m/s: the base wind plus every cell's `CellWind` there (`uniform`, `alongDrift`, `outflow`, `vortex`, or your own function). A weather mod sets the base wind with `Wind.setBaseProvider((level, x, y, z) -> …)`. Camafy doesn't sync it, so compute it from what both sides know: the dimension, the position, game time and day time. Full Stop, Better Toss, Nice Catch or a boat mod can read `Wind.at` directly. `Wind.perTick` converts to blocks per tick.

**Shelter.** `Shelter.isExposed(entity)` and `isExposed(level, pos)` test vanilla's rain rule: nothing motion-blocking overhead, so leaves and glass shelter. They also count a Valkyrien Skies ship hull above (a box test, then one ray only when a ship is overhead). They never load a chunk.

**Natural spawning.** Every 200 ticks, with `doWeatherCycle` on, each 512-block region with a player rolls each type with `SpawnRules`: `perDay` cells per in-game day per region, however many players are in it. The centre is placed `distance` blocks from a player in a loaded chunk, and must pass the dimension, biome, surface-height and `when` rules, `maxPerDimension` and `minSpacing`. With `doWeatherCycle` off nothing spawns, and cells neither age nor drift (they do finish fading in or out).

**Commands** extend vanilla's `/weather`, at the same op level 2:
```
/weather clear|rain|thunder [duration]       vanilla, unchanged: the background weather
/weather <type> [duration] [pos] [radius]     start a cell (default: at you, the type's own size and life); a bare path works when unique
/weather here                                 the weather at your position (background, cells, levels, wind, shelter)
/weather list                                 this dimension's cells, nearest first
/weather clear here | all [type]              end the cells at your position, or all of them (of a type)
```
`/weather clear` with or without a duration only clears the background; cells keep going.

**Shader packs (Oculus/Iris).** Checked against Oculus 1.20.1's source.
- Will show: Oculus's `rainStrength` uniform is `level.getRainLevel(tickDelta)`, which Camafy answers for the camera, so local rain gives wet surfaces and puddles. Oculus switches to its weather phase inside `renderSnowAndRain`, right after the dimension's own weather renderer, and ends it at the method's return. Camafy draws the per-position rain and snow, and every `renderPrecipitation`, inside that phase without cancelling anything, so packs draw them with their `gbuffers_weather` program, like vanilla rain.
- Won't show: `renderPostEffect` is skipped while a pack is on.
- May or may not show: fog distance and the sky, fog and cloud colours reach a pack only through vanilla's uniforms, and many packs draw their own sky and fog.

**Next to other mods.**
- **Space Events:** its sky events fade with the rain level at the camera, so they fade under a local storm and show next to it. Its server-side conditions (`raining`, `not_raining`) and its eclipses' weather clearing act on the background only: an eclipse clears global rain but not cells.
- **Backported Clouds:** reads `ClientLevel.getCloudColor`, so its clouds darken with the local sky darkening and take `cloudColor` tints.
- **Serene Seasons and other biome-precipitation changes:** apply outside cells and under `BIOME` cells, but not inside cells that force what falls.
- **Mods that ask the server `level.isRaining()` with nothing being ticked:** they get the background. Point them at `Weathers.at`.

A dev-only example (two local weathers side by side, `dev_sandstorm` and `dev_storm`) and the gametests live in `src/weatherTest`, which is compiled in only with `-PweatherTests` (publishing is refused while the flag is on): `gradlew runGameTestServer -PweatherTests`, or `gradlew runClient -PweatherTests` and then `/weather dev_storm`.

## New in 0.1.9

Local weather (see **Custom weather**): the `weather` and `client.weather` packages, the `camafy:weather` network channel (optional on both sides, so vanilla clients and servers without Camafy still connect), `CamafyChannel.createOptional`, and the `/weather` additions. Common mixins make vanilla's weather getters local (`mixin/weather`: `Level`, `ServerLevel`, `NaturalSpawner`), and client mixins do the same for the sky, fog, light, clouds and rain rendering. With no weather type registered and no cell started, nothing changes: every hook returns vanilla's value after a null check. A mod that uses the weather API needs `camafy_version_range=[0.1.9,0.2)`.

## New in 0.1.7

Zero and low gravity: VS Genesis's space, Ad Astra's orbits and planets, Gravity Unbound's zero-strength fields.

- **`Gravity.strength(entity)` is the real gravity now**, not only the gravity mod's. It multiplies Gravity Unbound's strength by the entity's `forge:entity_gravity` attribute next to its default 0.08 (Gravity Unbound's own modifier left out, so nothing counts twice, and vanilla's slow falling too, which brakes a fall rather than lightening anything), reads 0 for an entity flagged no-gravity (VS Genesis flags every entity in `genesis:great_unknown` and `genesis:subspace`), and applies Ad Astra's planet gravity the way Ad Astra does: it lifts by `1 - fraction` of vanilla gravity and floats living entities outright at 5% of Earth's or less (every orbit is 0). Inside a Gravity Unbound field the field's strength alone counts, as in game. Exactly 1.0 under vanilla gravity; never negative. The old provider-only value is `Gravity.providerStrength`.
- **New:** `Gravity.acceleration(entity)` (world vector, blocks/tick², `(0, -0.08, 0)` normally, zero in space), `Gravity.accelerationMps2(entity)` (world vector on the weight scale, 1 g = `Units.STANDARD_GRAVITY` 9.81 m/s²), `Gravity.isWeightless(entity)`, `Gravity.isNormal(entity)` (default frame *and* strength 1: `isDefault` is about direction only, so a zero-g dimension has a default frame), `Gravity.ambientStrength(entity)` (the surroundings' gravity, ignoring the entity's own flag and attribute: for ropes tied to it, items it drops, and mobs vanilla flags no-gravity while they fly) and `Gravity.ambientStrength(level, pos)` for things with no entity (a rope span, a knot). `Gravity.preMoveLift(entity)` is the upward speed Ad Astra adds at the start of a living entity's move on a planet (instead of weakening its pull): a mod that writes an entity's whole velocity and applies gravity from `strength` itself (a grapple swing, a wall cling) subtracts it, or the Moon's gravity counts twice.
- **`GravitySources`** exposes each source on its own (`attributeRatio`, `isGenesisSpace`, `adAstraFraction`), with notes on how each mod makes gravity. Ad Astra and Genesis are read reflectively, never required, and switch themselves off on the first failure.
- **Ships:** `ShipRef.gravity()` is the gravity actually acting on a ship (VMod's per-ship vector, else the dimension's), `Ships.shipGravity(level)` a dimension's including VLib's correction, and `Ships.dimensionGravity(level)` now reads zero in VS Genesis's space (Genesis zeroes it on VS's physics world, not in VS's table). All in m/s²; mass × gravity is the weight. Moved from Gravity Unbound's `ShipGravity`.
- **`GravityProvider`** has three new default methods: `ownsGravity(entity)`, `strengthModifierId()` and `ambientStrength(level, pos)`. Gravity Unbound implements them.
- A mod that calls the new methods needs `camafy_version_range=[0.1.7,0.2)`.

## New in 0.1.6

Resized entities (Pehkui, which Genesis bundles, or any other size mod):

- **Weight follows size.** An `entityWeights` weight (player 75 kg, pig 150, cow 650, ...) is scaled by the entity's volume next to its type's normal volume, as calves already were. A player shrunk to 1/16 weighs 18 g, one grown to 2 weighs 600 kg. Density-based weights (slimes and anything unlisted) always followed the hitbox. Pehkui scales `getDimensions`, so no Pehkui API is involved. The factor is clamped by the new `minSizeFactor` (1.0E-6) and `maxSizeFactor` (1.0E6), and `maxEntityWeightKg` still caps the result. `scaleOverridesBySize=false` turns it off. A cached weight is recomputed as soon as the entity's box changes size.
- **`compat.scale.EntityScale`.** Pehkui multiplies every self-driven move by its motion scale, so a velocity written into `deltaMovement` moves a 1/16 mob 1/16 as far. `EntityScale.motion` reads that scale (through Pehkui's `ScaleUtils.getMotionScale`, failing soft), and `velocityFor` / `realVelocity` convert between real blocks per tick and `deltaMovement`. `widthFactor` / `heightFactor` give the standing-pose size next to normal. Unleashed Lead uses it for its lead pull. `Impulses.add` still adds its change unconverted, as do the other mods that set velocities (Full Stop, Better Toss, Grapple Unbound); each can adopt `velocityFor` when next worked on.
- A mod that calls `EntityScale` needs `camafy_version_range=[0.1.6,0.2)`.

## New in 0.1.5

`physics.Impulses`: velocity changes for entities whose motion another mod scripts. An Automobility kart rewrites its own velocity every tick, so a `setDeltaMovement` from Full Stop (a ship launching it) vanished a tick later. The scripting mod registers a handler (MKW Mobility feeds the kart's own speed fields); everyone else calls `Impulses.add(entity, worldDelta)`, which falls back to adding to `deltaMovement` (in world axes) when no handler takes the entity. A mod that calls it needs `camafy_version_range=[0.1.5,0.2)`.

## New in 0.1.4

- The ship-seat portrait fix works whatever else hooks entity rendering (see above).
- Carried items weigh far less. A block item now weighs one litre of its placed block (`itemBlockMassMultiplier` 0.001, was 1.0: an oak log item 0.8 kg instead of 800 kg), the ingot and gem overrides match (nine iron ingots weigh one iron block item), and `maxInventoryWeightKg` is 2000 (was 20000). New `carriedWeightFraction` (default 1.0) scales how much of what an entity carries counts toward its weight.
- `camafy-weight.toml` has a `configVersion`. A file from an older Camafy has the settings still on a retuned default moved to the new one when the game starts; values anyone changed are kept.

## New in 0.1.3

`Gravity.isAnchored` / `GravityProvider.isAnchored` (default false), `client.render.GuiEntityRender`, `ShipEntities.drawnWithShipTransform`, and the ship-seat portrait fix. A mod that calls the new methods needs `camafy_version_range=[0.1.3,0.2)`.

## Cross-mod rules

- **Camera angles:** handlers that *set* yaw/pitch/roll outright run at `HIGH` or above; handlers that *add* to them (shakes, bounces) run at `NORMAL` or below. Camafy's `CameraShake` runs at `LOW`.
- **XP-bar slot:** claim `XpBarSlot` rather than cancelling vanilla overlays.
- **Physics:** before scripting an entity's motion, claim the aspects you take over (`PhysicsOwnership`). Before acting on an entity, respect other mods' claims.
- **Damage rules:** test damage tags (`#minecraft:is_fall`, `#camafy:is_impact`, …), never exact vanilla damage types. Full Stop replaces vanilla fall damage.
- **Blocks and players outside normal events:** ask `MatchPolicies.mayAlter` / `canHarm` first.

## Building

```
./gradlew build                 # compile, checkIsolation, reobf jar
./gradlew publishToMavenLocal   # make it available to the mods
./gradlew runClient             # dev client, with Valkyrien Skies loaded
```
The Gradle daemon's JDK is pinned to 17 in `~/.gradle/gradle.properties`.
