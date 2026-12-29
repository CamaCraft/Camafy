# Local weather

With Camafy a mod can start weather in one place: a thunderstorm over one valley while the next is sunny. The weather types come from a weather mod such as More Weathers. Camafy only adds the system and the commands.

The code is in the packages `weather` and `client.weather`.

## How it works

A weather is a cell. That is a circle in the world with an intensity from 0 to 1. The intensity is highest inside and fades out toward the edge. A cell has a lifetime, fades in and out, and can drift. Cells are saved with the dimension.

Where cells overlap, the one with the highest priority wins. A type marked `overlay()` adds to the weather below it instead.

Where there is no cell, the normal weather of the dimension applies. The code calls it the background. `Weathers.setBackgroundMode(BackgroundMode.OFF)` keeps the background from starting rain on its own.

## What the game sees

`level.isRainingAt(pos)` gives the right answer for each position. `isRaining()`, `isThundering()` and the levels behind them have no position, so the answer depends on who asks:

| Who asks | Answer for |
|---|---|
| A chunk, an entity or a block that is ticking on the server | Its own place |
| The client | The camera |
| Anything else on the server | The background |

Lightning, snow layers, cauldrons, fire, mobs, fishing and tridents follow the local weather this way. A player can sleep when a local storm makes it dark enough. Sleeping through the night ends the rain above the beds.

In your own server code, use `Weathers.at(level, pos)`. To run vanilla code for a place, wrap it in `Weathers.withContext(level, pos, …)`.

## Add a weather type

Register it on both sides, in the mod constructor or in common setup:

```java
public static final WeatherType BLIZZARD = Weathers.register(WeatherType.builder(id("blizzard"))
        .rain(1).precipitation(Precipitation.SNOW)
        .skyDarkening(1.5F)
        .priority(10)
        .radius(96, 192).falloff(0.3F)
        .duration(6000, 12000).fade(300, 400)
        .drift(3, 8, WeatherType.Drift.WITH_WIND)
        .wind(CellWind.vortex(14, 3))
        .windEffects(WindEffects.vanillaDrag())
        .entityEffect(LivingEntity.class, 20, (level, entity, cell, intensity) -> {
            if (Shelter.isExposed(entity)) entity.setTicksFrozen(entity.getTicksFrozen() + (int) (40 * intensity));
        })
        .spawns(SpawnRules.builder().perDay(1.5).biomes(BiomeTags.IS_MOUNTAIN).surfaceHeight(90, 320).build())
        .build());
```

| Option | Meaning | Default |
|---|---|---|
| `rain`, `thunder` | Level at full intensity, 0 to 1 | 0 |
| `precipitation` | `BIOME`, `RAIN`, `SNOW` or `NONE` | `BIOME` |
| `snowLine` | Below this temperature forced rain or snow falls as snow, above it as rain. `Precipitation.VANILLA_SNOW_LINE` matches the game | none |
| `skyDarkening` | 1 is as dark as rain, 2 as a thunderstorm | rain + thunder |
| `overcast` | Below this strength the sky is gray but nothing falls | none |
| `radius` | Blocks | 96 to 192 |
| `falloff` | Share of the radius where the intensity drops to 0 | 0.3 |
| `height` | Lowest and highest block | every height |
| `duration`, `fade` | Ticks | 12000 to 24000, 200 |
| `drift` | Meters per second | 0 |
| `priority` | Order where cells overlap | 0 |
| `clearedBySleep` | Whether sleeping ends it | only with rain or thunder |
| `spawns` | Natural spawning | none |

To change the strength of a running cell, call `setStrengthTarget(target, perTick)` once. Don't send a new strength every few ticks.

## Give it a look

Register a renderer in client setup:

```java
ClientWeathers.register(BLIZZARD.id(), new WeatherRenderer() {
    public void fog(WeatherView view, ViewportEvent.RenderFog event) {
        event.setFarPlaneDistance(Mth.lerp(view.intensity(), event.getFarPlaneDistance(), 20F));
    }
    public Vec3 skyColor(WeatherView view, Vec3 color) {
        return color.lerp(new Vec3(0.85, 0.9, 1.0), view.intensity() * 0.5);
    }
    public AmbientSound ambientSound() {
        return new AmbientSound(MySounds.BLIZZARD_WIND.get(), 0.9F, 1F, 128);
    }
});
```

