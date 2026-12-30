# Camafy

Camafy is two things in one mod for Minecraft Forge 1.20.1: the library that the CamaCraft mods are built on, and a master patch with optional fixes and features for Minecraft and many other mods. It adds no blocks or items. Install it when another mod asks for it, or for its patches and tools.

## Features

Server admins and modpack makers can also use Camafy directly:

- Freeze, step or speed up the game with the `/tick` command from Minecraft 1.20.3.
- Ban items and change the stats of weapons, tools and armor in game.
- Send announcements and countdowns, now or at set times, and greet new players.
- Show news and patch notes from your website in the game.
- Share player data between servers through a hub or a database.
- Give staff single commands with LuckPerms instead of operator status.
- Require or forbid mods on the client.
- Define your own screens on the server and open them on a player's game, from a JSON file, a KubeJS script or Java. Themes for them may come later. See [docs/SERVER_SCREENS.md](docs/SERVER_SCREENS.md).
- Turn on more than 160 patches for Minecraft and other mods. Some fix bugs. Others add features such as local chat, combat logging and redstone between ships and the world.

## Installation

Camafy needs Forge 47.4 or later. Put the jar in the `mods` folder next to the mod that needs it, on the client, the server or both. If you use Valkyrien Skies, it has to be 2.4.11 or later.

## Patches

All patches are off by default. To turn them all on, set `disablePatches = false` in `config/camafy-common.toml` on the server and on every client, then restart. You can also turn on single patches by name. [docs/PATCHES.md](docs/PATCHES.md) shows how and lists them all.

A patch for another mod is written for the version line it was tested with. When that mod updates past it, Camafy leaves the patch out: the game still starts, and the mod runs without the patch.

## Commands

`/camafy` lists the commands you can use. These are the ones people look for most:

| Command | What it does |
|---|---|
| `/camafy patches` | Shows which patches are on and why |
| `/camafy permissions` | Lists every permission and the operator level it needs |
| `/tick freeze`, `/tick rate <rate>` | Freezes the game or changes its speed |
| `/weather <type>` | Starts a local weather above you. Needs a weather mod such as More Weathers |
| `/itemban menu` | Opens the menu for item bans |
| `/itemstats` | Changes the stats of weapons, tools and armor |
| `/announce chat <message>` | Sends a message to every player |

[docs/COMMANDS.md](docs/COMMANDS.md) has all commands with their permissions.

## Configuration

- `config/camafy-common.toml` has the patches and the rules for chat, combat, ships, network and storage.
- `config/camafy-client.toml` has graphics, sound, the chat window and the HUD.
- `config/camafy-weight.toml` has the weight of entities and items.

Every option is explained in the file. Item bans, announcements and a few other features have their own JSON files in `config`. They are listed in [docs/COMMANDS.md](docs/COMMANDS.md).

More for server admins:

- [Shared storage](docs/SHARED_STORAGE.md): one set of player data for several servers
- [Economy](docs/ECONOMY.md): the currency and how to change balances
- [News](docs/NEWS.md): news and patch notes from your website

## Using Camafy in your mod

Run `./gradlew publishToMavenLocal` in this folder first. Then add these lines to your mod.

`gradle.properties`:

```properties
camafy_version=0.1.170
```

`build.gradle`:

```groovy
repositories {
    mavenLocal()
}

dependencies {
    implementation fg.deobf("net.camacraft.camafy:camafy:${camafy_version}")
}
```

`mods.toml`:

```toml
[[dependencies.yourmod]]
    modId="camafy"
    mandatory=true
    versionRange="[0.1.170,0.2)"
    ordering="AFTER"
    side="BOTH"
```

Set the lower end of the range to the version you build against. The API can change in 0.2. If Gradle keeps using an old build of Camafy, run it once with `--refresh-dependencies`.

All packages are in `net.camacraft.camafy`. These are the main ones:

| Package | What it's for |
|---|---|
| `network` | Network channels and checks on what clients send |
| `config`, `data`, `util` | Config lists, saved data, player sessions, math and colors |
| `compat` | Safe access to other mods that may be missing |
| `compat.vs` | Valkyrien Skies ships: find, push, join, copy and move them |
| `compat.gravity` | Which way an entity falls and how fast |
| `compat.genesis`, `compat.space` | VS Genesis planets, air and space suits |
| `physics`, `weight` | Falls, impacts, raycasts, mass, and which mod moves an entity |
| `liquid` | Liquid properties and reactions, coats, fluid-logging |
| `weather`, `season`, `tick` | Local weather, seasons and the tick rate |
| `light` | Dynamic lights |
| `combat` | Combat tags and credit for indirect kills |
| `minigame`, `team`, `field` | Match rules, teams and visible zones |
| `chat`, `social` | Chat channels, private messages, friends and parties |
| `permission`, `economy`, `storage` | Permissions, currency and shared records |
| `screen` | Screens that a server opens on the client |
| `announce`, `schedule` | Announcements and opening times |
| `client.gui`, `client.render` | HUD slots, menus and entity portraits |

[docs/PACKAGES.md](docs/PACKAGES.md) covers every package and the rules that keep mods from fighting over the same thing. There are separate pages on [ships](docs/SHIPS.md), [weather](docs/WEATHER.md) and [server screens](docs/SERVER_SCREENS.md).

## Building

You need Java 17. Run `./gradlew build`. The jar for the `mods` folder is `build/libs/camafy-<version>-all.jar`. The rules for new code and the tests are in [docs/PACKAGES.md](docs/PACKAGES.md#rules-for-code-in-camafy).

## License

GPL-3.0, see [LICENSE](LICENSE). The libraries inside the jar have their own licenses, see [docs/BUNDLED_LIBRARIES.md](docs/BUNDLED_LIBRARIES.md).
