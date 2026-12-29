# Ad Astra gravity for Valkyrien Skies ships

A data pack for servers without Camafy. With it, ships fall as slowly as everything else on Ad Astra's planets and float in its orbits. Without it they fall as fast as on Earth.

**With Camafy you don't need it.** Turn on the patch `ad_astra_ship_gravity` instead, see [PATCHES.md](../../docs/PATCHES.md). The patch also covers planets from addons.

## Installation

Copy the `ad-astra-vs-gravity` folder to one of these places and restart the server:

- the `datapacks` folder of the world
- `config/openloader/data`, if you use Open Loader. It then applies to every world

`/reload` is not enough.

## Values

| Dimension | Ad Astra (m/s²) | Ship gravity |
|---|---|---|
| All orbits | 0 | 0 |
| `ad_astra:moon` | 1.622 | -1.6539 |
| `ad_astra:mars` | 3.72076 | -3.794 |
| `ad_astra:mercury` | 3.7 | -3.7728 |
| `ad_astra:glacio` | 3.721 | -3.7942 |
| `ad_astra:venus` | 8.87 | -9.0446 |

Valkyrien Skies uses -10 for normal gravity.

For a planet from an addon, copy one of the files in `data/camafy/vs_dimension_parameters` and change its `dimensionId` and gravity.

Remove the pack if you turn on `disableGravity` in Ad Astra.
