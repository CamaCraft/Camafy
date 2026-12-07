# Camafy: shared storage

For server owners and for mods: records about players and the network kept in files, on the network's hub or in a MariaDB/MySQL database (`storage.Storage`); the three modes, setting each up, the staff commands, the API, what crosses the network. From the README of 0.1.142.

Mods keep records about players and the network in Camafy's shared storage: a player's balance, Game Start's unlocks and statistics, anything every server of a network must see the same way. A record is one JSON object under a **namespace** (`gamestart.unlocks`, owned by one mod) and a **key** (usually a player's UUID), with a version number that goes up by one with every change. Where the records are kept is the server owner's choice, made in `[storage]` of `config/camafy-common.toml`; the mods don't notice the difference.

### The three modes

- **`local`**: files on this server's disk, `<world>/camafy/storage/<namespace>/<key>.json`. Right for a server on its own. Several servers on one machine can share one folder (`folder`): every change reads the record fresh, holds the namespace's lock file and moves the new file into place in one step, so none of them ever loses another's change.
- **`network`**: this server is a member of a CamaCraft Networking network and the **hub** keeps the records. Every read and change goes over the network's encrypted link to the hub and is carried out there, on the hub's own mode (its folder or its database). A change is one step on the hub, so two servers can never spend the same coins. A member whose link is down fails its calls with a clear answer (`UNAVAILABLE`) and never writes anything of its own meanwhile; when the link is back it reads again what it had cached. A member never touches the hub's files or database.
- **`database`**: rows of a MySQL or MariaDB database (one table, `camafy_records`). Right for the hub of a network that is in use, for servers that are not linked but should share players' data, or for a website that reads statistics.

**`auto`**, the default, needs no setup at all: a member of a network uses `network`, every other server (the hub too) `local`. So a network works as soon as its servers are linked (`/network host`, `/network link`, `/network join`): the hub keeps everything in its world's folder.

### Setting each up

The section as Camafy writes it, with the defaults:

```toml
[storage]
	enabled = true
	mode = "auto"
	folder = ""
	requestTimeoutSeconds = 10
	updateRetries = 8
	cacheEntries = 20000
	maxRecordKilobytes = 256
	acceptMemberNamespaces = true
	[storage.database]
		url = "jdbc:mariadb://localhost:3306/camacraft"
		user = "camacraft"
		password = ""
		tablePrefix = "camafy_"
		poolSize = 4
```

- **One server:** nothing to do.
- **Several servers on one machine, not linked:** on each, `mode = "local"` and the same `folder`, an absolute path (`folder = "D:/camacraft/storage"`).
- **A network:** link the servers and leave `mode = "auto"` everywhere. `/camafy storage status` on the hub says `local mode` (the hub keeps the records), on each member `network mode`.
- **A network with a database:** install MariaDB (or MySQL) where the hub can reach it, ideally the hub's own machine with the database's port closed to the internet, and make a database and a user for it:

  ```sql
  CREATE DATABASE camacraft CHARACTER SET utf8mb4;
  CREATE USER 'camacraft'@'localhost' IDENTIFIED BY 'a long random password';
  GRANT ALL ON camacraft.* TO 'camacraft'@'localhost';
  ```

  Then on the hub only:

  ```toml
  [storage]
  	mode = "database"
  	[storage.database]
  		url = "jdbc:mariadb://localhost:3306/camacraft"
  		user = "camacraft"
  		password = "env:CAMACRAFT_DB_PASSWORD"
  ```

  The members stay on `auto`: they reach the database through the hub and need no password. Camafy makes its table itself. The mode follows the file at the next call (Forge reads the file again when it is saved), or restart the hub. Then copy the records the hub kept so far: `/camafy storage migrate local database`.
- **Any server straight on a database** (servers that are not linked): `mode = "database"` with the same settings on each.

The password may be the password itself, `env:NAME` (an environment variable) or `file:path` (the first line of a file). `camafy-common.toml` is never sent to players. `url` takes the driver's options after a `?`; `jdbc:mysql://` works as well as `jdbc:mariadb://`. MySQL 8 with its default password plugin over a connection that isn't encrypted needs `?allowPublicKeyRetrieval=true`. `tablePrefix` lets several networks share one database.

### Commands (staff)

