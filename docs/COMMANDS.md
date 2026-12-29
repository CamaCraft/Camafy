# Commands, permissions, config files and tags

For server admins and modpack makers.

## Permissions

The tables show the operator level each command needs. A permissions mod such as LuckPerms can also give a command to players who are not operators. The permission is `camafy.command.` followed by the name in the table.

`/camafy permissions` lists every permission. To change the level of one, edit `config/camafy-permissions.json` and run `/camafy permissions reload`. Level 0 opens a command to everyone.

`/camafy <command>` does the same as `/<command>`. `/camafy` alone lists the commands you can use.

A name in the last column means the command needs that [patch](PATCHES.md).

## Commands

### Server

| Command | What it does | Level | Permission | Patch |
|---|---|---|---|---|
| `/camafy patches [<id>]` | Lists all patches and why each is on or off | 2 | `camafy.patches` | |
| `/camafy permissions [reload]` | Lists all permissions, or reads the file again | 3 | `camafy.permissions` | |
| `/camafy chunks [<dimension>]` | Shows what keeps chunks loaded | 2 | `camafy.chunks` | |
| `/camafy storage status\|test` | Checks the [shared storage](SHARED_STORAGE.md) | 2 | `storage` | |
| `/camafy storage migrate …` | Copies records to another storage | 4 | `storage.migrate` | |
| `/clientmods refused [<count>]` | Lists players who couldn't join because of their mods | 3 | `clientmods` | |
| `/clientmods mods <player>` | Lists the mods on a player's client | 3 | `clientmods` | |
| `/adminbypass [on\|off]` | Lets you use any command during matches, without waiting times | 4 | `adminbypass` | |

### World

