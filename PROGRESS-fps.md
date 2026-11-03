# PROGRESS-fps (2026-10-30/31) - DONE

Agent `fps`: the owner's two reports from the main pack (`cc upthe date`, save `WHY DO THIS`): "90 fps when I used to get
like 260", and the water seam at the render distance. Camafy 0.1.67, Colorful Lighting 2.7.5; harness `perf_owner`
(PackPerfScenario OWNER mode), `owner_water` extended, `DirtyWatch`.

## How measured
Harness, main pack, the owner's JVM (Temurin 21.0.12, generational ZGC, 8 GB), window 3440x1441 (`--option
overrideWidth/overrideHeight`), Fancy, render distance 8, simulation 12, the owner's DistantHorizons.toml (LOD radius 256,
SSAO, COMPLETE transparency, DOUBLE_PASS), chunksfadein.properties, colorful_lighting-client.toml and camafy-client.toml
(`--source-config`), `--world-copy "WHY DO THIS"`, the player where the save left them (-533.6, 88.6, -445.3, over the sea),
the save's own time held (night; a time jump moves Camafy's season clock and a new sub-season makes DH rebuild every LOD).
RTX 3080 Ti. Lively Lighting and ClickClose from the main pack itself (`--override`), so every jar is the owner's.
Frame times: mean / p50 / p95 ms over 20 s still (their own look) and 20 s turning (36 degrees a second); variants each
after a base phase of their own.

## Frame times (still; turning)
| jars | still fps (mean / p50 / p95 ms) | turning fps | DH's cost (DH off, paired) |
|---|---|---|---|
| round 11 (owner's, Camafy 0.1.66, CL 2.7.4) | 114 (8.75 / 7.94 / 13.7) | 127 (7.89 / 7.08 / 12.5) | 4.0 ms |
| round 10 (Camafy 0.1.64, Frontiers 0.1.4) | 110 (9.05 / 8.20 / 14.2) | 121 | 4.4 ms |
| round 9 (Camafy 0.1.63, CL 2.7.3, ...) | 109 (9.20 / 8.21 / 14.5) | 125 | 4.8 ms |
| round 8 (Camafy 0.1.62, CL 2.7.2, ...) | 167 (6.00 / 5.35 / 10.6) | 182 | 1.6 ms |
| round 11 + Camafy 0.1.67 + CL 2.7.5 | 194-198 (5.05-5.16 / 4.5 / 9.3-9.9) | 192-202 | 1.1-1.2 ms |
| fresh generated world, round 11 jars | 176 (5.67 / 5.25 / 8.5) | 173 | 3.2 ms; the harness's stand-in for the fix saves 2.4 ms (293 fps) |
| fresh generated world, + Camafy 0.1.67 + CL 2.7.5 | 290 (3.45 / 3.28 / 5.8) | 298 | 1.2 ms; guard off paired 5.44 against 3.40 ms |

## Cause
Chunks Fade In 3.0.25 sets a per-LOD fade uniform (`glUniform4f`, `cfi_chunkFadeData`'s location in DH's own program) for
every LOD buffer from inside DH's draw loop. Since Colorful Lighting 2.7.3 (round 9) its colored-LOD program draws the
LODs, and the location is wrong there: `GL_INVALID_OPERATION ... Invalid component count` per LOD buffer (logged once with
its stack by `-Dpackharness.perfOwnerGlLog=true`: `GL20.glUniform4f` < `GlDhTerrainShaderProgram_forge.bindUniforms` <
`LodBufferContainer.bind` < `handler$bll000$modifyRender` < DH's render), which DH's GL debug callback parsed through a
PrintStream. 19% of the render thread's samples inside the `glUniform4f`, 7% in DH's `GLMessageOutputStream`, render
thread allocation 476 MB/s against 219 without. Rounds 10 and 11 changed nothing measurable.

## Done
- Camafy 0.1.67 `render.chunksFadeInLodUniformsOnDhProgramOnly` (compat.chunksfadein.ChunksFadeInDhUniforms, mixin
  client.distanthorizons.DhMetaRendererFrameProgramMixin, gated to Camafy's Chunks Fade In repair; -D switch): paired in
  one session 207.6 fps on / 128.8 off (4.81 / 7.76 ms), repeated 176.9 / 126.9.
- The water seam: round 9's LOD start at DH's vanilla fade (Camafy 0.1.63 + CL 2.7.3, for the moss carpets) started the
  LOD sea outright 98 blocks out; DH's vanilla fade swaps the far vanilla sea floor for it at once: a sharp ring. Not DH's
  own look (round-8 jars and DH alone: no ring). Fix: translucent LODs keep DH's dithered start (CL 2.7.5
  `dhTranslucentLodsKeepDhFade`, Camafy 0.1.67 in Chunks Fade In's terrain patch); opaque LODs still start at the fade.
  Tried and dropped: dithering every LOD across the vanilla fade (a brighter band).
- Harness: `perf_owner`, `owner_water` variants/views/noon hold, DH fade enum fixed, `hotSelf`, `DirtyWatch`.

## Open
- Release jars built (JARS camafy-0.1.67.jar, colorful_lighting-1.20.1-2.7.5.jar, 03:05; Camafy published to mavenLocal by
  build-mods); not installed. dh_nonfull on them: 0 at every distance to 96 blocks, CL program on and off, 0 uniform errors.
- Not run: the CLAUDE.md regression sets for sky/clouds/seasons/weather/tick (no code of theirs changed; only which LOD
  fragments within 98 blocks are discarded, and one GL uniform under a non-DH program).
- Distant Horizons' remaining 1.1 ms and the HUD's 0.8 ms are not ours; Embeddium's chunk builders stay at ~90% of a core
  in a still view with only 5-8 sections marked dirty a second (not found).
- Each join drops DH's render data once ~20 s in (0.1.59's season rebuild "first after a join"): a cost at join only.
