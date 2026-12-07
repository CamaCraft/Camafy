# Camafy: the economy hook

For an economy mod: `economy.Economy`, `EconomyProvider`, reasons, the cached balance, importing the stand-in's balances, the staff commands and the switches. From the README of 0.1.142.

The pack has one currency: players earn it in minigames, trade it in survival and spend it on perks and skills. Camafy does not keep it; an economy mod does, and every other mod (Game Start's match rewards and unlock shop) reaches it through `economy.Economy`, never the economy mod. Until an economy mod registers, Camafy's stand-in keeps the balances.

**Registering.** Implement `net.camacraft.camafy.economy.EconomyProvider` and register it once, in the mod's constructor or common setup:

```java
Economy.register(new MyEconomy());   // the stand-in stands down at once
```

| Method | Must |
|---|---|
| `id()`, `currencySingular()`, `currencyPlural()`, `format(amount)` | Name the economy and the currency; `format` writes an amount as players read it (`1,250 coins` by default). |
| `balance(player)` | Answer the balance (0 for an account that does not exist yet). |
| `deposit`, `withdraw`, `set` (player, amount, reason) | Change one balance. `withdraw` refuses with `INSUFFICIENT_FUNDS` (and the balance there is) when it can't cover the amount: never below zero. |
| `transfer(from, to, amount, reason)` | Move money between two players as one change, both or neither; refuse like `withdraw`. Players' trading is the economy mod's own; nothing in Camafy or Game Start calls it for players. |

Every call returns a `CompletableFuture<EconomyResult>` (`OK`, `INSUFFICIENT_FUNDS`, `INVALID_AMOUNT`, `NO_PROVIDER`, `FAILED`; the balance after the call, or -1 when unknown; a message a player may be shown). Nothing may block the server thread: answer from a thread of your own (a database shared by several servers is the point). **Complete every future**: a mod that charged for something waits for the answer before it grants it. Camafy checks before a call reaches you that an amount is above zero (zero allowed for `set`), that a transfer names two different players and that every change has a reason; an exception or a null answer of yours becomes `FAILED`, with one log line every ten seconds at most. Amounts are `long`s in the currency's smallest unit.

**Reasons.** Every change carries an `EconomyReason(mod, key, detail)`: the mod that asked, a key `<modid>:<what>` (`gamestart:match_reward`, `gamestart:unlock`, `gamestart:unlock_refund`, `gamestart:script`, `camafy:staff`) and a line for a person (the game, the perk, the staff member). Log them; that is the audit trail.

**What is shown.** `Economy.cached(player)` is the last balance a read or a change saw, for placeholders and screens that must not wait; Camafy reads online players' balances at login, after every change and every `[economy] cacheRefreshSeconds` (60). When your mod learns of a change Camafy did not make (a trade on another server), call `Economy.updateCached(player, balance)`; `Economy.listen` tells anyone who cares.

**Importing the stand-in's balances once.** Players may have earned money before your mod arrived. On the first start with your mod, off the server thread:

```java
if (!StandInEconomy.imported()) {
    Map<UUID, Long> old = StandInEconomy.balances();   // every balance the stand-in keeps; unreadable ones left out (logged)
    // add each to your store (a deposit, or a set if your store is new)
    StandInEconomy.markImported("myeconomy");          // a note, so it happens once
}
```

Since 0.1.98 the balances are records of the shared storage (namespace `camafy.economy`, key the player's UUID, value `{"uuid", "name", "balance", "reason"}`; the import note is the record `imported` of `camafy.economy.meta`), so in a network the hub keeps them and an import on any server sees every balance. A deposit or withdrawal is one `add` on the store, never below zero, and a transfer one `transfer`: two servers can never spend the same coins. The ledger stays a file of the server that made the change, `ledger-<yyyy-MM>.log` in `[economy] directory` (default `camafy/economy` in the world's folder), one line per change. The first time a server starts on 0.1.98, the 0.1.96 files in that folder (plain JSON, `{"uuid", "name", "balance", "updated", "reason"}`) are read once into the storage: a balance the storage has already is kept, and the file's goes to `migration.log`; the folder is then renamed `economy.migrated`, its files as they were, with a note `migrated.json` in it. `[economy] onSharedStorage = false` (or `-Dcamafy.economyStorage=false`) keeps the 0.1.96 files instead, as they were.

**Staff.** `/camafy money` says which economy is in use; `/camafy money <player> [balance]` reads a balance (`camafy.command.money`, operator level 2); `/camafy money <player> give|take|set <amount> [detail]` changes it with the reason `camafy:staff` (`camafy.command.money.change`, level 3). They go through `Economy`, so they work on your provider too. Camafy adds no `/pay` and no balance command for players.

**Switch.** `[economy] enabled = false` in camafy-common.toml (or `-Dcamafy.economy=false`) answers every call with `NO_PROVIDER`: nothing is paid or charged anywhere. `[economy] standIn = false` leaves only a registered economy.
