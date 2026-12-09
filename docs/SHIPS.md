# Camafy: Valkyrien Skies notes

Ship collisions on every VS physics backend (`compat.vs.ShipCollisions`) and upright GUI portraits of players seated on ships. From the README of 0.1.142; the facade is `compat.vs` (`Ships`, `ShipRef`, `ShipEntities`, `ShipForces`, `ShipJoints`, `ShipSchematics`, `ShipPaths`, `ShipFurniture`).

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

## Furniture on decks

Valkyrien Skies 2.4.11 keeps an entity in a ship's shipyard only when its type is paired with VS's shipyard handler (item frames, paintings, armour stands, leash knots, minecarts, seats); any other entity placed on a deck is moved out into the world beside the ship, where it is left behind or dropped. With patch `ship_cushions` (0.1.146) every entity type in the tag `#camafy:ship_furniture` (Vanilla Backport's cushion) gets that pairing when the server's tags load: such furniture moves and turns with its ship, is used there, is saved and goes through the garage with it, and is moved onto a new ship when the blocks under it are assembled into one. A rider of a seat kept with a ship is seated again after VS Genesis takes the ship between a planet and space. A pack adds more types to the tag (`data/camafy/tags/entity_types/ship_furniture.json`). `compat.vs.ShipFurniture` is the code; only `compat.vs.impl.ShipFurnitureVs` names VS.