- `/camafy storage` or `/camafy storage status`: the mode and why, where the records are kept, whether that answers and how fast, every namespace with its number of records; in a network the change notices heard from other servers; for a member its hub and link, for the hub what each member uses and how many requests it answered (`camafy.command.storage`, operator level 2).
- `/camafy storage test`: writes, reads, adds to, refuses a stale write to and deletes a test record, timing each step (the same permission). On a member it is a round trip to the hub.
- `/camafy storage migrate <from> <to> [--namespace <ns>] [--overwrite] [--dry-run]` (`camafy.command.storage.migrate`, level 4): copies every record from one store to another. A store is `current` (the one in use), `local` (the configured folder, or the world's), `local:<path>` (a storage folder anywhere), `database` (`[storage.database]`) or `network` (the hub, from a member). A record the target lacks is copied with its version and time; one the target holds older is replaced; one the target holds as new or newer is kept unless `--overwrite`. Nothing is deleted on either side. `--dry-run` only counts. The report gives what was copied, replaced, kept and failed.
- `/camafy storage migrate --from-folder <path> --namespace <ns> [--to <store>] [--overwrite] [--dry-run]`: a plain folder of JSON files into one namespace: each `<key>.json` becomes the record `<key>`, its object the value, its time the file's (a path with spaces in quotes).

The answers come once the store has answered; from the console and RCON they also go to the server's log.

**Moving.** From the hub's folder to a database: set the hub to `database` (above), then `/camafy storage migrate local database` on the hub. Back again: `local` on the hub, then `/camafy storage migrate database local`. From one machine's shared folder into a database: `/camafy storage migrate local:D:/camacraft/storage database`.

**Switch.** `[storage] enabled = false` (or `-Dcamafy.storage=false`) answers every call `DISABLED`; the stand-in economy then keeps its 0.1.96 files.

### For mods

```java
// once, at mod construction: the namespace is the mod's own (a backend refuses unknown ones)
static final StorageNamespace UNLOCKS = Storage.namespace("gamestart.unlocks");

// read (refreshes the cache)
UNLOCKS.get(player.getUUID()).thenAccept(r -> server.execute(() -> {
    if (r.ok()) show(player, r.record());   // r.record().exists() is false when there is none
}));

// change: read, change, compare-and-set, tried again when another server came first
UNLOCKS.update(player.getUUID(), v -> {
    JsonObject next = v == null ? new JsonObject() : v;   // null: no record yet
    next.addProperty("feather_fall", next.has("feather_fall") ? next.get("feather_fall").getAsInt() + 1 : 1);
    return next;                                          // null: leave it as it is
});

// a number in one step on the store, never below the floor (money)
Storage.add("camafy.economy", uuid.toString(), "balance", -250, 0)
        .thenAccept(r -> { if (r.status() == StorageResult.Status.BELOW_FLOOR) refuse(); });

// what is shown (no waiting), and changes made on any server
Optional<StoredRecord> last = UNLOCKS.cached(player.getUUID());
UNLOCKS.listen(change -> refreshScreen(change.key(), change.record()));   // on the server thread
```

| Call | What it does |
|---|---|
| `Storage.namespace(name)` | Registers a namespace (dotted lower-case words, up to 64 characters) and returns its handle, `StorageNamespace`, which has every call below without the namespace and with UUID keys. Calls for a namespace nobody registered are refused. |
| `get(ns, key)` | The record (`StorageResult.record()`, absent when there is none). |
| `put(ns, key, value, expectedVersion)` | Writes when the record's version is still `expectedVersion` (the version read; `0` for "only while there is none"; `Storage.ANY_VERSION` for no check), else `CONFLICT` with the record as it is now. |
| `update(ns, key, change)` | Reads, hands `change` a copy of the value (null when there is none), puts what it returns against the version read; on a conflict reads again and tries again (`updateRetries`). `change` may run several times, on a storage thread: it only works out the new value. |
| `delete(ns, key, expectedVersion)` | Deletes, with the same version check. |
| `add(ns, key, field, delta, floor[, alsoSet])` | Adds `delta` to the whole number `field` in one step on the store (a missing record or field counts as 0); `BELOW_FLOOR` when it would end below `floor` (`Storage.NO_FLOOR` for none); `alsoSet` fields are set in the same step. |
| `transfer(ns, from, to, field, amount, floor[, alsoFrom, alsoTo])` | Moves `amount` from one record to another of the namespace, both or neither; `BELOW_FLOOR` when the payer's would end below `floor`. `record()` is the payer's, `other()` the payee's. |
| `list(ns)`, `list(ns, after, limit)` | Every key in order, or one page (leaderboards, staff). |
| `cached(ns, key)` | The last record a read, a change or another server's notice brought, for what is shown; read before deciding. |
| `listen(ns, listener)` | Hears every change of the namespace on the server thread, made here (`change.here()`) or on any other server of the network. |

Every call returns a `CompletableFuture<StorageResult>` that always completes (never exceptionally), on any thread: go back to the server thread (`server.execute`) before touching the world. Nothing waits on the server thread. The statuses: `OK`, `CONFLICT` and `BELOW_FLOOR` (nothing changed; the record as it is now), `REFUSED` (an unknown namespace, a bad key, a value over `maxRecordKilobytes`, a field that is not a number, a sum past a `long`), `UNAVAILABLE` (the store can't be reached; nothing done), `TIMED_OUT` (the hub didn't answer in time: it may or may not have happened, read again), `FAILED` (the store failed: a file that can't be read is never overwritten, it fails until mended), `DISABLED`. Keys are letters, digits, `_`, `-` and `.`, up to 128 characters, lower-cased by Camafy. A mod keeps one record per subject rather than one huge record: each record is read and written whole.

### Across a network

The hub answers members over CamaCraft Networking's link (Camafy's `servers.ServerNetwork` requests and notices, 0.1.98). Only typed records cross, under the topic `camafy:storage`: a request names an operation (`get`, `put`, `delete`, `list`, `add`, `transfer`, `info`, `declare`) and its data, an answer a status and a record, a notice a changed record (its value when under 8 KB, else only its name and version). Nothing in them is ever run as a command. The hub carries a request out only for a linked server that proved its secret, checks every name, number and size in it as it checks a player's packet, and answers only for namespaces registered on the hub or told it by that member's own mods (`acceptMemberNamespaces`). Every change carries a request id; a change sent again after its link dropped is answered from the hub's memory (ten minutes), so it happens once. After each change the hub tells every other server, whose caches and listeners follow at once; servers on a shared folder or database tell each other the same way, and read the record again themselves.
