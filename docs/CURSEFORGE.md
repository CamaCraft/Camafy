# ❓ What It Is

Camafy was made primarily for the [CamaCraft](https://camacraft.net) modpack, and it doesn't fit one category. It is two things in one jar:

* **A library.** The CamaCraft mods, such as [Lively Lighting](https://www.curseforge.com/minecraft/mc-mods/lively-lighting), are built on it. It gives them one shared way to work with Valkyrien Skies ships, gravity, liquids, weather, seasons, lights, chat and more.
* **A master patch.** More than 160 optional fixes and features for Minecraft and for dozens of other mods, the kind of thing a large modpack otherwise needs a pile of small fix mods for.

On top of that it has tools for server admins and modpack makers. It adds no blocks or items, and with every patch off it does nothing until a mod uses it.

This version is a complete rewrite. The old releases (0.30 and earlier) were a different mod, made with MCreator.

# ✨ Features

* `/tick` from newer Minecraft versions: freeze, step or speed up the game
* Item bans, item stats and enchantment rules that you change in game
* Announcements and countdowns, now or at set times, and messages that greet new players
* News and patch notes from your website, shown in the game
* One set of player data for several servers, through files, a hub server or a database
* Permissions for every staff command, so staff don't need operator status (works with LuckPerms)
* Rules for which mods a client must or must not have
* **Custom screens from the server:** a server defines a menu in a JSON file, a KubeJS script or Java and opens it on the player's game, with text, buttons, items, pictures, text fields, sliders and tabs. Only the server needs the file. Themes for these screens may come later
* An economy and a text filter that all mods can share
* More than 160 patches that fix bugs or add features, each one a switch

# 🧩 Patches

A patch is a fix or a feature for Minecraft or another mod. **Every patch is off by default**, so installing Camafy changes nothing by itself.

To turn them all on, set `disablePatches = false` in `config/camafy-common.toml` on the server and on every client, then restart. You can also turn on single patches by name. `/camafy patches` shows which are on and why.

**Patches follow the versions of the mods they change.** A patch for another mod is written for the version line it was tested with, for example Create 6.0. When that mod updates past it, Camafy leaves the patch out instead of forcing it onto code it wasn't made for. The game still starts, and the mod runs without the patch until Camafy catches up. A few simple patches work with any version.

Some of what they add:

* Local chat with talk, shout, faction and team channels
* Combat logging: a player who logs out in a fight leaves a body behind
* Kills by lava, traps, TNT and falling trees count for the player who caused them
* Redstone between Valkyrien Skies ships and the world
* Players, mobs and items that stay on moving ships
* Seasons on Distant Horizons' LODs
* A chat window that keeps 1000 messages and has a tab for each channel

The full list is on the [GitHub page](https://github.com/CamaCraft/Camafy/blob/main/docs/PATCHES.md).

# 📦 Requirements

* **Forge** 47.4 or newer for Minecraft 1.20.1
* Put it wherever the mod that asks for it goes: on the client, the server or both
* With **Valkyrien Skies**, use version 2.4.11 or newer

# 🔗 Mod Compatibility

Camafy has patches for these mods. Each one only does something when its mod is installed.

<details>
<summary><b>All supported mods</b> (click to expand)</summary>

| Mod | What the patches do |
|---|---|
| **Ad Astra** | Rockets reach VS Genesis' planets, and suits use the oxygen in their tank |
| **AntiXray** | No server crash when a ship changes dimension |
| **C2ME** | Chunks keep their last changes, and several server freezes are gone |
| **Carry On** | Works on ships |
| **Chunks Fade In** | Works with Distant Horizons 3.3 to 3.5 without halving the frame rate |
| **Create** | Flywheels store energy, and glass shows on contraptions with VS Genesis |
| **Distant Horizons** | LODs follow the seasons, match the chunks around you and no longer show through water or cave walls |
| **Enigmatic Graves** | A grave finder only after a death that left a grave |
| **Falling Trees** and **HT's TreeChop** | They work together |
| **Iron's Spells 'n Spellbooks** | Mana can show as orbs above the hunger bar |
| **JEI** | You can play while JEI loads, and it uses much less memory |
| **LuckPerms** | Hands out the permission of every staff command |
| **Multi Mine** | Two players dig a block about twice as fast as one |
| **Multiworld** | Its worlds work without a restart and can be planets |
| **Particle Rain** and **Pretty Rain** | They follow the local weather |
| **Ping Wheel** | Pings are waypoints on Xaero's maps and work on ships |
| **Point Blank** | Guns show in item frames, and players look where they aim |
| **Quark** | Crates keep their items when ropes, pulleys or hoppers move or fill them |
| **RenderScale** | Menus line up with the mouse, and nothing vanishes with Fabulous graphics |
| **Serene Seasons** | Shares one season clock with VS Genesis and weather mods |
| **Simple Voice Chat** | Hold a key to talk to your faction or team only |
| **Smooth Movement** | Mobs no longer float at high tick rates |
| **Streams Reflowing** | New ships no longer freeze the server |
| **Thirst Was Taken** | Water purity by dimension, biome and height, and drinking liquids by hand |
| **Twilight Forest** | No server crashes from labyrinths with C2ME |
| **Valkyrien Skies** | Riders stay on ships, redstone crosses to the world, ships cast shadows and burn, and many crashes and freezes are fixed |
| **Vanilla Backport** | Bundles no longer get you kicked |
| **VS Genesis** | `/planet`, stars that burn, space suits, and less processor time and memory |
| **Waystones** | The list shows the price of each trip |
| **WorldEdit** | No freeze at startup in packs with many blocks |

</details>

# 🛠️ For Mod Developers

Camafy gives mods one place to ask about Valkyrien Skies ships, gravity, weight, liquids, local weather, seasons, dynamic lights, minigame rules, teams, chat, permissions, the economy and shared storage, without importing the other mods. The [GitHub page](https://github.com/CamaCraft/Camafy) shows how to build against it and lists every package.

# 🔬 Want the Technical Breakdown?

Every command, permission, config file and patch is documented on the [GitHub page](https://github.com/CamaCraft/Camafy).
