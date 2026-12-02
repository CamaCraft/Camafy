package net.camacraft.camafy.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

/**
 * Item bans: items an operator bans from the server, with the kinds of ban they pick ({@link BanKind}: recipes,
 * inventories, pickups, use, placing, JEI, the creative tabs; all by default). The owner (2026-11-02): a server mod
 * "that allows admins/op to blacklist an item, which removes it from people's inventories, removes the crafting
 * recipe, and removes it from JEI ... An OP/Admin should be able to specify the type of item banning (all by default
 * but could be recipe, inventory, jei, etc). It would be cool if the ban lists were easily transferable to other
 * servers via the ban list file."
 *
 * <p>The list in force is one immutable snapshot ({@link #current}), read from {@link BanFile} when a server starts
 * (at the data-pack load), on {@code /reload}, on {@code /itemban reload} and whenever the file's modification time
 * changes (checked once a second), written after every command. A change takes effect on the server at once (its
 * rules read {@link #current}); what follows for the clients and the world is coalesced: changes within one second
 * are sent as one list ({@link BanSync}, {@code camafy:bans}), and the ground is cleared and every inventory swept once
 * per batch ({@link #flush}). The clients' copies drive their JEI, creative tabs and recipe books, each updated once
 * per batch. Every rule asks {@link #isBanned}: nothing when the module is off ({@code bans.enabled}), the stack is
 * empty, no entry has that kind, or the player is exempt.</p>
 *
 * <p>Mechanisms: {@link BanRecipes} (the recipe lookups answer without banned recipes; the recipe set itself is never
 * changed or resent), {@link BanEnforcement} (inventories, pickups, use, placing), the client's {@code BansClient}
 * (the creative tabs through a TAIL injection, the recipe book, JEI's runtime API through {@code client.compat.jei}).</p>
 *
 * @since 0.1.70
 */
public final class ItemBans {
    /** Ticks a change waits for more before the clients and the world are told (one second). */
    public static final int COALESCE_TICKS = 20;

    private static volatile BanList current = BanList.EMPTY;
    private static volatile int revision;
    private static boolean fileLoaded;
    private static @Nullable FileTime seenModified;
    private static int ticks;
    private static volatile String lastFileError = "";
    private static boolean pending;
    private static int pendingSince;

    private ItemBans() {
    }

    /** The list in force on this side (the server's own, or the copy a server sent this client). */
    public static BanList current() {
        return current;
    }

    /** Counts up whenever the list in force changes; caches keyed by it drop their contents. */
    public static int revision() {
        return revision;
    }

    public static boolean enabled() {
        return BansConfig.enabled();
    }

    /** The last error reading the file, "" when the last read went well. */
    public static String lastFileError() {
        return lastFileError;
    }

    /**
     * Whether {@code kind} applies to this stack for this player (null: nobody in particular; exemptions then don't
     * count). False whenever the module is off, the stack is empty or no entry has the kind.
     */
    public static boolean isBanned(@Nullable ItemStack stack, BanKind kind, @Nullable Player player) {
        if (stack == null || stack.isEmpty()) return false;
        // an enchanted book of an enchantment the enchantment rules take out is left out of JEI and the tabs too (0.1.109)
        if ((kind == BanKind.JEI || kind == BanKind.CREATIVE) && net.camacraft.camafy.enchant.EnchantControl.hidesStack(stack)) return true;
        if (!enabled()) return false;
        BanList list = current;
        if (!list.has(kind)) return false;
        if (player != null) {
            if (BanBypass.applies(player)) return false; // staff who stepped past the bans for a while (0.1.114)
            if (list.exemptOps && player.hasPermissions(2)) return false;
            if (list.exemptCreative && player.isCreative()) return false;
            // the groups a permission lets this player past (0.1.141): one map lookup, 0 while nobody has such a permission
            long bypassed = BanGroupBypass.mask(player, list);
            if (bypassed != 0L) return list.isBanned(stack, kind, bypassed);
        }
        return list.isBanned(stack, kind);
    }

    /** The entry behind a ban on this stack (for its reason), or null. */
    public static @Nullable BanEntry entryFor(ItemStack stack, BanKind kind) {
        return current.firstMatching(stack, kind);
    }