| Command | What it does | Level | Permission | Patch |
|---|---|---|---|---|
| `/tick query` | Shows the tick rate and how long ticks take | 3 | `tick` | |
| `/tick rate <rate>` | Sets the ticks per second. 20 is normal | 3 | `tick` | |
| `/tick freeze`, `/tick unfreeze` | Stops and restarts the world. Players can still move | 3 | `tick` | |
| `/tick step [<time>\|stop]` | Runs a frozen world for a moment | 3 | `tick` | |
| `/tick sprint <time>\|stop` | Runs the world as fast as the server can | 3 | `tick` | |
| `/weather …` | Local weather, see [WEATHER.md](WEATHER.md#commands) | 2 | none | |
| `/seasons` | Shows the season | 0 | none | |
| `/seasons set <sub-season>` | Changes the season, for example `mid_winter` | 2 | `seasons.set` | |
| `/dimensions list\|close\|open` | Closes a dimension. Players inside go to the overworld spawn | 2 | `dimensions` | |
| `/planet …` | Creates and edits VS Genesis planets, see [below](#planets) | 2 | `planet` | |
| `/shippath …` | Makes ships follow a path, see [SHIPS.md](SHIPS.md#ship-paths) | 2 | `shippath` | |
| `/portalticket status\|reload` | Shows the ticket item for portals, or reads the file again | 2 | `portalticket` | `dimension_tickets` |
| `/waterpurity [reload]` | Shows how clean the water is where you stand | 2 | `waterpurity` | `water_purity_by_place` |
| `/summon pig*12` | Summons 12 pigs | 2 | none | `summon_multiples` |
| `/summon zombie,spider*5` | Summons 5 spiders with zombie riders | 2 | none | `summon_multiples` |

### Items and mobs

| Command | What it does | Level | Permission | Patch |
|---|---|---|---|---|
| `/itemban menu` | Opens the menu with all banned items | 3 | `itemban.take` | |
| `/itemban add <item\|#tag> [<kinds>] [<reason>]` | Bans an item, see [below](#item-bans) | 3 | `itemban` | |
| `/itemban add hand\|mod\|pattern …` | Bans the item you hold, a whole mod, or ids like `*_wool` | 3 | `itemban` | |
| `/itemban remove <item>`, `/itemban list` | Removes a ban, lists all bans | 3 | `itemban` | |
| `/itemban group …` | Sorts bans into groups | 3 | `itemban` | |
| `/itemban export\|import <name>` | Saves the list under a name, or loads it | 3 | `itemban` | |
| `/itemban sweep` | Removes banned items from everyone's inventory now | 3 | `itemban` | |
| `/itemban take <item> [<count>]` | Gives you a banned item | 3 | `itemban.take` | |
| `/itemban bypass [on\|off]` | Lets you keep and use banned items for now | 3 | `itemban.take` | |
| `/itemstats set <item> <stat> <value>` | Changes a stat of an item, see [below](#item-stats) | 2 | `itemstats` | `item_stats` |
| `/itemstats multiply <item> <stat> <factor>` | Multiplies a stat | 2 | `itemstats` | `item_stats` |
| `/itemstats reset\|info\|list\|reload` | Undoes a change, shows changes, reads the file again | 2 | `itemstats` | `item_stats` |
| `/enchant <targets> <enchantment> [<level>]` | Sets an enchantment to any level up to 255. Level 0 removes it | 2 | `enchant` | `enchant_command` |
| `/enchantments info\|list\|reload\|sweep` | Shows the enchantment rules, or applies them to everyone's items now | 3 | `enchantments` | |
| `/mobequipment list\|reload\|test <entity>` | Shows or tests the rules for mob equipment | 2 | `mobequipment` | `mob_equipment` |
| `/herds [reload]`, `/herds of <mob>` | Shows the herds, or the herd of one mob | 2 | `herds` | `herd_panic` |
| `/killcredit status\|reload` | Shows the kill credit settings | 2 | `killcredit` | `kill_credit` |
| `/camafy tooltip plain\|normal\|hide\|show\|info` | Hides tooltip lines on the item you hold | 2 | `camafy.tooltip` | |

### Players and chat

| Command | What it does | Level | Permission | Patch |
|---|---|---|---|---|
| `/combat` | Shows how long you are still in combat | 0 | none | `combat_logging` |
| `/combat status <player>` | Shows it for another player | 2 | `combat.status` | `combat_logging` |
| `/combat tag\|untag <players>` | Puts players in or out of combat | 2 | `combat.tag` | `combat_logging` |
| `/combat bodies` | Lists the bodies of players who logged out in combat | 2 | `combat.bodies` | `combat_logging` |
| `/combat config [<option> [<value>]]` | Shows or changes the combat options | 2 | `combat.config` | `combat_logging` |
| `/camafy protection` | Lists players who are protected after joining | 2 | `camafy.protection` | `login_protection` |
| `/camafy protection give\|end <player>` | Gives or ends that protection | 2 | `camafy.protection` | `login_protection` |
| `/camafy money …` | Shows and changes balances, see [ECONOMY.md](ECONOMY.md) | 2, 3 | `money`, `money.change` | |
| `/ch [<channel> [<message>]]` | Switches the chat channel, or sends one message there | 0 | see below | |
| `/teamvoice on\|off\|status` | Team voice for Simple Voice Chat | 0 | none | `team_voice` |
| `/chat clear [<players>]` | Clears the chat | 2 | `chat.clear` | `chat_control` |
| `/chat off [<time>] [<reason>]`, `/chat on` | Turns player chat off and on | 2 | `chat.off` | `chat_control` |
| `/chat slow <seconds>\|off` | One message per player in this time | 2 | `chat.off` | `chat_control` |

### Announcements, news and screens

| Command | What it does | Level | Permission |
|---|---|---|---|
| `/announce chat <text>` | Sends a chat line to everyone | 2 | `announce` |
| `/announce title <title> [\| <subtitle>]` | Shows a title | 2 | `announce` |
| `/announce actionbar <text>` | Shows a line above the hotbar | 2 | `announce` |
| `/announce countdown <seconds> <text>` | Shows a boss bar that runs down | 2 | `announce` |
| `/announce sound <sound> chat <text>` | Adds a sound. It works with every style | 2 | `announce` |
| `/announce here …` | The same, but only on this server of a network | 2 | `announce` |
| `/announce send <id>` | Sends an announcement from the file now | 2 | `announce` |
| `/announce list`, `/announce rules` | Lists the timed announcements and the rules | 2 | `announce` |
| `/announce test <id> [<player>]` | Tries a rule on a player | 2 | `announce` |
| `/announce reset <player> [<id>]` | Lets a rule that runs only once run again | 2 | `announce` |
| `/announce reload` | Reads the file again | 2 | `announce` |
| `/setwelcome network\|server …` | Sets the message for new players: `message`, `title`, `sound`, `on`, `off`, `test` | 2 | `setwelcome` |
| `/news [<tab>]`, `/patchnotes` | Opens the [news](NEWS.md) | 0 | `news` |
| `/news refresh\|status\|reset\|whatsnew` | Manages the news | 2 | `news.admin` |
| `/screen open <players> <id>`, `/screen close <players>`, `/screen list` | Opens and closes [server screens](SERVER_SCREENS.md) | 2 | `screen` |
| `/screen show\|update\|reload` | Opens a screen from JSON, changes it, reads the files again | 2 | `screen.edit` |

## Other permissions

These are full names. They don't start with `camafy.command.`.

| Permission | What it allows | Level |
|---|---|---|
| `camafy.bypass.waits` | No cooldowns and warm-ups in mods that check it | nobody |
| `camafy.itembans.bypass.<group>` | Using the banned items of one group. `all` covers every group | nobody |
| `camafy.channel.<channel>.send`, `.read` | Writing and reading in a chat channel | 0 |
| `camafy.chat.bypass` | Chatting while the chat is off or slowed down | 2 |
| `camafy.portal.dye` | Dyeing Nether portals, and `/camafy portal color <dye\|clear>` | 2 |
| `camafy.waterframes.anylink` | Any link in WaterFrames blocks | 2 |
| `camafy.clientmods.notify` | A message when a player is refused because of their mods | 2 |
| `camafy.command.announce.commands` | Running the commands of a rule with `/announce test` | 4 |

"Nobody" means that operators don't have it either. Only a permissions mod can give it.

## Item bans

A ban covers one or more kinds. `all` stands for the first seven. Join several with a plus sign, for example `recipe+jei`.

| Kind | Effect |
|---|---|
| `recipe` | Nobody can craft it, and villagers don't sell it |
| `inventory` | It is removed from inventories and open containers |
| `pickup` | It can't be picked up and vanishes on the ground |
| `use` | Clicking with it does nothing |
| `place` | The block can't be placed |
| `jei` | It is hidden in JEI |
| `creative` | It is hidden in the creative menu |
| `trade` | Villagers don't sell it, but it can still be crafted |
| `open` | A placed block of it can't be opened or broken |

The bans are in `config/camafy-itembans.json`. You can copy that file to another server.

## Item stats

`<item>` can be an id, a tag such as `#minecraft:swords`, `hand` for the item you hold, or `pattern "*_sword"`.

The stats are `attack_damage`, `attack_speed`, `attack_knockback`, `armor`, `armor_toughness`, `knockback_resistance`, `durability`, `mining_speed`, `mining_level` and `enchantability`. Attack damage and speed count the way the tooltip shows them. `mining_level` can only be set, not multiplied.

`/itemstats network on` shares the changes with the other servers of a network.

## Planets

`/planet` works with VS Genesis. Creating a new world also needs Multiworld.

| Command | What it does |
|---|---|
| `/planet list`, `/planet info <body>` | Shows planets, moons and stars |
| `/planet orbit <body> [<altitude>]` | Takes you into orbit |
| `/planet create <id> <kind>` | Makes a new world and its planet |
| `/planet moon <planet> <id> [<kind>]` | Makes a new world and its moon |
| `/planet add <world> [<kind>]` | Gives an existing world a planet |
| `/planet star <id> <x> <y> <z> [<size>]` | Adds a star |
| `/planet set <body> gravity\|gravityRange\|heat\|tint\|look\|reset …` | Changes a body at once |
| `/planet set <body> orbit\|size <value>` | Changes a body from the next start |
| `/planet remove <body>` | Removes a planet but keeps its world |
| `/planet delete <body>` | Deletes a planet and its world |

`create`, `moon` and `add` also take `around <body>`, `distance <blocks>`, `size <blocks>` and `gravity <g>` in any order. `remove` and `delete` only work on bodies made with Camafy.

## Config files

All files are in `config`. The options in the `.toml` files are explained in the file.

| File | What it's for | Needs |
|---|---|---|
| `camafy-common.toml` | Patches and all rules for the game | |
| `camafy-client.toml` | Graphics, sound, chat window and HUD of one player | |
| `camafy-weight.toml` | The weight of entities and items | |
| `camafy-permissions.json` | Operator levels of permissions | |
| `camafy-itembans.json` | Item bans, written by `/itemban` | |
| `camafy-enchantments.json` | Rules that disable, limit or group enchantments | |
| `camafy-announcements.json` | Timed announcements, messages for events such as joins and deaths, and the text in the server list | |
| `camafy/screens/*.json` | [Server screens](SERVER_SCREENS.md) | |
| `camafy-itemstats.json` | Item stats, written by `/itemstats` | patch `item_stats` |
| `camafy-mobequipment.json` | What mobs spawn with | patch `mob_equipment` |
| `camafy-herds.json` | Which animals form herds and how they react | patches `herd_panic`, `herd_fight_back`, `herd_baby_carry` |
| `camafy-killcredit.json` | Which hazards count as a player's kill | patch `kill_credit` |
| `camafy-oregen.json` | How often ores generate | patch `ore_rates` |
| `camafy-portals.json` | The ticket item for portals | patch `dimension_tickets` |
| `camafy-waterpurity.json` | How clean water is by dimension, biome and height | patch `water_purity_by_place` |
| `camafy-recolours.json` | Textures made from other mods' textures in new colors | |

Camafy writes most of the JSON files on the first start, with an explanation inside. For announcements there is `camafy-announcements.example.json`. Copy what you need from it.

### Mob equipment

`camafy-mobequipment.json` has a list of rules. This one gives mobs vanilla iron swords instead of copper ones from another mod:

```json
{
  "rules": [
    { "item": "othermod:copper_sword", "replace": "minecraft:iron_sword" }
  ]
}
```

`item` takes an id, a `#tag` or a pattern such as `othermod:*_sword`. Use `"deny": true` instead of `replace` to remove the item. These parts are optional:

- `mob`: an entity id, `#tag` or pattern, or a list of them
- `slot`: `mainhand`, `offhand`, `hands`, `head`, `chest`, `legs`, `feet`, `armor`, or a list
- `dimension`: a dimension id
- `chance`: from 0 to 1

Run `/mobequipment reload` after a change. Mobs that are already in the world keep their items.

## Tags

A data pack can add entries to these tags. They are all in the `camafy` namespace.

| Type | Tag | What it's for |
|---|---|---|
| Items | `space_suits` | Armor for space. It takes all four pieces |
| Items | `heat_resistant_armor` | Armor that helps against the heat of stars |
| Items | `grave_spoils`, `grave_keeps` | What other players can always or never take from a grave in the Warzone |
| Blocks | `open_flames` | Blocks that light a body covered in a flammable liquid |
| Blocks | `ship_shadow_see_through` | Blocks that cast no shadow on ships |
| Entity types | `ship_furniture` | Entities that stay on the deck of a ship, such as cushions |
| Damage types | `is_impact` | Damage from falls and crashes |
