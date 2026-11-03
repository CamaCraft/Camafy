# seasons (round 9, 2026-10-29): done

- Cause of "Serene Seasons x DH not working": a seam at the render distance in every season, not the season rebuild. DH 3.3's `AbstractDhTintGetter.tryGetBlockTint(DhBlockPosMutable)` answers the cached raw resolver colour and skips `BlockColors` after the first lookup per block+biome, so Quark's Greener Grass reached the chunks and not the LODs.
- Fix: `client/season/dh/DhLodBlockColors`, mixin `mixin/client/distanthorizons/DhTintFastPathMixin` (DH 3.x; `-Dcamafy.dhLodsTakeBlockColors=false`), `render.distantHorizonsLodsTakeBlockColors`, plugin gate, isolation rule (build.gradle), README bullet, CLAUDE.md note, ROUND_NOTES line.
- Harness `LodSeasonScenario`: GUI hidden for shots, seam check (0.08), `dhThroughBlockColors`, `lodSeasonUp`/`lodSeasonPitch`.
- Main pack, Java 21 ZGC, same jar: seam 0.053/0.005 with, 0.194/0.154 without; LODs follow the season (47/51); seasonSync drift -1. Camafy 0.1.63 built into JARS 22:25 (md5 199e5b05d44c0b17d76ec878742c6fb4; includes other agents' Camafy work as of then).
- The SSDH Backport mod: not a fix (wrong class names for DH 3.3.3 Forge, server wrappers in SP, no reloadPos, MDK example content).
