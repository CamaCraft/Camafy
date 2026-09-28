# Camafy

The shared library behind Camawama's mods (Forge 1.20.1). It adds no blocks, items or other content, and it has no network channel of its own. It only holds the code every mod used to carry its own copy of. A bug fixed here is fixed in every mod that uses it.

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
   camafy_version=0.1.10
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
- Nothing under `util/` may reference client classes, because some of it runs on dedicated servers.
- Camafy's mixins (`camafy.mixins.json`, package `mixin`) are client-only and few: they exist only where no event can do the job. The config is not `required`, so a moved target is logged, not fatal.
- Client-only code lives under `client/` and is only reached from client-side code.
- Code joins Camafy when a second mod needs it, or when it fixes a bug that exists in two or more copies.
- Versioning is SemVer. While Camafy is 0.x, a minor bump (0.1 → 0.2) may break the API, so consumers declare `[0.1.0,0.2)`.

## What's inside

| Package | What it's for | Replaces |
|---|---|---|
| `network` | `CamafyChannel` registers every message with the direction it may travel, and its send helpers are named for exactly who receives. Also `Packets` (main-thread handling and the handled flag), `NetValidate` (NaN-safe clamping of client input) and `Codecs`. | Nine hand-rolled channels; missing-direction and NaN bugs |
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

## New in 0.1.10

(0.1.9 is kept for the weather work on its own branch.)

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
