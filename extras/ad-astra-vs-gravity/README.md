# Ad Astra gravity for Valkyrien Skies ships (datapack)

**You don't need this with Camafy 0.1.8 or later.** Camafy gives Valkyrien Skies ships Ad Astra's gravity by itself when the server starts, and it also covers addon planets. Since 0.1.110 that is the patch `ad_astra_ship_gravity`, off like every patch until `[patches]` in `config/camafy-common.toml` turns it on (`disablePatches = false`, or the id in `enabledPatches`); `valkyrienSkies.adAstraShipGravity = true` (the default) must stay on as well. This pack is the same thing as static data, for a server without Camafy 0.1.8 or with that patch or setting off.

## What it does

Valkyrien Skies 2.4.11 gives every dimension without a `vs_dimension_parameters` entry Earth's gravity, `(0, -10, 0)` m/s² (VS's scale: 10 = 1 g), and Ad Astra 1.15.21 ships no entries. So without this pack, a ship falls at full Earth gravity in Ad Astra's orbits and on its planets.

This pack adds one entry per built-in Ad Astra dimension, at Ad Astra's gravity: `-10 × planet m/s² / 9.807`.

| Dimension | Ad Astra (m/s²) | VS gravity (y) |
|---|---|---|
| `ad_astra:earth_orbit`, `moon_orbit`, `mars_orbit`, `venus_orbit`, `mercury_orbit`, `glacio_orbit` | 0 | 0 |
| `ad_astra:moon` | 1.622 | -1.6539 |
| `ad_astra:mars` | 3.72076 | -3.794 |
| `ad_astra:mercury` | 3.7 | -3.7728 |
| `ad_astra:glacio` | 3.721 | -3.7942 |
| `ad_astra:venus` | 8.87 | -9.0446 |

The overworld (Ad Astra's Earth, 9.807) keeps VS's own entry.

- `maxYPos` 962 and `seaLevel` 62 are what VS uses for a dimension without an entry, so only gravity changes. VS's air model uses them for air density.
- `priority` is -1, the same as VS's own entries, so any other pack's entry for the same dimension wins. Packs default to 0.

## Installing

Copy the `ad-astra-vs-gravity` folder into:
- a world's `datapacks` folder, or
- `config/openloader/data`, which applies it to every world. Your modpack has OpenLoader.

Then restart the server. VS reads these entries only when a dimension loads, so a `/reload` changes nothing.

When Camafy's automatic setting is also on, Camafy sees these entries and leaves those dimensions alone. The values are the same, so either way the ships fall at the same rate.

## Limits

- Addon planets aren't covered. Add a file for each one (`"dimensionId": "minecraft:dimension:<namespace>:<path>"`), or use Camafy's automatic setting, which reads Ad Astra's planet data.
- If Ad Astra's `disableGravity` is on, remove this pack. Ad Astra then gives entities Earth gravity everywhere, and ships should match.
- This pack doesn't touch VS Genesis's space, which Genesis zeroes itself, or dimensions with VLib settings.