All methods are optional.

- When the camera is inside a cell: `skyColor`, `cloudColor`, `skyBrightness`, `fogColor`, `fog`, `renderOverlay` and `renderPostEffect`.
- When a cell is within `range()` of the camera: `renderPrecipitation`, `tickPrecipitation`, `renderLevelStage`, `clientTick` and `ambientSound`.

`PrecipitationSheet` draws falling rain or snow with your own texture. Return true from `replacesVanillaPrecipitation()` to hide the normal rain inside the cell.

With a shader pack, `renderPostEffect` is skipped. Fog and sky colors depend on the pack.

## Ask and control

- `Weathers.at(level, pos)` returns the cells at a place, the rain and thunder levels, what falls, and the wind.
- `Weathers.intensity(level, pos, type)`, `precipitationAt`, `isThunderingAt` and `isSnowingAt` answer single questions.
- `Weathers.cells(level)` and `cellsNear` list the cells.
- `Weathers.spawn(level, CellSpec.of(type).at(x, z).radius(r).duration(t))` starts one on the server.
- A `ServerWeatherCell` has `end`, `moveTo`, `setVelocity`, `setRadius` and `setStrengthTarget`. `data()` holds your own values.
- `Weathers.endAll`, `endAt` and `calm` end weather. `calm` also keeps new weather away for a time.
- The Forge bus gets `WeatherEvent.CellStart`, `CellEnd` and `BackgroundChange`. You can cancel `CellStart`.

`Wind.at(level, pos)` is the wind in meters per second: the base wind plus the wind of each cell. A weather mod sets the base with `Wind.setBaseProvider`. It has to give the same result on both sides. `Wind.perTick` converts to blocks per tick.

`Shelter.isExposed(entity)` is true under the open sky. Ships overhead count as a roof.

`Influences` lets a mod tell weather mods about the air, for example dust after an impact. Publish one with `Influences.publish(level, owner, kind, x, z, radius, strength, ticks)` and read it with `Influences.at(level, kind, pos)`. The kinds are `CONTAMINATION`, `DUST`, `HEAT`, `COOLING`, `IONIZATION` or your own id.

## Natural spawning

The server checks every 200 ticks, once for each area of 512 by 512 blocks with players in it. `perDay` is the average number of cells per area and day. `biomes`, `dimensions`, `surfaceHeight`, `distance`, `minSpacing`, `maxPerDimension` and `when` limit where and when a type starts. Nothing starts, ages or drifts while the game rule `doWeatherCycle` is off.

## Commands

They extend the normal `/weather` command and need operator level 2.

| Command | What it does |
|---|---|
| `/weather clear [<duration>]` | Ends all weather. Nothing new starts for that time |
| `/weather clear [<duration>] here` | The same, but only ends the cells above you |
| `/weather clear <type> [all\|here]` | Ends the cells of one type |
| `/weather rain\|thunder [<duration>]` | The normal weather in the whole dimension |
| `/weather rain\|thunder [<duration>] here` | Rain or a thunderstorm above you |
| `/weather <type> [<duration>]` | Starts a type above you |
| `/weather <type> [<duration>] all` | Starts it above every player in the dimension |
| `/weather <type> <duration> <pos> [<radius>]` | Starts it at a place |
| `/weather here` | Shows the weather, wind and shelter where you stand |
| `/weather list` | Lists all cells in the dimension |
| `/weather influence list\|here\|clear` | Shows or removes the influences |
| `/weather influence <kind> <strength> <duration> [everywhere\|<pos> <radius>]` | Adds one for testing |

## Settings

They are in the `[weather]` section of `config/camafy-common.toml`. Local weather only happens in dimensions with a natural sky. `alsoIn` adds dimensions and `neverIn` takes some away. Both accept ids and patterns such as `dimdoors:*`.