    public static void init(IEventBus forge) {
        CamafyCommands.add("itemban", "item bans: add <item|#tag> [kinds] [reason], add hand|mod|pattern, remove, list, kinds, reload, export, import, sweep; menu, take <item> [count], bypass [on|off] for staff who need a banned item");
        forge.addListener((AddReloadListenerEvent e) -> e.addListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resources, ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void nothing, ResourceManager resources, ProfilerFiller profiler) {
                reloadFromDataPackReload(); // the file re-read on /reload and at a world's data-pack load
            }
        }));
        forge.addListener((ServerAboutToStartEvent e) -> ensureLoaded());
        forge.addListener((ServerStoppedEvent e) -> {
            synchronized (ItemBans.class) {
                fileLoaded = false;
                pending = false;
            }
            BanBypass.clear();
            BanGroupBypass.clear();
            BanMenu.forget(null);
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END) return;
            MinecraftServer server = e.getServer();
            if (pending && server.getTickCount() - pendingSince >= COALESCE_TICKS) flush(server);
            if (++ticks % 20 == 0) watchFile(server);
            // the groups a permission lets each player past, read again now and then (0.1.141)
            if (ticks % BanGroupBypass.REFRESH_TICKS == 7 && enabled() && !current.isEmpty()) BanGroupBypass.refresh(server);
        });
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p)) return;
            BanGroupBypass.refresh(p, false); // the list they get says which groups they bypass (0.1.141)
            BanSync.send(p);
            // the bypass lasts the server's run: a staff member who logs back in with it on is reminded (0.1.114)
            if (BanBypass.applies(p)) p.sendSystemMessage(ItemBanCommand.message("bypass.still").withStyle(net.minecraft.ChatFormatting.YELLOW));
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                BanMenu.forget(p.getUUID());
                BanGroupBypass.forget(p.getUUID());
            }
        });
        forge.addListener((TagsUpdatedEvent e) -> changed(current));
        BanSync.init();
        BanEnforcement.init(forge);
        ItemBanCommand.init(forge);
    }

    /** Puts a list in force on this side and drops every cache keyed by the list. */
    private static synchronized void changed(BanList list) {
        current = list;
        revision++;
        list.clearCache();
        BanRecipes.invalidate();
    }

    /** Reads the file once per server run. */
    static synchronized void ensureLoaded() {
        if (!fileLoaded) loadFile();
    }

    /**
     * Reads the file: an OK file is the list, a missing one an empty list, a broken one is logged and the list in use
     * kept. Always marks the file as seen.
     */
    static synchronized BanFile.Read loadFile() {
        Path file = BanFile.path();
        BanFile.Read read = BanFile.read(file);
        switch (read.status()) {
            case OK -> {
                changed(read.list());
                BanGroupBypass.registerNodes(read.list()); // each group's bypass node, known before a starting server collects them (0.1.141)
                lastFileError = "";
                Camafy.LOGGER.info("[Camafy] item bans: {} from {}", current, file.getFileName());
            }
            case MISSING -> {
                changed(BanList.EMPTY);
                lastFileError = "";
            }
            case BROKEN -> lastFileError = read.error();
        }
        seenModified = BanFile.lastModified(file);
        fileLoaded = true;
        return read;
    }

    /** Re-reads the file (on {@code /reload}) and, with a server up, puts the list in force everywhere. */
    static void reloadFromDataPackReload() {
        BanFile.Read read = loadFile();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && read.status() != BanFile.Status.BROKEN) server.execute(() -> flush(server));
    }

    private static void watchFile(MinecraftServer server) {
        FileTime now = BanFile.lastModified(BanFile.path());
        if (Objects.equals(now, seenModified)) return;
        BanFile.Read read = loadFile();
        if (read.status() == BanFile.Status.BROKEN) return;
        Camafy.LOGGER.info("[Camafy] item bans: the file changed on disk, {} in force", current);
        apply(server, current, false);
    }

    /** What putting a list in force did at once: how many recipes the lookups now leave out; whether the rest waits. */
    public record Outcome(int recipesRemoved, boolean deferred) {
    }

    /** What a batch's flush did: banned items taken off the ground and out of inventories. */
    public record Flushed(int groundRemoved, int swept) {
    }

    /**
     * Puts {@code list} in force on the server now (its rules and recipe lookups), writes the file when {@code write},
     * and schedules the rest for the batch that closes {@link #COALESCE_TICKS} after the last change: the clients'
     * copies, the ground, the inventories.
     */
    public static synchronized Outcome apply(MinecraftServer server, BanList list, boolean write) {
        changed(list);
        if (write) {
            BanFile.write(BanFile.path(), list);
            seenModified = BanFile.lastModified(BanFile.path());
            lastFileError = "";
        }
        fileLoaded = true;
        pending = true;
        pendingSince = server.getTickCount();
        return new Outcome(BanRecipes.bannedCount(server.getRecipeManager()), true);
    }

    /** Everything {@link #apply} deferred, now: the clients' copies (one packet), the ground, every inventory. */
    public static synchronized Flushed flush(MinecraftServer server) {
        pending = false;
        BanGroupBypass.registerNodes(current);
        // the groups of the new list, read before it is sent so each client hears its own (0.1.141)
        if (server.getPlayerList() != null) for (ServerPlayer p : server.getPlayerList().getPlayers()) BanGroupBypass.refresh(p, false);
        BanSync.sendAll(server);
        int ground = BanEnforcement.clearGround(server);
        int swept = BanEnforcement.sweepAll(server);
        return new Flushed(ground, swept);
    }

    /** {@link #apply} and {@link #flush} in one (tests, and the file watch). */
    public static Flushed applyNow(MinecraftServer server, BanList list, boolean write) {
        apply(server, list, write);
        return flush(server);
    }

    /** Whether a batch is waiting for its flush. */
    public static boolean pending() {
        return pending;
    }

    /** Adds (or replaces) an entry, writes the file and puts the list in force. */
    public static Outcome ban(MinecraftServer server, BanEntry entry) {
        return apply(server, current.with(entry), true);
    }

    /** Removes every entry whose item or spec reads {@code spec}; how many went. */
    public static int unban(MinecraftServer server, String spec) {
        BanList before = current;
        BanList after = before.without(spec);
        int removed = before.size() - after.size();
        if (removed > 0) apply(server, after, true);
        return removed;
    }

    /** Re-reads the file by command; the list is put in force unless the file is broken. */
    public static BanFile.Read reload(MinecraftServer server) {
        BanFile.Read read = loadFile();
        if (read.status() != BanFile.Status.BROKEN) apply(server, current, false);
        return read;
    }

    /** Sweeps every online player's inventory and the ground now. */
    public static int sweep(MinecraftServer server) {
        return BanEnforcement.sweepAll(server) + BanEnforcement.clearGround(server);
    }

    /** The copy a server sent this client (a single-player client already holds its own server's list). */
    public static void setClientList(BanList list) {
        changed(list);
    }
}
