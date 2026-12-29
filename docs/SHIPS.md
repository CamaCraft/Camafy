# Valkyrien Skies ships

The package `compat.vs` is for mods that work with Valkyrien Skies ships. Your mod doesn't need VS as a dependency. Without VS every query answers as if there were no ships.

## Which class to use

| Class | What it's for |
|---|---|
| `Ships` | Finds ships by block, id or area. Raycasts and distances that count ships |
| `ShipRef` | One ship: position, speed, mass, scale, blocks, and conversion between ship and world |
| `ShipEntities` | Which ship an entity stands or sits on, and how the ship carries it |
| `ShipForces` | Impulses and constant forces on a ship |
| `ShipCollisions` | Ships that hit terrain or other ships |
| `ShipJoints` | Glues a ship to the ground or to another ship until the pull is too strong |
| `ShipSchematics` | Copies a ship, removes it and places it again. `get()` returns null without VMod 1.9 |
| `ShipPaths` | Flies a ship along a path |

The blocks of a ship are stored far away from the world, in the shipyard. Convert a block position before you compare it with anything in the world:

```java
ShipRef ship = Ships.managing(level, pos);
Vec3 center = Vec3.atCenterOf(pos);
Vec3 worldPos = ship != null ? ship.toWorld(center) : center;
```

`Ships.inShipyard(level, pos)` tells you whether a position is there. Never raycast or read blocks along a line from the shipyard to the world. It would load every chunk in between.

## Collisions

Subscribe once with the lowest speed you care about, in meters per second. Then read the hits in a level tick on the server:

```java
ShipCollisions.subscribe(id("ship_impacts"), 8.0);

for (ShipCollision hit : ShipCollisions.thisTick(level)) {
    if (!hit.isTerrain()) continue;
    for (ShipCollision.Contact contact : hit.contacts()) {
        if (contact.approachMps() < 8.0) break;
        // contact.point(), contact.normal()
    }
}
```

The fastest contact comes first. A hit between two ships appears twice, once for each ship.

This works with every physics backend of VS. The default backend, `KRUNCH_CLASSIC`, doesn't report collisions, so Camafy finds them itself. It misses light scrapes there. `-Dcamafy.debugCollisions=true` writes every collision to the log.

## Furniture

VS moves most entities off a ship when you place them on deck. With the patch `ship_cushions`, entity types in the tag `#camafy:ship_furniture` stay on the ship. Vanilla Backport's cushion is in the tag. Add others with a data pack.

## Ship paths

A path makes a ship fly from node to node. It works for elevators, trains or moving arenas. Stand on the ship or look at it and create the path. Then fly to each stop and add a node there.

```
/shippath create lift
/shippath node add lift 5
/shippath node add lift 5
/shippath mode lift bounce
/shippath start lift
```

The commands need operator level 2 or the permission `camafy.command.shippath`.

| Command | What it does |
|---|---|
| `/shippath create <name>` | Creates a path for the ship you stand on or look at |
| `/shippath bind <name>` | Gives the path to another ship |
| `/shippath node add <name> [<seconds>] [pose]` | Adds your position as a node, with a pause. `pose` also stores how the ship is turned now |
| `/shippath node set <name> <node> rotation <yaw> <pitch> <roll>` | Turns the ship at that node |
| `/shippath node set <name> <node> scale <scale>` | Changes its size there |
| `/shippath node set <name> <node> pause <seconds>` | Changes the pause |
| `/shippath node set <name> <node> keep` | Removes the rotation and size of the node |
| `/shippath node list\|clear <name>`, `/shippath node remove <name> <node>` | Lists or removes nodes. The first node is 0 |
| `/shippath mode <name> loop\|bounce\|once\|restart` | What happens after the last node |
| `/shippath speed <name> <speed>` | Meters per second, 0.1 to 60 |
| `/shippath spin <name> <yaw> [<pitch>] [<roll>]` | Keeps turning the ship, in degrees per second |
| `/shippath base <name> [<yaw>] [<pitch>] [<roll>]` | How the ship is turned at nodes without a rotation |
| `/shippath start\|stop\|remove <name>` | Starts, stops or deletes the path |
| `/shippath goto <name> <node>` | Sends the ship to a node |
| `/shippath list`, `/shippath info <name>` | Shows the paths |
| `/shippath view <name> [<seconds>]`, `/shippath unview` | Shows the path as particles, only for you |

`bounce` goes back the same way. `restart` jumps to the first node and starts again.

In code, use `ShipPaths.define(level, shipId, name, nodes, mode, speed)` and `ShipPaths.start(name)`. The Forge bus gets a `ShipPathEvent` at every node.
