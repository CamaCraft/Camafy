# Camafy: local weather

The weather framework for mods: cells, how vanilla follows them, registering a weather type and its look, queries, wind, shelter, spawning, commands, shader packs. From the README of 0.1.142; the package is `weather` (server and common) and `client.weather`.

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
