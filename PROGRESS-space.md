# PROGRESS - space (2026-10-30)

## Items
1. A raft wobbles back and forth after being launched (standing/seated on it) into the Great Unknown with VMod's physgun.
2. Celestial bodies pull but don't turn entities toward them in the Great Unknown.

## Done
- Harness `spacespin_launch` (SpaceSpinScenario Mode.LAUNCH): 3x3 oak raft, iron block corner, Create red seat; player seated/standing, VMod grab looking down, hold distance shortened 1.3 so the raft carries the player up from y 1880 through 2048; held 15 s in space, let go, free until it falls home (or 80 s), 20 s falling at home. CSV per tick: spin, tilt, L and E from VS's own body (L kept = free precession; L moving = an outside torque), VMod hold, player on the raft, GU up vs Earth. Variants seated, standing, seatedNoWeight (Full Stop's enableStandingWeight off).
- The reported logs (save WHY DO THIS): shipified, 32 s in space, the raft fell back home; the screenshots are in the overworld after the return, the view rolled with the raft (VS turns a seated rider's camera with the ship) -> the player was seated, the raft ~50 deg tilted while falling from Genesis' 1440.

- First run (main pack, Java 21 + ZGC; `launch1`, `turn1`):
  - launch1: climb steady (max 0.0016 rad/s). 0.6 s after arriving in space with the physgun held, VMod whirls the raft 14.05 rad/s about one axis, ~1.8 turns in 1.5 s, then holds (seated and standing alike): the hold kept the overworld orientation (Genesis turned the ship 90 deg) and the overworld distance (16x too far at 1/16: the standing player lost the deck). Released in space: no torque, spin stays 0 (L kept). Falling home from Genesis' 1440: Full Stop's seated weight in free fall = 520 N m (tilt 89.5 -> 133.8 in 11.5 s; NoWeight 11-15 N m), then VS aero flutter 3-6 rad/s below ~1000 either way.
  - turn1 (gu_celestial): 13 problems: player, pig, item gain 0 toward Earth, nobody turns. Cause: genesis_ad_astra (main pack only) cancels Genesis' setNoGravity and makes space zero-g through Ad Astra; GU's celestial gravity skipped every entity not flagged no-gravity.
- Fixes: GU 2.0.0.6 `CelestialGravity.weightlessHere` (no-gravity flag OR Ad Astra's world gravity < 0.05, `AdAstraCompat.zeroGravityWorld`; `-Dgravityunbound.celestialAdAstraWeightless=false`), things in a turning field skip the extra pull where Ad Astra restores their own gravity. Camafy 0.1.64 `genesis.travelCarriesPhysgunHolds` (`compat.vs.impl.VmodHolds`, called from `GenesisTravelMotion.travelEnds`; `-Dcamafy.genesisTravelCarriesPhysgunHolds=false`).

- VmodHolds takes the hold's ReentrantLock only, never `synchronized (state.getLock())` (physgun's deadlock: VMod's packet handler holds that monitor on the network thread while waiting for the server thread).
- Second run (after the fixes): launch2: held in space max 0.0017 rad/s seated / 0.002 standing (before 14.05/14.04), carried 2, distance 0.32 -> 0.020, floating player turns to Earth after the grace. turn2 (gu_celestial main pack): 13 -> 7 problems; player 0.999 of the law (before 0), turns in 8 ticks, departed player turns after the grace (tick 471); pig/item 0.656 = half their ticks (Immersive Optimization in the main pack), rafts 0.99. Left: first camera step 47 deg after the teleport (sparse frames), item drift with no pull (pre-existing), overworld pig test (tick rates).
- Docs: GU docs/CHANGELOG.md 2.0.0.6 (version bumped), Camafy README "New in 0.1.64" bullet.

- Regression run (uhhh clean, without Distant Horizons): cel_transit clean; gu_celestial pig 0.999, item 1.0, turn 7 ticks (camera max 3.3 deg a frame); its 2 player problems are run order (cel_transit ran first and left a departure from Earth at game time 189 whose 20 s grace was still running).
- build-mods camafy,gravityunbound OK (Camafy published to mavenLocal); JARS gravityunbound-2.0.0.5 replaced.

## Open
- The exact launch technique of the report is unknown; the whirl is fixed, a ship let go in space still keeps any spin it has (physics, no air).
- Full Stop's crew weight on a free-falling ship (overworld above VS's air): open, Full Stop's.
- Main pack: the free player's first camera step after a teleport into space is 47 deg (frames sparse while space loads).
- Riders and deck-standers aren't turned by bodies (design: the ship carries them).

# PROGRESS - space (2026-10-29)

## Items
1. VS ships spinning fast in VS Genesis' Great Unknown (reported: a ship frozen in place with the physgun and let go starts spinning uncontrollably).
2. Memory/FPS loss on a trip to space and back (an OOM in the first play session; Nice Catch's FishVibrations line walk was that crash).

## Done
- Harness `space_spin` (`SpaceSpinScenario`): raft + Create seat, player seated, driven up through Genesis' exit; in space `free` 60 s, `released` (held static 2 s, small push) 60 s, `releasedSpin` (bigger push) 30 s, `noRotDrag`, `noLift`, `noAero` (VS's DragController toggled for the raft) 30 s each; into Earth's cube, Genesis lands it; class histograms at start / home+2 min / space60s / spaceEnd / back60s (in-process DiagnosticCommand), frames per phase, VS air density/mass/inertia read on the physics thread.
- Hypothesis from VS 2.4.11 bytecode (`org.valkyrienskies.core.impl.shadow.Eh`, its DragController): VS's rotational drag and lift are computed per exposed face in shipyard units (full-size lever arms and face speeds, area times only ONE factor of the scale), applied by `applyWorldTorque` to the scaled body (inertia x s^5): at 1/16 the drag torque is 16^4 = 65,536 times too strong for the body, explicit, unclamped -> any spin above ~0.3 rad/s overshoots and runs away. Camafy 0.1.18's `ScaledShipPhysics` replaced only VS's LINEAR drag ("lift and rotational drag stay (both stable in the same tests)": at 0.25 it is only 256x). Genesis' space has VS air: Genesis registers no atmosphere with VS, so VS's default (sea level 62, max 962) applies there.
- Ghost "Received physics frame update for ship ... does not exist" lines: a burst right after each Genesis travel (x6 to x641), stops within seconds; transient, not a leak.

## Results so far
- `spin_main` (main pack, JARS Camafy 0.1.62, Java 21 + ZGC): in space VS's air density at the raft is 0.0 (VS drag and lift forces 0); a seated raft keeps exactly the spin it is given (0, 0.055, 0.415 rad/s held for 30-60 s), nothing spins it up. The raft drifts back into Earth's cube (Gravity Unbound's pull) after ~3.5 min and Genesis lands it. => VS rotational drag is NOT the cause in space; the Camafy rot-drag change only matters for scaled ships in air (reverted below).
- The reported ship (save FLAT AFTER CRASH, vs_ship_data.dat): ship 27 "amnesty-blouse-salami", shipAABB 3x2x3, mass 5000, at the end in the overworld at y 321 with omega 0.45 rad/s.
- Heap (in-process histograms after full GC): live 4,587 MB at start (1.3M block states, 4M model locations, VS's 1.3M physics block states), +113 MB after the whole trip: no leak tied to the trip. Small steady growers: VMod's Elementa `AnimatingConstraints` (+53k in 9 min), DH's PositionalLockProvider lambdas + LinkedBlockingQueue nodes (+200k).

- `spacespin_tumble` (main): arrives tumbling 1.496 rad/s, keeps it (1.486 after 30 s); VMod-style freeze (static 2 s) and release resumes exactly the stored spin (1.486); small push afterwards stays 0.055. Client's drawn turn rate: mean 1.58 rad/s (true 1.49) but jerky, max 7.2 rad/s, 15% of frames over 2 rad/s.
- `spacespin_stand` first run lost its data (landing step failed before the summary); fixed (`finish()` records first, no landing for the extra modes).
- Camafy rotational-drag change REVERTED (inert in space where VS's air density is 0; unproven elsewhere).

## Done (later run)
- `spacespin_owner`: the reported ship 27 = 8 oak planks + 1 create:red_seat; at 1/16 in space 0.0022 rad/s held 30 s, after freeze/release the same, push 0.055 held: no spin-up. The standing player was not carried (stayed in the overworld). `spacespin_stand` failed in the world copy ("the raft has no blocks" 2 s after assembly), `spacespin_physgun` failed ("VMod didn't grab the raft") - no data from either.
- Was: `spacespin_owner` (ship 27 from a --world-copy of FLAT AFTER CRASH, its blocks listed, player standing on it, flown up, free/freeze/push), `spacespin_physgun` (VMod's physgun hold/drag/release of a 3x2x3 raft at 1/16 in space), `spacespin_stand` — main pack.

## Open
- Not reproduced. Needed from the report: how the ship got to 2048 (seated? VMod physgun? /vs teleport?), where the player was in space (seated, standing, holding the physgun), a short video, and `/vs get-ship` style readout of its omega if possible.
- Candidate follow-ups: (1) VS resumes stored spin after static (a Camafy switch could zero motion when a ship stays static > N ticks then is let go); (2) VMod physgun hold at 1/16 untested; (3) client drawn rotation of a 1.5 rad/s tumbling 1/16 ship jerks to 7 rad/s on 15% of frames.

## Follow-up
- Built `valkyrienSkies.unfrozenShipsStartAtRest` (ShipWake detection + ShipForces.stop -> CamafyForceQueue STOP one-shot, VS 2.4.11 only, >= 10 static ticks). spacespin_tumble with it: 1.486 rad/s -> 0.000 after the freeze; switch off (live -D) in the same run: 0.415 -> 0.415. README bullet under 0.1.63. build-mods -Mods camafy (JARS camafy-0.1.63.jar, mavenLocal 0.1.63).
- VMod physgun at full size vs 1/16 (spacespin_physgun): held 0 rad/s both; dragged at 60 deg/s view -> ~1.01 rad/s both (max 1.08 / 1.29), stops after; released 0 both. VMod scales its PD by mass and inertia (bytecode): not the cause.
