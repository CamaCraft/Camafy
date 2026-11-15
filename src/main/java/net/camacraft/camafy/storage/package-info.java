/**
 * Shared storage (0.1.98): records about players and the network, kept where the server owner chooses (a folder, the
 * network's hub, a MySQL or MariaDB database) and read and changed by mods through
 * {@link net.camacraft.camafy.storage.Storage} alone. Asynchronous, compare-and-set, with numbers changed in one step
 * above a floor (money), a cache for what is shown and listeners that hear changes made on any server. Server logic on
 * common classes only: no client classes, no network channel of its own (the hub is reached through
 * {@link net.camacraft.camafy.servers.ServerNetwork}'s requests).
 *
 * <p>Switch: {@code [storage] enabled} in camafy-common.toml, or {@code -Dcamafy.storage=false}. Commands:
 * {@code /camafy storage status|test|migrate}. See Camafy's README, "Shared storage (for server owners and for mods)".
 */
package net.camacraft.camafy.storage;
