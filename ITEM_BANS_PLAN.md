# Item bans: plan (2026-11-02)

The owner (2026-11-02): "Wondering if it's possible to write a KubeJS script to disable certain crafting recipes and
remove items from JEI with just one entry? I had a crafttweaker script that could do that. ... If it isn't possible in
KubeJS, then maybe we should make a custom mod for the Camacraft server that allows admins/op to blacklist an item,
which removes it from people's inventories, removes the crafting recipe, and removes it from JEI. i did plan on using
this mod (Item Banning) ... maybe instead of making a new mod for this, we could just build it as another Camafy module
that uses the Item Banning mod but builds onto its features ... An OP/Admin should be able to specify the type of item
banning (all by default but could be recipe, inventory, jei, etc). It would be cool if the ban lists were easily
transferable to other servers via the ban list file."

## 1. What KubeJS can do today (one list, three scripts)

KubeJS 2001.6.5 (the main pack's build) can remove every recipe that makes an item and hide the item in JEI, and one
list can drive both: a startup script's `global` map is shared with the server and client scripts of the same game.
Drop these three files into the pack's `kubejs/` and `/reload` (server scripts) plus `/kubejs reload client_scripts`
(or a restart) for the JEI side:

```js
// kubejs/startup_scripts/banned_items.js
global.banned = [
  'minecraft:tnt',
  'create:potato_cannon',
]
```

```js
// kubejs/server_scripts/banned_items.js
ServerEvents.recipes(event => {
  global.banned.forEach(id => event.remove({ output: id }))   // every recipe type that makes it
})
```

```js
// kubejs/client_scripts/banned_items.js
JEIEvents.hideItems(event => {
  global.banned.forEach(id => event.hide(id))
})
```

What it cannot do, and why it is not the answer to the owner's ask:
- No command. An admin edits a pack file and reloads; clients only see the JEI change after they get the new pack
  file and reload their client scripts, so a ban made on a running server reaches no one's JEI until the next pack
  update.
- Inventories: possible only as a `PlayerEvents.tick` sweep in script, clumsy, and nothing for containers, drops or
  pickups.
- Creative tabs: this KubeJS build has no event that removes an entry from another mod's tab (its creative-tab
  events build KubeJS's own tabs).
- The list lives in the pack, so it is per pack, not per server, and the "ban types" would be whichever scripts the
  pack author wrote.

So the KubeJS route answers the CraftTweaker question (yes, one entry per item) and stays useful for pack-level
removals the owner decides once. Server-side banning by admins needs a mod.

## 2. Item Banning (pitbox46's ItemBlacklist), and why not to build on it

Read 2026-11-02 from CurseForge, Modrinth and github.com/pitbox46/ItemBlacklist (MIT). It is server side only: a
banned item is deleted "as soon as the container holding it is updated" and no longer drops, with groups (by op
level, usernames, teams, game types) saying whom a ban applies to; `/itemblacklist ban|unban|list|recalculate`; the
list in `<save>/serverconfig/itemblacklist.json`, a default copy in `defaultconfigs/`. Nothing about recipes, JEI,
pickup, use or placement is documented; it has no API or events; its Forge 1.20.1 build (1.0.1f, 2025-01) is on an
older file format than the guide describes, and the guide says the item predicate "has slightly different syntax in
1.20.1".

Building on it would mean reading its undocumented, version-dependent per-world file to learn the bans, and then
writing recipe removal, JEI hiding, pickup, use and placement ourselves anyway: everything except the one part (the
inventory sweep) that is a few Forge events. Where Camafy builds on a mod (Stellar View, VS Genesis, Serene Seasons,
Distant Horizons) it is because that mod does something big we cannot or should not redo. Item Banning does not.
Recommendation: a Camafy module of its own, no Item Banning in the pack. If a server already has an
`itemblacklist.json`, `/itemban import itemblacklist` can read its plain item ids once (cheap, optional).

## 3. The module: `net.camacraft.camafy.bans` (Camafy 0.1.69)

One switch, `[bans] enabled` in `camafy-common.toml` (on), and `-Dcamafy.itemBans=false` for a run.

### The list
`config/camafy-itembans.json` in the instance (server) folder: the whole state, hand-editable, the thing an admin
copies to another server. Not in the world folder: a server's bans are the server's, whatever world is loaded
(Multiworld), and a copy of the file is the transfer the owner asked for. Re-read on `/itemban reload`, on `/reload`,
and when the file's modification time changes (checked once a second on the server thread, as the harness lock is).
```json
{
  "version": 1,
  "bans": [
    { "item": "minecraft:tnt", "kinds": ["all"], "by": "Camawama", "when": "2026-11-02T18:40Z", "reason": "griefing" },
    { "item": "#forge:dusts/redstone", "kinds": ["recipe", "jei"] },
    { "item": "securitycraft:*", "kinds": ["inventory", "pickup", "place"], "except": ["securitycraft:keycard_reader"] },
    { "item": "minecraft:potion", "nbt": { "Potion": "minecraft:strong_harming" }, "kinds": ["all"] }
  ],
  "exempt": { "ops": false, "creative": false }
}
```
An entry's `item` is one id, a tag (`#namespace:path`) or a mod wildcard (`namespace:*`), through Camafy's
`IdMatcher` (the grammar Quality Finds and `Dimensions` already use); `nbt` is a partial match on the stack's tag
(`NbtUtils.compareNbt(ban, stack, true)`), absent = any stack of the item; `except` narrows a tag or wildcard.

### Kinds
`all` is the default and means every kind below. An admin names any set.

| kind | server | client |
|---|---|---|
| `recipe` | every recipe whose result is the item is dropped from the `RecipeManager` after load (a reload listener added by `AddReloadListenerEvent`, after KubeJS has done its own filtering); a change by command re-filters from the unfiltered set kept at load and resends `ClientboundUpdateRecipesPacket` to everyone, as `/reload` does. Recipes that *use* the item as an input stay (dead anyway; an option later if wanted). | JEI re-reads recipes on `RecipesUpdatedEvent` by itself. |
| `inventory` | the player's inventory, ender chest and the open menu's slots swept on `PlayerContainerEvent.Open`, on `PlayerEvent.ItemCraftedEvent`, and every 20 ticks (the stack is removed; `inventoryNotice` tells the player once a minute "<item> is banned on this server"). Shulker boxes and other item-held containers: their `BlockEntityTag.Items` entries swept too. | nothing (the server's copy rules). |
| `pickup` | `EntityItemPickupEvent` cancelled and the item entity discarded; an `ItemEntity` of a banned item is discarded when it joins the level (`EntityJoinLevelEvent`: mob drops, loot, block drops, tossed items), so a banned item never lies on the ground. | - |
| `use` | `PlayerInteractEvent.RightClickItem` / `RightClickBlock` / `EntityInteract` and `LeftClickBlock` with the stack cancelled; `LivingEntityUseItemEvent.Start` cancelled. | the same events on the client side so the swing doesn't play (synced list). |
| `place` | `BlockEvent.EntityPlaceEvent` cancelled when the placed state's block item is banned (a `BlockItem`'s block, by `Block.byItem`). | - |
| `jei` | - | a `@JeiPlugin` in `client.compat.jei` (JEI compile-only, gated by `ModPresence.isLoaded("jei")`): on every synced list the banned stacks are `removeIngredientsAtRuntime`, unbanned ones `addIngredientsAtRuntime`; the JEI search and the item list follow at once. EMI/REI the same way if the pack ever has them (not now). |
| `creative` | - | the client's creative tabs leave the item out: a mixin on `CreativeModeTab.buildContents` output (`displayItems` / `displayItemsSearchTab`, filtered after the build; plain `@Inject` at TAIL, no redirect), rebuilt when the list changes (`CreativeModeTabs.tryRebuildTabContents`). |

Every server part reads `ItemBans.isBanned(stack, kind, player)` (one place, one cache keyed by item then kind, NBT
checked only for entries that have it). Exemptions: `exempt.ops` and `exempt.creative` (both off by default: the
owner asked for bans that apply) and a per-ban `groups` list is left for later, if the owner wants Item Banning's
op-level/team groups; teams would come through `team.Teams`.

### Sync
Channel `camafy:bans` (clientbound, `CamafyChannel`): the whole list on login and after every change (it is small).
A client without Camafy simply has no JEI/creative/use-side hiding; the server's rules still hold for it.

### Command
`/itemban` (permission 3, like `/tick`; also reachable as `/camafy ban`, through `CamafyCommands.add`):
- `/itemban add <item|#tag|mod:*> [kinds...] [reason]` and `/itemban add hand [kinds...]` (the held stack, with its NBT when `nbt` is said: `/itemban add hand nbt`)
- `/itemban remove <item>` (every entry matching), `/itemban list [kind]`, `/itemban kinds` (the kinds and what each does)
- `/itemban reload` (re-read the file), `/itemban export <name>` (a copy to `config/camafy-itembans-<name>.json`, for sending to another server) and `/itemban import <name|itemblacklist>`
- `/itemban sweep` (run the inventory sweep over every online player now)
Item arguments complete from the registry (vanilla's `ResourceArgument` for items, as `/summon` keeps vanilla's);
kinds complete from the enum. Messages have English fallbacks in the lang file.

### Rules of the house that bind here
- No new ArgumentType (clients without the serializer couldn't join) and no `@Redirect`/`@ModifyConstant`: the
  recipe hook is a reload listener, the creative-tab hook a TAIL inject. Run the new mixin in the main pack
  (`--source main`) and grep the log for "Mixin apply failed" before it ships.
- KubeJS coexists: its recipe removals happen in `RecipeManager.apply`; Camafy's listener runs after and sees the
  result. A ban list entry made by KubeJS script is also possible (`Java.loadClass('net.camacraft.camafy.bans.ItemBans').ban(...)`), not needed.
- Minigames: a banned item is banned in matches too; `MatchPolicies` is not consulted (bans are the server's law).
- CamaCraft Networking later: `/network bans push` sending the file to the other servers of the network is one
  message on the staged-login channel; not part of this round.

### Tests
- Gametests (`-PweatherTests` style flag, say `-PbanTests`): recipe gone after a ban and back after unban; a banned
  stack put into a fake player's inventory is gone within 20 ticks; a dropped banned item never exists; a banned
  block can't be placed; NBT ban hits only the matching potion; a tag ban, a wildcard with `except`.
- Harness `item_bans` (laneless, not in `all`): the real player with JEI (the main pack, `--source main`: uhhh clean
  has no JEI), `/itemban add hand` by the player, the JEI item list read by reflection (`IIngredientManager`), the
  creative tab's contents, the chat notice, a `/itemban export` and an `import` of the file; `problems` must be
  empty.

### Size
About 600 lines in Camafy (the list and matcher, six event handlers, the reload listener, the JEI plugin, the mixin,
the command, the channel), the config, the lang entries, tests. One round of an agent; nothing in any other mod.

## 4. As built (Camafy 0.1.70, 2026-11-02)

Built as planned, with these differences, each for a reason:
- **One mixin, the planned TAIL inject on `CreativeModeTab.buildContents`; no accessor on `RecipeManager`.** Forge's
  `BuildCreativeModeTabContentsEvent` (a removable entry map) was tried first for the creative kind, but in the harness
  the listener received the 56 events of the first rebuild after login and none of any later rebuild in the running
  game (both packs, every run): a rebuild with unchanged parameters returns at once from a cache in the pack (56 tabs
  "built" in under a millisecond; neither the event nor a TAIL injection runs again). So the injection keeps each tab's
  two sets as built and filters them; a list change filters every built tab again from the kept sets
  (`BannableTab.camafy$refilter`, the search tree rebuilt), with no rebuild at all. Vanilla's
  `RecipeManager.replaceRecipes` is public, so the recipe filter keeps the recipes as loaded and installs the filtered
  set without touching the manager's fields.
- **The item argument is vanilla's `ItemPredicateArgument`** (`/clear`'s grammar: an id, a `#tag`, and `{nbt}` on
  either), re-parsed with `ItemParser.parseForTesting` for the id and the tag; mod wildcards and other patterns are the
  literals `add mod <modid>` and `add pattern <glob>`, so no two argument nodes sit under `add` (the `/summon` lesson).
  `add hand nbt` bans only stacks with the held item's tag. Kinds are one word, plus signs between (`recipe+jei`: Brigadier's words take no commas), reason
  free text after it; `add pattern` reads its glob, kinds and reason from one greedy string (a glob holds `:` and `*`).
- **`import` takes export names or `itemblacklist`**; the Item Banning reader takes every string in that file that
  names a registered item (its format differs between builds). `export <name>` writes `config/camafy-itembans-<name>.json`.
- **JEI starts over on every recipe change** (it listens to the recipes-updated event), so a ban with the recipe kind
  makes JEI rebuild its list for a few seconds in the main pack; Camafy's plugin re-applies the bans when the runtime
  comes back. A ban without the recipe kind hides at once. The restart runs on the client thread before the list
  packet is handled, and JEI kept a runtime removal across it, so what was hidden is remembered until it is seen back
  in a list (put back only where the list lacks it).
- **Inventory sweeps** run every 20 ticks per player, on menu open, after a craft (the result stack emptied) and when
  a ban is made (every online player, and every banned item entity in every level is discarded then, since a pickup
  ban's join cancel only stops new ones).
- **Config** is just `[bans] enabled` and `inventoryNotice`; the exemptions live in the file (`exempt.ops`,
  `exempt.creative`, both off) so they travel with it.
- The JEI API is compile-only through the `JEI` block in build.gradle (`jei_version` 15.56.0.205, the pack's;
  `-PjeiCompat=false` leaves the package out), and `checkIsolation` keeps `mezz.jei` to `client/compat/jei`.

## 5. 0.1.71 (2026-11-02): no client freeze on a ban

The owner, the same day, in the main pack: "everytime I ban or unban an item on the server, the clients lag extremely
bad (freezes for like 20 seconds)". Measured in the harness: 0.1.70's `recipe` kind rewrote the server's
`RecipeManager` and resent `ClientboundUpdateRecipesPacket`, and JEI starts over on every recipes update, nine seconds
on the client thread in the harness's main pack (twenty on the owner's machine).

- **The recipe set is never changed or resent.** The `recipe` kind is a lookup filter (`BanRecipes`, mixin
  `bans.RecipeManagerBansMixin`, plain RETURN injections, both sides): `byType` (behind `getRecipeFor`,
  `getRecipesFor`, `getAllRecipesFor`, `getRemainingItemsFor`), `byKey` and `getRecipes` answer without the recipes
  whose result is banned, from maps filtered once per list change and kept on the manager (`ItemBans.revision()`); the
  per-recipe answer is cached by recipe id. The sync packet's server-side constructor is handed the recipes as loaded
  (`bans.ClientboundUpdateRecipesPacketBansMixin`), so a joining client has the whole set and filters by the list its
  server sends. Create's recipe finder reads `getRecipes()`, KubeJS changes recipes at load: both are covered.
- **JEI through its runtime API only:** stacks removed and put back as before, and the recipes whose result is banned
  from recipes or from JEI hidden with `IRecipeManager.hideRecipes` for vanilla's seven types and unhidden on an unban.
  JEI 15.56's `RecipeManagerInternal` also filters by ingredient visibility; the explicit hiding doesn't depend on it.
  The client's recipe book is rebuilt from the filtered lookups without Forge's recipes-updated event.
- **Coalescing:** a change takes effect on the server at once; the clients' copies, the ground and the sweeps wait for
  the batch that closes 20 ticks after the last change (`ItemBans.flush`): one packet, one JEI update, one tab
  refiltering and recipe-book rebuild per client. The command answers at once with "(clients follow within a second)".
- **Staging** (`stage`/`commit`): not added. Measured in the main pack with JEI (owner's JVM, the client's longest frame
  round the command): one ban 9,821 ms (0.1.70) -> 73 ms (0.1.71), one unban 9,380 -> 28, twenty bans in a row
  196,525 -> 74, twenty unbans 202,197 -> 47; longest client tick 102 ms. uhhh clean without JEI: 31/16/240/167 -> 32/14/27/15.
  A ban costs a frame of 30 to 75 ms whatever its size, so there is nothing for a confirm step to save.
- Harness `item_bans` measures the client's longest frame and tick round each ban and unban (`stalls`), bans and
  unbans twenty items in one batch, reads JEI's crafting category for the banned recipe, and checks the server's recipe
  id count never changes; a stall over 1000 ms is a problem.
