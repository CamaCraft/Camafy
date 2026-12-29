# Bundled libraries

The jar of Camafy contains these libraries, unchanged:

| Library | Version | License | Why it's there |
|---|---|---|---|
| [MixinExtras](https://github.com/LlamaLad7/MixinExtras) | 0.4.1 | MIT | Some mixins need it |
| [MariaDB Connector/J](https://github.com/mariadb-corporation/mariadb-connector-j) | 3.5.11 | LGPL-2.1 | The `database` mode of the [shared storage](SHARED_STORAGE.md) |
| [Flywheel](https://github.com/Engine-Room/Flywheel) | 1.0.6-280 | MIT | Create 6 needs 1.0.5 or later, and Vanillin 1.1.3 comes with 1.0.4 |

## Flywheel

With Flywheel 1.0.4, the moving parts of Create have no light. Forge can pick that version from Vanillin, because Vanillin lists Flywheel under a different name than Create does. Camafy therefore lists its copy under both names.

At startup Camafy writes one line to the log. It names the Flywheel version that was loaded and says whether the bundled copy is still needed. If it warns about an older version, put a Flywheel jar in the `mods` folder. That one always wins.

To build Camafy without Flywheel, set `bundle_flywheel=false` in `gradle.properties`.
