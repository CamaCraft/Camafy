# Shared storage

Mods keep player data such as balances, unlocks and friends in Camafy's shared storage. The server owner decides where it is stored. Several servers can use the same data.

## Where the data is stored

Set `mode` in the `[storage]` section of `config/camafy-common.toml`:

| Mode | Where |
|---|---|
| `auto` | The default. `network` on a server that joined a network, `local` on all others |
| `local` | Files in `<world>/camafy/storage` |
| `network` | On the hub of a CamaCraft Networking network |
| `database` | A MariaDB or MySQL database |

## Setup

### One server

Nothing to do.

### A network

Link the servers with CamaCraft Networking and leave `mode = "auto"` everywhere. The hub keeps the data. `/camafy storage status` shows `local mode` on the hub and `network mode` on the other servers.

### Several servers on one machine without a network

Set `mode = "local"` and the same `folder` on each, for example `folder = "D:/minecraft/storage"`.

### A database

Create the database and a user:

```sql
CREATE DATABASE camacraft CHARACTER SET utf8mb4;
CREATE USER 'camacraft'@'localhost' IDENTIFIED BY 'a long random password';
GRANT ALL ON camacraft.* TO 'camacraft'@'localhost';
```

Then change the settings:

```toml
[storage]
	mode = "database"
	[storage.database]
		url = "jdbc:mariadb://localhost:3306/camacraft"
		user = "camacraft"
		password = "env:CAMACRAFT_DB_PASSWORD"
```

- In a network, only change the hub. The other servers reach the database through it.
- Without a network, use the same settings on every server.
- Camafy creates its table. If two networks share a database, give each its own `tablePrefix`.
- The password can be the text itself, `env:NAME` for an environment variable, or `file:path` for the first line of a file.
- MySQL 8 without encryption needs `?allowPublicKeyRetrieval=true` at the end of the URL.

After switching, copy the old data with `/camafy storage migrate local database`.

## Commands

| Command | What it does | Level | Permission |
|---|---|---|---|
| `/camafy storage status` | Shows the mode, whether the storage answers, and how many records there are | 2 | `camafy.command.storage` |
| `/camafy storage test` | Writes, reads and deletes a test record | 2 | `camafy.command.storage` |
| `/camafy storage migrate <from> <to>` | Copies all records to another storage | 4 | `camafy.command.storage.migrate` |

`<from>` and `<to>` can be `current`, `local`, `local:<path>`, `database` or `network`. Copying deletes nothing. A newer record in the target is kept. These options go at the end:

- `--namespace <name>` copies only the data of one mod.
- `--overwrite` also replaces newer records.
- `--dry-run` only counts.

`/camafy storage migrate --from-folder <path> --namespace <name>` imports a folder of JSON files. Each file name becomes a key.

## For mods

A record is a JSON object. It has a namespace, a key and a version that goes up with every change. The key is usually the UUID of a player.

```java
static final StorageNamespace UNLOCKS = Storage.namespace("mymod.unlocks");

// Read
UNLOCKS.get(player.getUUID()).thenAccept(r -> server.execute(() -> {
    if (r.ok() && r.record().exists()) show(player, r.record());
}));

// Change
UNLOCKS.update(player.getUUID(), value -> {
    JsonObject next = value == null ? new JsonObject() : value;
    next.addProperty("feather_fall", true);
    return next;
});

// Take 250, but never go below 0
UNLOCKS.add(player.getUUID(), "points", -250, 0).thenAccept(r -> server.execute(() -> {
    if (r.status() == StorageResult.Status.BELOW_FLOOR) refuse(player);
}));

// Hear changes from any server
UNLOCKS.listen(change -> refresh(change.key(), change.record()));
```

Register the namespace in the mod constructor. Every call returns a `CompletableFuture` that can complete on any thread, so use `server.execute` before you touch the world. Calls for one record are carried out in the order you make them. Calls for different records have no order. Never wait for one answer inside another answer's callback: both may need the same thread.

| Call | What it does |
|---|---|
| `get` | Reads a record |
| `update` | Reads, changes and writes a record. It tries again when another server was faster, so your function can run more than once |
| `put` | Writes a record if its version is still the one you expect. `0` means there is none yet, `Storage.ANY_VERSION` skips the check |
| `delete` | Deletes a record with the same check |
| `add` | Adds to a number in one step. `Storage.NO_FLOOR` allows any result |
| `transfer` | Moves a number from one record to another, both or neither |
| `list` | Lists the keys |
| `cached` | The last known record, without waiting. Use it for display only |
| `listen` | Calls you on the server thread after every change |

| Status | Meaning |
|---|---|
| `OK` | Done |
| `CONFLICT`, `BELOW_FLOOR` | Nothing changed. The result has the current record |
| `REFUSED` | Bad key, unknown namespace, or a record that is too large |
| `UNAVAILABLE` | The hub or database can't be reached. Nothing changed |
| `TIMED_OUT` | No answer in time. It may have happened, so read again |
| `FAILED` | The storage has a problem. See the log |
| `DISABLED` | The storage is turned off |

Keys can have letters, digits, `_`, `-` and `.`, up to 128 characters. A record can have up to 256 KB. Use one record per player, not one large record for all.
