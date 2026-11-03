# PROGRESS-render (round 10, 2026-10-30) - DONE

Agent `render`: Colorful Lighting, Camafy `client/render`, `client/distanthorizons`, `mixin/client/distanthorizons`,
`compat/chunksfadein`, `mixin/client/chunksfadein`, the camera package (`client/camera/FluidInCamera`,
`mixin/client/camera/*`). Harness scenarios `fluid_camera`, `dh_underwater` (FluidCameraScenario, DhUnderwaterScenario).

## Done
- Camafy `client.camera.FluidInCamera` + mixins `client.camera.CameraFluidOncePerFrameMixin` (Camera, priority 2000,
  HEAD/RETURN), `GameRendererFluidFrameMixin` (renderLevel/render window), `ClientLevelFluidFrameMixin` (setBlocksDirty).
  Switch `render.fluidInCameraOncePerFrame`, `-Dcamafy.fluidInCameraOncePerFrame=false`, verify `-Dcamafy.fluidInCameraVerify=true`.
  Harness `fluid_camera` (main pack, owner's JVM): 0 of 689,434 kept answers differed; fluid ms/frame 0.064 -> 0.002 (open),
  0.022 -> 0.002 (water), 0.107 -> 0.003 (inside a ship's box); frame times within noise. README bullet.
- Camafy `client.render.DhLodNearClip.hiddenNow()` through `DhTerrainNearClipMixin`: no LOD while DH's fog state is special.
  Switch `render.distantHorizonsLodsHiddenInFluids`, `-Dcamafy.dhLodsHiddenInFluids=false`. README bullet.
- Colorful Lighting 2.7.4: `dhLodsHiddenInFluids`, `DhFogState`; README, changelog.
- Harness `dh_underwater`: hide runs on both programs, changes nothing above water; the owner's sight not reproduced in the
  flat rig (LODs under water already the background's colour there). `dh_nonfull` passes on the same jars.
- Release jars in JARS (camafy-0.1.64, colorful_lighting 2.7.4), Camafy published to mavenLocal 05:24.
- CLAUDE.md bullet, ROUND_NOTES lines (shared scratchpad; weather's DH fog override; done line).

## Open
- The owner's "LODs through water" not reproduced: try `dh_underwater` (fixed since: glass walls, particles minimal) or the
  owner's ocean world (`--world-copy`) with a fog-pulling weather; weather agent may stand its DH fog override down in DH's
  special state (ROUND_NOTES).
