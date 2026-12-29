# Economy

Mods read and change a player's money through Camafy, so they work with any economy mod that supports Camafy. Without one, Camafy keeps the balances itself.

## Settings

They are in the `[economy]` section of `config/camafy-common.toml`.

| Option | What it does | Default |
|---|---|---|
| `enabled` | Turns all payments on or off | `true` |
| `standIn` | Camafy keeps balances while there is no economy mod | `true` |
| `currencySingular`, `currencyPlural` | Name of Camafy's own currency | `coin`, `coins` |
| `onSharedStorage` | Keeps balances in the [shared storage](SHARED_STORAGE.md), so a network shares them | `true` |

Camafy's own economy writes every change to `camafy/economy/ledger-<year>-<month>.log` in the world folder.

## Commands

| Command | What it does | Level | Permission |
|---|---|---|---|
| `/camafy money` | Shows which economy is in use | 2 | `camafy.command.money` |
| `/camafy money <player>` | Shows a balance | 2 | `camafy.command.money` |
| `/camafy money <player> give\|take\|set <amount> [<note>]` | Changes a balance | 3 | `camafy.command.money.change` |

Camafy has no commands for players, such as `/pay`. An economy mod adds those.

## Use money in your mod

```java
Economy.withdraw(player.getUUID(), 250, EconomyReason.of("mymod", "mymod:unlock", "Feather Fall"))
        .thenAccept(result -> server.execute(() -> {
            if (result.ok()) unlock(player);
            else player.sendSystemMessage(Component.literal(result.message()));
        }));
```

- `balance`, `deposit`, `withdraw`, `set` and `transfer` work this way. The result can arrive on any thread.
- Amounts are whole numbers in the smallest unit of the currency. They must be above zero.
- Every change needs a reason: your mod id, a key such as `mymod:unlock`, and a note for people.
- Give the player what they paid for only after the result is `OK`.
- `Economy.cached(player)` returns the last known balance at once. Use it for display only.
- `Economy.format(amount)` writes an amount with the name of the currency.
- An economy can have several currencies. `Price` is an amount in one of them. Use it with `Economy.charge` and `Economy.pay`.

| Status | Meaning |
|---|---|
| `OK` | Done. `balance()` is the new balance |
| `INSUFFICIENT_FUNDS` | Not enough money. Nothing changed |
| `INVALID_AMOUNT` | Zero, negative or too large |
| `REFUSED` | The economy doesn't allow it for this player or currency |
| `NO_PROVIDER` | There is no economy, or it is turned off |
| `FAILED` | The economy had a problem |

## Write an economy mod

Implement `EconomyProvider` and call `Economy.register(new MyEconomy())` in the mod constructor or in common setup. Camafy's own economy then stops.

- Answer every call, on your own thread. Never block the server thread. Other mods wait for the result before they hand something out.
- An unknown player has a balance of 0.
- `withdraw` and `transfer` must never take a balance below zero. Return `INSUFFICIENT_FUNDS` instead.
- `transfer` changes both players or neither.
- `top` and the methods with a currency are optional.
- If a balance changes outside Camafy, for example on another server, call `Economy.updateCached(player, balance)`.

To take over the balances Camafy kept before, run this once off the server thread:

```java
if (!StandInEconomy.imported()) {
    Map<UUID, Long> old = StandInEconomy.balances();
    // add them to your storage
    StandInEconomy.markImported("myeconomy");
}
```
