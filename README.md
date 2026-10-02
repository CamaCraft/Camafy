# Camafy

The shared library behind Cama's mods (Forge 1.20.1). It adds no blocks, items or other content, and its one network channel carries local weather. It only holds the code every mod used to carry its own copy of. A bug fixed here is fixed in every mod that uses it.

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
   camafy_version=0.1.15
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
- Nothing under `util/`, `weather/`, `charge/` or `liquid/` may reference client classes, because they run on dedicated servers (the weather's client half is `client/weather`, the charge mechanic's is `client/charge`; the liquid API has no client half).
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
| `compat.vs` | Valkyrien Skies utilities: ships, ship handles, entities riding ships, one shared force queue, `ShipCollisions` (ship-vs-terrain and ship-vs-ship contacts, delivered on the server thread, on every VS physics backend: see below) and `ShipJoints` (glue: a ship held to the ground or to another ship until pulled apart, see 0.1.10). See the javadoc. | VS compat in 9 mods |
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
| `charge` | The hold-to-charge mechanic, both sides: `HoldStrain` (how unsteady a held charge has become: steady at first, shakier the longer it is held) and `AimScatter` (the random aim error of a release). See 0.1.13. | Better Toss's spread |
| `client.charge` | Its client half: `HandTremor` (the first-person tremble of a hand that has held a charge too long) and `ChargeBar` (the sweeping charge bar, drawn from a mod's `XpBarSlot` claim). | Better Toss's and Nice Catch's hand shakes and bar sweeps |
| `minigame` | The contract between minigame mods (MKW's race) and a host (Game Start), and `MatchPolicies`: the host's rules (in a match? may X harm Y? may this block change?) for mods that act outside normal damage and break events. | MKW ↔ Game Start reflective bridge |
| `liquid` | The liquid API (0.1.17): `LiquidProperties` describes a liquid the same way for every liquid (flow, density, viscosity, temperature, light, evaporation, fire, fog, breathability, fumes, contact and entity effects, block and item rules, gravity response, containers); `Liquids` binds descriptions to fluids (vanilla water and lava included) and answers `at(level, pos)`, `density`, `viscosity`, `temperature` for any fluid; `LiquidReactions` is the table of what two touching liquids do (a block, a liquid, an explosion, a gas cloud, a handler); `LiquidGravity.downAt` is the way liquids fall under a gravity mod. Flow Fun! registers; anything may read. | Flow Fun!'s own registry |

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

## New in 0.1.20

- **A ship's shadow is one vanilla blob again** (`client.render.ShipShadows`). 0.1.19 shaded every block of the hull on its own, so a flat deck came out as a grid of soft squares. Now each ship casts one blob drawn exactly like an entity's (vanilla's round `shadow.png` laid on the top of each full, lit ground block it covers, half strength at most, fading with height and camera distance), stretched into the ellipse of the hull's footprint: centred on the centroid of its shadow-casting blocks where the ship is drawn this frame, its axes and radii from those blocks' second moments projected straight down (each block counted as the solid cube it is, so a rolling block's round shadow never changes), so it sits directly under the ship however it is turned. Parts separated by a wide gap of air (several blocks, nothing joining them) get a blob each. Kept from 0.1.19: only blocks that cast a shadow count (light blocks, barriers, glass, panes, iron bars and `#camafy:ship_shadow_see_through` don't), a hull resting on or sunk a little into the ground still shades it, nothing shows until the ship's chunks are meshed, the block list is rebuilt only when blocks change, and entity shadows on a ship's side. It also fixes the offset you could see between a ship and its shadow: the hull's cells were kept as floats, and at the shipyard's coordinates (around 28 million) a float can't hold a half block, so they were rounded to multiples of 2 and the shadow sat up to a block off. Debug: `ShipShadows.lastBlobs(shipId)`.
- **Liquids that act solid at speed** (`liquid`): `LiquidProperties.solidAboveMps()` (builder `solidAboveMps(double)`, 0 = never) and `Liquids.actsSolid(FluidState, double speedIntoMps)`. A shear-thickening liquid (Flow Fun's oobleck) stops a body moving into it that fast at its surface like a block; a mod that judges impacts (Full Stop) treats such a hit as one on a block. A mod that uses it needs `camafy_version_range=[0.1.20,0.2)`.
- **Redstone across ship boundaries** (`compat.vs.ShipRedstone`, config `valkyrienSkies.redstoneBridge`, on by default). For redstone, a block on a VS ship counts as if it stood in the world cell its centre is in now, and a world block shows in the ship cell its centre is in. A raft carrying a redstone block lights the world's lamps, fires pistons and opens doors as it passes, and turns them off as it leaves. A lamp or piston on a ship turns on beside a world redstone block or lever, and two ships power each other the same way. Turned and tilted ships work too, with directions taken from the cell offsets. `valkyrienSkies.redstoneBridgeHysteresis` (0.2 blocks) stops a ship resting on a cell boundary from flickering. Only open cells pass a signal: ship air, or world air, water, grass, snow or fire. Server side, at most 2048 followed blocks per ship, and one hop: dust lines don't join across the boundary, though a dust dot powers and is powered across it. No API to call: mods get it through vanilla's signal methods, which `Level` now overrides (`mixin.redstone.LevelShipRedstoneMixin`). A mod that hooks `SignalGetter`'s default signal methods should hook those overrides on `Level` too.

## New in 0.1.19

- **Pistons no longer fling Valkyrien Skies ships** (`compat.vs.impl.MovingPistonPhysics`, `valkyrienSkies.movingPistonsPassThrough` in camafy-common.toml, default on, read at the next game start). A piston's head and the blocks it moves are `minecraft:moving_piston` blocks for the two ticks of their stroke, whose shape lives in their block entity; VS 2.4.11 builds every block state's physics shape once, from the state alone, found none, and used a full solid cube: the moment a piston started to extend, a whole block appeared inside the ship it pushed (or the wall a ship's own piston pushed against), and VS flung the two apart at once, in any direction, with spin. Camafy registers every moving-piston state through VS's own `registerBlockStateEvent` (its public API, no mixin) as an empty liquid (no density, no drag): for their two ticks moving pistons have no physics shape, and the head and the pushed blocks get their real shapes back when the stroke ends. FullStop moves the ships pistons push, in step with the head.
- **Which ships are held together** (`compat.vs.Ships.connected(level, ship)`, `Ships.joined(level, a, b)`, `ShipRef.connectedShips()` / `joinedTo(other)`): the ships Valkyrien Skies' joints connect, directly or down a chain - a Clockwork phys bearing's rotor and the ship it turns in, VMod's welds and ropes, Camafy's own `ShipJoints` - read from VS's own joint graph (`GameToPhysicsAdapter.getAllConnectedShips`), server side, cached per tick. Ships held together are one machine: FullStop leaves such pairs out of its crash rules, and the contact governor (`ContactProximity`) no longer counts a joined ship as a contact (a bearing's motor turning its rotor is no collision handing it energy). Needs `[0.1.19,0.2)`.
- **Valkyrien Skies 2.4.11 no longer leaves a ship's old chunks unwritable** (`mixin.vs.ClearedChunkHeightmapsMixin`, applied by the new `CamafyMixinPlugin` only with VS 2.4.11, with a warning for any other build). When a ship changes dimension (VS Genesis's space, a portal), VS copies its shipyard chunks across and empties the old ones with its own `clearChunk()`, heightmaps included, never priming them again; the chunks stay loaded until they unload, and every `setBlock` into one threw a NullPointerException in `LevelChunk.setBlockState` (Lively Lighting, lighting a ship that had just changed dimension, crashed the owner's server twice on 2026-10-01). Camafy primes the four heightmaps a full chunk keeps at the end of `clearChunk`. Gametest `ClearedChunkGameTests` (with `-PweatherTests`).
- **The contact governor credits every force, whoever applies it, and corrects without overshooting** (`compat.vs.impl.ContactGovernor`, `ForceLedger`, `mixin.vs.PhysShipForceLedgerMixin`, VS 2.4.11 only). It used to credit only forces applied through Camafy, so it fought VMod's physgun, which pushes ships with VS's own force calls: a ship held in a lava pool was thrown out at 300 m/s, and one forced down into the pool ran away to millions of m/s (the owner's report of 2026-10-01; harness `ship_lava_physgun`). Now every force queued on a physics ship in a step (any mod's, VS's own drag and lift) is read where VS drains its queues and credited; only what VS's engine adds natively (contacts, joints, buoyancy, fluid drag) is judged. A correction makes the ship's next step end exactly at the allowed motion: everything queued for that step is replaced by the one force that gets there, and VS's fluid drag sits that step out (a correcting force on top of VS's drag, worked out from the motion being taken back, overshot: a raft kicked to 1000 m/s and taken back ended up going 138 m/s the other way; now it ends at 10.0). And a step in a fluid that reversed the motion and came out faster is VS's explicit fluid drag diverging (in lava it does from a few tens of m/s): it is replaced by the stable answer, the motion over 1 + R. A step whose position jump comes with a jump in speed is judged, not taken for a teleport. Free flight is still never judged. `-Dcamafy.debug.governor=true` logs every judged step after a correction.

- **Ship shadows are shaped by the hull's blocks** (`client.render.ShipShadows`). A ship's shadow used to be one blob the size of its box, laid on the ground under the box's lowest corner, so light blocks or barriers around a ship made it huge, glass cast it, a hull touching the ground with one end (or a rolling block's corner dipping into the ground) blanked it entirely, it never faded as the camera moved away, and it showed before the ship had loaded. Now each ship keeps the cells of its hull that cast a shadow (`ShipShadows.castsShadow`: not air or invisible blocks such as light blocks and barriers, not glass, panes or bars except tinted glass, not the new block tag `#camafy:ship_shadow_see_through`), rebuilt only when its blocks change (a client mixin on `ClientLevel.sendBlockUpdated`, `ClientLevelShipShadowMixin`) or a chunk of it arrives. Every frame the cells are put where the ship is drawn, each shades a soft disc, the discs merge into one coverage grid (the darkest wins: no stacking) and every block column under the hull finds its own ground under its own part of the hull (a hull may sink up to a block into the ground and still shade around it), fading with that part's height and with the camera's distance (vanilla's 16 blocks, plus 4 per block of the shadow's radius). A ship shows no shadow until all of its chunks have arrived, then fades in. Drawn nearest first within 40,000 quads a frame; ground cached a second per column. `ShipShadows.lastQuads/lastColumns/lastPeak(shipId)` and `lastEntityQuadsOnShips()` report the last frame (for the pack harness).
- **An entity's shadow lies on whichever face of a ship it stands on** (`BlobShadow.render` with a `ShipShadowContext`): world down is turned into ship space and snapped to the nearest ship axis, and the blob is laid on the faces of the blocks toward the entity along that axis, so a mob on a ship lying on its side, or upside down, has a shadow. Gravity Unbound's and Physgun Unbound's shadows on ships go through the same code.

## New in 0.1.18

- **`ShipRef.physicalMass()`**: the mass Valkyrien Skies' physics actually moves, `mass()` times the cube of the ship's scale. VS keeps a scaled ship's mass and inertia as its blocks' at full size, but its physics body is the scaled one: a ship at 0.25 answers to a push as a body of 1/64 the mass (measured: an impulse sized by `mass()` for 2.57 m/s moved a one-block ship at 0.25 by 166 m/s). Any mod that sizes an impulse or a force by a ship's mass should use this; `mass()` is unchanged. Full Stop's launches of scaled ships were this.
- **The physics side already reports the scaled body.** Corrected after measuring VS's physics engine directly: on the physics thread (`PhysShip`, Camafy's `PhysBody`) VS 2.4.11 reports a scaled ship's *scaled* mass and inertia (a one-block oak ship at 0.25: 7.8125 kg and 0.157 kg m², the values its engine holds), while the server side (`ShipRef.mass()`, VS's inertia data) keeps the blocks' at full size. So `ShipRef.physicalMass()` is right for server-side sums, and `PhysBody.mass()`, `inertiaAbout` and `angularMomentum` are already physical: an earlier 0.1.18 change that multiplied the angular momentum by the scale to the fifth again is reverted (it made spin damping 1024 times too weak at 0.25), and so is the same factor in Full Stop's inertia sums. Nothing changes at scale 1.
- **Scaled ships no longer launch themselves (VS 2.4.11 bugs, `compat.vs.impl.ScaledShipPhysics`).** Measured with VS alone (no other mod applying forces): VS's air drag adds up each exposed face's drag at full size and applies it at full-size lever arms, so on a scaled body (1/64 the mass and 1/1024 the inertia at 0.25) it overshoots every step once the ship moves or spins fast enough: a quarter-scale block given 3 rad/s of spin in free flight span up to 80 rad/s in half a second, and one rolling on slime (whose high friction keeps it spinning) left the world at 80,000 m/s. That is the launch the owner saw. Below scale 1 Camafy switches VS's linear drag off for the ship and applies the drag of the scaled hull instead (the drag equation over its shipyard box's projected area times the scale squared, at the centre of mass, never more than half the speed in one step). And VS turns a force at a point (`applyWorldForce`, `applyWorldForceToModelPos`) into a lever arm in shipyard units, so a push at the edge of a quarter-scale ship turned it four times too hard: Camafy's own forces at a point (`ShipForces`, `PhysBody.applyForceAt*`) now act at the scaled lever arm. Measured after: off-centre push 0.795 rad/s (was 3.17, right is 0.80), free-flight spin kept exactly, the slime drop settles. Config `valkyrienSkies.scaledShipFixes` (camafy-common.toml, default true); only on VS 2.4.11, other builds are left alone with a warning.
- **Contact governor (`compat.vs.impl.ContactGovernor`).** The safety net: a physics step in which a ship touched something may not leave it with more energy than it had, beyond a margin. Contacts are VS collision events where the backend fires them and, since the default Krunch classic backend fires none, ships whose world box is within half a metre of another ship or of the terrain surface (`ContactProximity`, every server tick). Everything mods apply through Camafy in that step (continuous forces, impulses, physics hooks) is deliberate work and is credited exactly; what is judged is energy from anywhere else: the VS contact solver and joints, forces other mods apply to VS directly. After a contact step the ship may be at most `valkyrienSkies.contactGovernorMarginMps` (10 m/s) faster than the credited motion, and its kinetic energy may grow by at most what that margin is worth in speed plus the same margin at its rim in spin; when another ship could have reached it, the energy of that ship joins the budget. Anything over is taken back at the next step and logged once a second per ship. Free flight is never judged: a ship pushed to 5,000 m/s in free flight was untouched. Known limit: VS applies its own air drag from the speed a step starts with, so the step a correction lands in also gets the drag of the speed being taken back; from 1,000 m/s that overshoots by over 100 m/s. `valkyrienSkies.contactGovernor` turns it off.
- **`ShipCollision.Contact.approachBeforeMps()`** (and `metMps()`, the faster of the two speeds): how fast the two bodies met at a contact, from each one's motion at the start of the physics step VS reported it in (or the step before). VS measures `approachMps` after its solver has acted, so a hard crash often reads as two bodies already parting, and on a busy server the game's frames can miss the approach altogether (an obsidian ship rammed into a raft at 20 m/s was reported at -6 m/s, and the frames Full Stop saw had it still at rest: nothing broke). While anyone listens to ship collisions, Camafy records every ship's motion at the start of each physics step for this; NaN from the fallback detection. Full Stop judges a crash that begins by the faster of the two.
- **`liquid.LiquidFire`**: a liquid that burns on its own surface ("firelogged"). A liquid mod's block implements `LiquidFire.BurnableLiquidBlock` and answers from its state; anyone asks `LiquidFire.isBurning(state)`. Flow Fun!'s flammable liquids carry a `burning` block property and draw fire-in-liquid frames while it is set.

- **Valkyrien Skies ships cast a shadow** (`client.render.ShipShadows`): after the entities of each frame, a blob the size of each loaded ship's footprint (its block bounds turned by the pose it is drawn in) is laid on the first solid ground under it, fading with its height over a distance that grows with its size (a raft's shadow is gone a few blocks up, a large airship's is still faint twenty up) and shrinking with its scale, in vanilla's shadow texture and render type. Sampling is capped per ship and per frame. Client config `render.shipShadows` and `shipShadowStrength`; vanilla's entity-shadows option turns them off too.
- **Entities on ships cast their shadow on the deck.** Vanilla samples the world under an entity, and a deck lives in the shipyard, so a mob on a ship cast nothing. Camafy's `client.EntityShadowOnShipMixin` wraps the dispatcher's shadow call (MixinExtras, now nested in the release jar): an entity standing on a loaded ship (`ShipShadows.under`) gets its blob laid out and sampled in ship space and drawn where the ship's blocks are drawn (`BlobShadow.render(..., Blob, ShipShadowContext)`, `BlobShadow.renderType()`). Entities VS draws with the ship's own transform (seated on a helm or seat) are left to vanilla. A mod that draws a shadow of its own through `BlobShadow` (Gravity Unbound, Physgun Unbound) passes the same context to land it on the deck. Config `render.entityShadowsOnShips`.
- Camafy's release jar is now the `-all` jar with MixinExtras nested (the plain jar is still what `publishToMavenLocal` publishes for consumers to compile against).

## New in 0.1.17

- **The liquid API** (`liquid`, dist-neutral). `LiquidProperties` (a builder, every value starting at water's) describes a liquid: flow speed relative to water and the spread distance (the game's eight levels allow 7, 3, 2 or 1 blocks; `dropOff()` picks), infinite source, density kg/m3, viscosity, temperature K, light, evaporation (trigger and chance per random tick), fire (flammable or explosive, flash fire across a pool), conductivity, fog, breathability, fumes, contact effects and damage, entity rules (bonus damage, healing, immunity by type or `#tag`), block rules (`#tag` or id becomes a block, or dissolves, by chance, optionally on contact), item rules (transform, destroy, clean, float), gravity response and the anti-gravity flag, the container item tag. `Liquids` is the registry: `register`, `bind(fluid, properties)`, `of(Fluid | FluidState)`, `at(level, pos)`, `all()`, and `density`/`viscosity`/`temperature` for any fluid (Forge's `FluidType` answers for fluids nobody described). Vanilla water and lava are registered and bound. `LiquidReactions`: `Reaction.of(Matcher a, Matcher b, Target, Outcome)`, where a matcher is a liquid id or a fluid tag, the target says whose block changes, and the outcome is a block (optionally chosen from the target's own state), a fluid, an explosion, a gas cloud of effects, or a `Handler`; `tryReact(level, pos)` from a fluid block's placement and neighbour hooks; id-only reactions win over tag ones. `LiquidGravity.downAt(level, pos[, liquid])` and `sidesOf(down)`.
- **`GravityProvider.directionAt(level, pos)`** (default DOWN) and **`Gravity.cardinalDownAt(level, pos)`**: which way gravity pulls at a position with no entity, for liquids and falling things. Gravity Unbound implements it for its fields.
- **`GravityProvider.strengthAt(level, pos)`** (default: the ambient strength) and **`Gravity.strengthAt(level, pos)`**: how hard gravity pulls at a position with no entity, as a multiple of vanilla's: the covering field's own pull where there is one (Gravity Unbound: a plating side's `gravityAccel`), else the ambient strength (the dimension's, Ad Astra's planets, zero in VS Genesis's space). `LiquidGravity.strengthAt` and `pullAt(level, pos, liquid)` (the strength times the liquid's gravity response) are what Flow Fun! scales a liquid's fall by.
- A mod that uses the new classes needs `camafy_version_range=[0.1.17,0.2)`. Nothing was removed.

## New in 0.1.16

- **Cells grow and shrink smoothly** (`weather`): `ServerWeatherCell.setRadiusRate(blocksPerTick)` and `WeatherCell.radiusRate()` / `radius(partialTick)`. Both sides step the radius every tick, so a cell born small and growing to its full size over minutes needs no resend until its rate changes, and a client draws the growth without a jump (a correction under 4 blocks slides in over a tick). The radius travels with the cell: the `camafy:weather` channel is protocol "2" (a Camafy 0.1.15 client sees a 0.1.16 server's weather as vanilla weather, and the other way round, as any client without the channel does).
- **A cell whose drift another mod owns**: `CellSpec.lockedDrift()` / `ServerWeatherCell.setDriftLocked(true)`. Camafy never re-aims it along the wind, so a mod that moves several cells as one (More Weathers' storm systems: a thunderstorm with its rain and its sun showers round it) sets their velocities itself and they stay together. Saved with the cell.
- **The weather loops never add up louder than a budget** (`client.weather`): one loop per type as before, and when the loops around the listener would exceed `audio.weatherLoopBudget` (`config/camafy-client.toml`, 1.25 loops at full volume) every one is scaled down by the same share, so a storm inside its rain with hail inside that is no louder than one storm. `weather.AmbientMix.budgetScale` is the rule.

- **A passenger is carried with its vehicle** (`compat.vs.ShipEntities`): asked about an entity riding something, `isCarried`, `carryPerTick`, `carryMps`, `ticksSinceShip` and `standingOn` answer for the vehicle it ultimately rides. VS never drags a passenger (its vehicle seats it), so a player in a car on a ship's deck had no carry of its own: its whole motion read as its own to anything measuring it (Full Stop judged a seated player on a fast deck as striking things at the deck's speed, and a rider getting out as thrown by it). `keepRiding`, `releaseRiding` and `letGo` still act on the entity given.
- **`client.render.BlobShadow`**: vanilla's blob shadow drawn as an ellipse, for an entity whose model a mod turns in the world (Physgun Unbound's rotate drag, Gravity Unbound's gravity frames: both draw their shadows with it). A port of `EntityRenderDispatcher.renderShadow` with the blob centred where the caller says, its long axis along the way the model lies, and the fade taken from the model's lowest point; `Blob.vanilla` is the circle at the feet, `turnedAboutCentre(entity, partialTick, modelUp, radius)` the blob for a model turned about the middle of its box. Call `render` in place of vanilla's shadow from a hook on the dispatcher's `render`.
- **`weather.Influences`: atmospheric influences.** What one mod does to the air that another mod's weather answers to, without either knowing the other. A source is published under an owner and a kind (`CONTAMINATION`, `DUST`, `HEAT`, `COOLING`, `IONIZATION`, or any id) at a place with a radius (`publish`) or everywhere in the dimension (`publishEverywhere`), with a strength that fades linearly to nothing over its lifetime, or holds until `retract`; publishing again under the same owner and kind replaces the earlier source. `Influences.at(level, kind, x, z)` sums every source there (1 is "as much as a big event makes"; a sun shower of sources adds up), `peak`, `any`, `sources`. Saved with the dimension (`data/camafy_influences.dat`), sent whole to the dimension's players when they change (`InfluenceSyncPacket` on the weather channel) and to a player who arrives, so both sides can ask. Space Events publishes a meteor's sulphur and dust, a flare's heat, an eclipse's chill; More Weathers starts acid rain only where there is contamination (a meteor within the last day, or industry), and dust, heat and cooling change what starts and how hard. `/weather influence <kind> <strength> <duration> [<pos> <radius> | everywhere]`, `/weather influence here|list|clear` for trying it.
- **`WeatherType.Builder.skyCover(cover)`** and **`Weathers.skyCoverAt(level, x, y, z, partialTick)`**: how much a weather hides the sky's bodies beyond its darkening (fog, smog, dust, a white-out hide the sun without darkening the sky the way a storm does). Space Events' storm cover takes the larger of it and `skyDarkeningAt`, so auroras, meteors, comets and the sun go behind More Weathers' fog, smog, sandstorms, blizzards and ash fall.
- A mod that uses the new classes needs `camafy_version_range=[0.1.16,0.2)`. Nothing was removed.

## New in 0.1.15

- **`client.sound.AudioEffects` is the one arbiter of OpenAL low-pass filters** for every mod. Besides a request on all sound (`setLowPass`, unchanged), a mod can now ask for a low-pass on one playing sound: `setChannelLowPass(channel, owner, gain, gainHf)` from its `PlaySoundSourceEvent` listener (More Weathers' distant thunder), `clearChannel`, and `isLive(channel)`. A source gets the product of every request on it, so Full Stop's muffle of everything and More Weathers' muffle of a thunder combine instead of taking turns. Gains ease toward their target over a few ticks; a starting sound takes its value at once. `isStandingDown()`: another mod's muffle owns this dimension.
  - **Why the clicks:** VS Genesis 0.7.3 resets every playing source's direct filter every sound-engine tick (to none outside its space, its own filter inside), so anything Camafy or More Weathers wrote at another moment was undone for part of each tick, heard as clicks and bursts of unmuffled sound. Camafy now writes each muffled source again from the engine's own tick, right after Genesis's reset (`client.SoundEngineTickMixin`, the one mixin here), and stands down where another mod muffles wholesale: `config/camafy-client.toml`, `audio.foreignMuffledDimensions`, default `genesis:great_unknown` (Genesis muffles its space; Full Stop's drowning muffle used to fight it there).
- **`Weathers.skyDarkeningAt(level, x, y, z, partialTick)`**: how much the sky darkens at a position, in vanilla's units (0 none, 1 like rain, 2 a thunderstorm on top): the local weather's sky darkening blended over vanilla's own rain and thunder, what vanilla's sun, moon, stars, sky, fog and light go by under Camafy. For a mod that draws its own sky bodies (Space Events fades VS Genesis's star and planets by it).
- A mod that uses the new calls needs `camafy_version_range=[0.1.15,0.2)`. Nothing was removed; `AudioEffects.isFiltering()` still answers for requests on all sound.

- **`ShipRef.slug()` and `ShipRef.customName()`** (`compat.vs`): a ship's name as VS keeps it, and the name someone gave it with `/vs rename` - null while it still has the random nouns VS made up for it (`Ships.isGeneratedName`, checked against VS's own noun list). Full Stop's death messages name a renamed ship ("was hit by Large Wooden Door") and keep "was hit by a ship" for a `delivery-doe-leg`.

## New in 0.1.14

- **What a resized entity carries is resized with it** (`weight`). With `scaleOverridesBySize` on (the default), the carried share of an entity's weight is scaled by its size factor, as its body already was: a player shrunk to 1/16 with Pehkui (everything in VS Genesis's space is) carries 1/4096 of the weight of what it holds. Before, a 1/16 player with a full inventory weighed its whole load up to `maxInventoryWeightKg` (two tonnes), and landing on a light ship, or standing on its plating, hit it like a car. No API change; mods don't need to be rebuilt.

## New in 0.1.13

**The hold-to-charge mechanic Better Toss and Nice Catch share** (`charge`, both sides, and `client.charge`). Hold to charge a throw or a cast and a bar sweeps up and down; release on it. Held too long, the charge gets shaky, like a spear held out too long in newer Minecraft: the hand is steady at first, then trembles more and more, and the release lands further off the aim.

- **`HoldStrain(steadyTicks, shakyTicks)`**: how unsteady a hold has become. 0 up to `steadyTicks`, a smoothstep up to 1 at `shakyTicks`, then 1 (`at(holdTicks)`, or `HoldStrain.at(holdTicks, steady, shaky)` for values read from a config each time). `HoldStrain.DEFAULT` is 40 and 100 ticks: steady for 2 s, fully shaky at 5 s, so the first sweep of a 30-tick bar is clean and the second (4.5 s in) is shaky. Pure arithmetic, safe on a dedicated server.
- **`AimScatter.scatter(direction, random, degrees)`** and `scatterVelocity`: the random aim error of a release, a triangular distribution in yaw and in pitch (yaw drawn first), pitch kept within ±89.9°. Better Toss's own spread moved here unchanged (within 0.01° of its float version, same random draws).
- **`client.charge.HandTremor`**: the first-person tremble for an *amount* (strain × the player's strength setting): a slow drift that a faster shake grows into, about 0.007 blocks and 1.8° about the hand at amount 1, roughly twice the vanilla bow's full-draw shake. `apply(pose, amount, t, arm)` from a `RenderHandEvent` after the mod's own pose, or `offset(...)` for an `Offset` with `applyTo`, `undo` (for a mod that undoes its main-hand transforms before the off hand draws, as vanilla renders both on one pose stack) and `applyAtHand` (for a pose already at the hand). `wave(t, channel, amount)` is the same signal for a third-person arm.
- **`client.charge.ChargeBar`**: the charge bar, one look for both mods. `oscillate(ticks, sweepTicks)` (up, then back down) or `ramp`, and `draw(graphics, x, y, value, [reach,] color)`: the XP bar's frame and bevelled fill, with the part past `reach` shaded (Better Toss's heavy stacks). Call it from the mod's own `XpBarSlot` claim. `tremble(t, strain)` is an optional pixel of shiver. Pixel-identical to the bars the two mods drew before.
- **Using it:** time the hold (on the server where it can be, as Better Toss does; Nice Catch has the client report it with the cast), turn it into a strain with `HoldStrain`, scatter the release with `AimScatter`, and tremble the hand with `HandTremor` on the same strain, so what the player sees shaking is what lands off target. Each mod keeps its own timing and strength in its config.
- A mod that uses the new classes needs `camafy_version_range=[0.1.13,0.2)`. Nothing was removed. The build's isolation check now covers `charge/` too.

**Ships:**

- **`ShipRef.contacts(worldBox, worldToShip)`** and **`touchesBlock(worldBox, worldToShip)`**: the hull tests with the ship posed by an explicit world-to-ship matrix (one of `worldToShip(pose)`'s, or one in between two poses) instead of this tick's. Just as exact as the plain ones: the world box goes into ship space as an oriented box, never widened to the bounds of it turned. Full Stop sweeps a player against a rotor as the rotor turned from last tick's pose to this one's with them; widening the box to axis-aligned bounds at each step made a near miss by a fifth of a block a hit.
- **Chunk reads never wait.** Everything Camafy reads from the world for a ship or a weather scan (`LoadedBlocks`, `ShipRef.forEachBlock`, the weather's exposure and spawn checks) now takes a chunk only if it is already loaded (`getChunkNow`). On the server `getChunk(x, z, false)` waits for a chunk that is still being loaded, and near ships, whose shipyard chunks VS loads and unloads as players come and go, those waits showed up as stalls in the owner's spark profiles.

## New in 0.1.12

- **`ShipEntities.letGo(entity)`** / **`letGo(entity, shipId, keepMomentum)`**: Valkyrien Skies stops carrying an entity with its ship now, instead of for up to 25 ticks after it last stood on the deck (the window in which VS swings a jumper round a spinning rotor, and curves anything a rotor knocked away). With `keepMomentum` VS then hands the entity, as velocity, the motion the deck gave it last tick, so it leaves with the deck's momentum; without it that motion is dropped (for a body whose new velocity was just set by whatever struck it). Call it on the side that simulates the entity (a player's own client). Landing on a deck registers it again as usual, and VS takes that deck's motion back out of its velocity. Full Stop uses it to let go of players leaving a deck and of anything a hull strikes.
- **`Gravity.ridesShipField(entity)`** (and `GravityProvider.ridesShipField`, default false): whether the gravity mod holds the entity in a field mounted on a VS ship (Gravity Unbound's plating or core on a ship). Such an entity is kept riding by the gravity mod through jumps, so nothing else should make VS let go of it.
- A mod that calls either needs `camafy_version_range=[0.1.12,0.2)`. Nothing was removed.
- Fixed: the local-weather sync crashed the server when a mod put a fake player (no network connection) in a level's player list. `CamafyChannel.hasChannel` is now false for a fake player or one without a connection.

## New in 0.1.11

Local weather, developed on its own branch as 0.1.9 and first released here together with 0.1.10's ship joints.

Local weather (see **Custom weather**): the `weather` and `client.weather` packages, the `camafy:weather` network channel (optional on both sides, so vanilla clients and servers without Camafy still connect), `CamafyChannel.createOptional`, and the `/weather` additions. Common mixins make vanilla's weather getters local (`mixin/weather`: `Level`, `ServerLevel`, `NaturalSpawner`), and client mixins do the same for the sky, fog, light, clouds and rain rendering. With no weather type registered and no cell started, nothing changes: every hook returns vanilla's value after a null check. A mod that uses the weather API needs `camafy_version_range=[0.1.11,0.2)`.

Also fixed: `CamafyChannel.createOptionalOnClient` had its two version checks swapped. Forge runs a channel's client check on the client (against the server's version) and its server check on the server (against the client's), so the helper let clients join servers without the channel but refused vanilla clients, the opposite of what it promises. No mod used it yet.

## New in 0.1.10

(Local weather, worked on as 0.1.9, is released in 0.1.11.)

**Ship joints: `compat.vs.ShipJoints`.** `ShipJoints.glue(level, ship, other, worldPoint, settings)` holds a Valkyrien Skies ship to another ship, or to the ground (`ShipJoints.GROUND`), exactly as the two are now, at one point, with a fixed joint in VS's own physics, and returns a `ShipJoint` handle: `state()` (PENDING, ACTIVE, then TORN, REMOVED, DROPPED or FAILED), `isValid()`, `remove()`, `stretch()`, `twist()`, `load()`, `endReason()`. `ShipJoints.Settings.breakingAt(newtons)` tears it at that pull (or that force at 1 m of twist), `unbreakable()` only when it is dragged 0.25 m or wrenched 0.35 rad apart. Full Stop's honey glue is the first user.

- **VS's joint API** (2.4.11) lives in its core's `internal.joints` package (`VSFixedJoint`, `VSJointPose`, `VSJointMaxForceTorque`) and is used through the VS mod's `GameToPhysicsAdapter` per dimension (`ValkyrienSkiesMod.getOrCreateGTPA`), as VS's own test hinge and Clockwork's bearings do: queued on the server thread, made at the next physics step, the id called back on the physics thread. A ship's anchor is in its shipyard space; a null ship is the ground, anchored in world space. `impl.ShipJointRegistry` is the only Camafy class that names those classes, behind its own failure guard, so a VS update that moves them switches joints off and nothing else.
- **What VS does not do**, and Camafy does instead: VS reports no joint forces, and nothing in VS reads PhysX's list of broken joints. The backends also differ: the classic one honours a joint's compliance but not a break force, PhysX the break force but not compliance, Jolt neither (measured with a raft glued under its middle and pulled at up to 400 kN). And a joint beside a resting contact takes an arbitrary share of the ship's weight, so its own force isn't the pull that should break it. So a joint holds what it held when it set, and tears when the pull on it has changed by more than its break force: on the classic backend read from its stretch and compliance every physics step; on PhysX and Jolt by letting go of it for one physics step twice a second and reading how fast the anchors start to part (times the pair's effective mass there), then joining it again at its original anchors. On PhysX the engine also gets the break force plus the weight the joint may hold as its own break force, so a sudden blow tears it at once. Stretch and twist are watched every step (a joint dragged 0.25 m apart has let go).
- **Measured** (Full Stop's glue tests, a 4.5 t raft glued under its middle, let go, then pulled up harder and harder): it hangs from the joint without sagging a centimetre on all three backends; an unbreakable joint holds 400 kN; one set to 100 kN lets go when the pull has grown by about 100 kN.
- **Lifetime:** VS drops every joint of a ship it takes out of the physics world (unloaded, deleted, disassembled): the handle turns DROPPED. Camafy never saves joints (VS would restore a saved one only if both ships' voxels were loaded by then); a mod that wants its glue back after a restart keeps its own record and glues again (Full Stop does). Everything is forgotten when the server stops.
- `CollisionFallback` (the classic backend's crash detection) now allows for gravity from `ShipGravities.dimension`, so it knows VS Genesis's space has none (it read VS's table, which says 10 m/s² down there).
- A mod that calls `ShipJoints` needs `camafy_version_range=[0.1.10,0.2)`. Nothing was removed.

## New in 0.1.8

**Valkyrien Skies ships feel Ad Astra's gravity.** VS gives every dimension without a `vs_dimension_parameters` datapack entry Earth's gravity, (0, -10, 0) m/s² (VS's 10 = 1 g), and Ad Astra ships none, so ships fell at full Earth gravity in its orbits and on the Moon.

- **When:** when the server starts. The datapacks are loaded by then and the levels aren't built yet.
- **How:** Camafy adds an entry to VS's dimension table for every dimension in Ad Astra's planet data, addon planets included. VS then applies it the same way it applies a datapack entry. Each entry is `(0, -10 × g / 9.807, 0)`: every orbit 0, the Moon -1.654, Mars and Glacio -3.794, Mercury -3.773, Venus -9.045. VS's default sea level (62) and air height (962) are kept, so only gravity changes.
- **Left alone:**
  - a dimension that already has an entry from any datapack (VS's own for the overworld, which is Ad Astra's Earth);
  - VS Genesis's space;
  - dimensions VLib has settings for.
- **Kept in sync:** the entries go back in after `/reload`, which gives VS a fresh table, while VS's physics keeps what it was given. They are removed when the server stops. So `Ships.dimensionGravity`, `Ships.shipGravity` and `ShipRef.gravity()` always read what VS applies. On a dedicated server's clients, whose table is empty, the same rule is mirrored.
- **Log:** the server log lists what was set and what was left alone, once per start.
- **Switch:** `valkyrienSkies.adAstraShipGravity` (default true) in the new `config/camafy-common.toml`. It takes effect at the next server start. Ad Astra's own `disableGravity` also turns the sync off.
- **Without Camafy's sync:** a static datapack with the same entries for the built-in dimensions is in `extras/ad-astra-vs-gravity/`.
- **Also new:** `GravitySources.adAstraDimensionFraction(dimension)` and `GravitySources.isGenesisSpace(dimension)`, which work before a level exists. In the typed tier: `VsTyped.dimensionId(ResourceKey)` and `VsTyped.hasParameters(level)`.
- **Test:** `./gradlew runGameTestServer -PadAstra` puts Ad Astra next to VS on the dev runtime. It checks VS's table, then drops real ships in the overworld, Earth orbit and on the Moon, then checks the table after a `/reload`. Publishing is refused while the flag is on.
- **Consumers:** no mod needs to change. Nothing in the API was removed.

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
