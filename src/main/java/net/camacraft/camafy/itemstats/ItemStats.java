package net.camacraft.camafy.itemstats;

import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.itemstats.ItemStatRules.Resolved;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.servers.ServerNetwork;
import net.camacraft.camafy.storage.Storage;
import net.camacraft.camafy.util.io.JsonStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Item stats changed while the server runs (0.1.134, patch {@code item_stats}): staff set or multiply a tool's, weapon's
 * or armour piece's attack damage, attack speed, attack knockback, armour, toughness, knockback resistance, durability,
 * mining speed, mining level or enchantability, per item id, tag or id pattern ({@link ItemStatRules}), with
 * {@code /itemstats} ({@link ItemStatsCommand}) or by editing {@code config/camafy-itemstats.json}. Nothing about the
 * items themselves is replaced: the rules are asked where the game asks an item for those values
 * ({@link ItemStatHooks}), so they hold for every mod's items that answer through the game's own calls.
 *
 * <p><b>Live.</b> A change is in force on the server at once: the rules are swapped, every living entity's hands and
 * armour are given their attribute modifiers again (the game only does that when the stack changes), the file is
 * written (a temporary file moved over it) and every client is sent the rules on {@code camafy:itemstats}, so tooltips
 * and what the client predicts (mining speed, the right tool) agree; a player who logs in gets them too. The file is
 * read as the server starts, on {@code /itemstats reload} and when its time of change moves (looked at once a second).
 *
 * <p><b>The network.</b> One file per server by default. With {@code "network": true} in the file
 * ({@code /itemstats network on}) the rules are also kept in the shared storage ({@code camafy.itemstats}, record
 * {@code rules}): a change made on one such server is written there and the others are told at once (a
 * {@code camafy:itemstats} notice through CamaCraft Networking), and a server that starts takes the stored rules.
 *
 * <p>Off (the patch's default), nothing here is registered and the mixins are left out.
 */
public final class ItemStats {
    public static final String PATCH = "item_stats";
    public static final String FILE = "camafy-itemstats.json";
    public static final String NAMESPACE = "camafy.itemstats";
    public static final String RECORD = "rules";
    public static final String TOPIC = "camafy:itemstats";

    private static volatile ItemStatRules current = ItemStatRules.EMPTY;
    private static volatile int revision;
    private static boolean registered;
    private static boolean fileLoaded;
    @Nullable
    private static FileTime seenModified;
    private static volatile List<String> problems = List.of();
    private static int ticks;

    private ItemStats() {}

    /** The rules in force on this side: the server's own, or the copy the server sent this client. */
    public static ItemStatRules rules() {
        return current;
    }

    /** Counts up whenever the rules in force change. */
    public static int revision() {
        return revision;
    }

    public static boolean enabled() {
        return Patches.isOn(PATCH);
    }

    /** What the last read of the file (or of the stored rules) could not use. */
    public static List<String> problems() {
        return problems;
    }

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Called once from Camafy's mod constructor; registers nothing while the patch is off. */
    public static synchronized void init(IEventBus forge) {
        if (registered || !enabled()) return;
        registered = true;
        CamafyCommands.add("itemstats", "item stats changed live: set|multiply <item|#tag|pattern|hand> <stat> <value>, reset, info, list, reload, network on|off");
        Storage.namespace(NAMESPACE);
        ItemStatsSync.init();
        forge.addListener(EventPriority.HIGH, (ItemAttributeModifierEvent e) -> ItemStatHooks.onAttributes(e));
        forge.addListener(EventPriority.HIGH, (net.minecraftforge.event.entity.player.PlayerEvent.BreakSpeed e) -> ItemStatHooks.onBreakSpeed(e));
        forge.addListener((net.minecraftforge.event.entity.player.PlayerEvent.HarvestCheck e) -> ItemStatHooks.onHarvestCheck(e));
        forge.addListener((ServerAboutToStartEvent e) -> {
            synchronized (ItemStats.class) {
                if (!fileLoaded) loadFile(null);
            }
        });
        forge.addListener((ServerStartedEvent e) -> {
            if (current.network) pullShared(e.getServer(), false);
        });
        forge.addListener((ServerStoppedEvent e) -> {
            synchronized (ItemStats.class) {
                fileLoaded = false;
                seenModified = null;
            }
            put(ItemStatRules.EMPTY);
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && ++ticks % 20 == 0) watchFile(e.getServer());
        });
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) ItemStatsSync.send(p);
        });
        forge.addListener((TagsUpdatedEvent e) -> current.clearCache()); // a #tag rule follows the tags in force (both sides)
        ServerNetwork.onNotice(TOPIC, (from, body) -> {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) server.execute(() -> {
                if (current.network) pullShared(server, true);
            });
        });
        ItemStatsCommand.init(forge);
    }

    private static void put(ItemStatRules next) {
        current = next;
        revision++;
    }

    // ------------------------------------------------------------------ changing (server thread)

    /**
     * Puts {@code next} in force on the server: the entities' modifiers, the players' worn-out items, the file
     * ({@code save}), the clients, and with {@code share} and the rules' {@code network} the shared storage.
     */
    public static void apply(@Nullable MinecraftServer server, ItemStatRules next, boolean save, boolean share) {
        ItemStatRules old = current;
        swap(server, old, next);
        if (save) writeFile(next);
        if (server != null) {
            sweepWornOut(server, old, next);
            ItemStatsSync.sendAll(server);
            if (share && next.network) pushShared(next);
        }
    }

    /**
     * Swaps the rules with every living entity's equipment modifiers taken off before and put back after: the game
     * gives an entity its hands' and armour's modifiers only when the stack changes, so without this a held sword
     * would keep its old damage until it is put away.
     */
    private static void swap(@Nullable MinecraftServer server, ItemStatRules old, ItemStatRules next) {
        List<Runnable> after = new ArrayList<>();
        if (server != null && (old.hasAttributes() || next.hasAttributes())) {
            for (ServerLevel level : server.getAllLevels()) {
                for (Entity entity : level.getAllEntities()) {
                    if (!(entity instanceof LivingEntity living)) continue;
                    for (EquipmentSlot slot : EquipmentSlot.values()) {
                        ItemStack stack = living.getItemBySlot(slot);
                        if (stack.isEmpty()) continue;
                        Item item = stack.getItem();
                        if (!old.resolve(item).anyAttribute() && !next.resolve(item).anyAttribute()) continue;
                        living.getAttributes().removeAttributeModifiers(stack.getAttributeModifiers(slot));
                        after.add(() -> living.getAttributes().addTransientAttributeModifiers(stack.getAttributeModifiers(slot)));
                    }
                }
            }
        }
        put(next);
        for (Runnable r : after) r.run();
    }

    /**
     * An item whose durability rule is gone (or lowered) may be worn beyond what it now has; while a rule is in force
     * the wear is read under it ({@link ItemStatHooks#damageValue}), but without one the item would break at its next
     * use. The online players' items (inventory, ender chest) of such kinds are set to one use left.
     */
    private static void sweepWornOut(MinecraftServer server, ItemStatRules old, ItemStatRules next) {
        if (!old.has(ItemStat.DURABILITY)) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            holdWear(player.getInventory(), old, next);
            holdWear(player.getEnderChestInventory(), old, next);
        }
    }

    private static void holdWear(Container container, ItemStatRules old, ItemStatRules next) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty() || !stack.isDamageableItem()) continue;
            Item item = stack.getItem();
            if (old.resolve(item).get(ItemStat.DURABILITY) == null || next.resolve(item).get(ItemStat.DURABILITY) != null) continue;
            int max = stack.getMaxDamage();
            if (max > 0 && stack.getDamageValue() >= max) stack.setDamageValue(max - 1);
        }
    }

    // ------------------------------------------------------------------ the file

    /** Reads the file and puts its rules in force (with a server: everywhere). A missing file is no rules; a broken one keeps what is in force. */
    public static synchronized boolean loadFile(@Nullable MinecraftServer server) {
        Path file = path();
        fileLoaded = true;
        seenModified = lastModified(file);
        if (!Files.exists(file)) {
            problems = List.of();
            if (!current.isEmpty()) apply(server, ItemStatRules.EMPTY, false, false);
            return true;
        }
        try {
            List<String> found = new ArrayList<>();
            ItemStatRules read = ItemStatRules.fromJsonText(Files.readString(file, StandardCharsets.UTF_8), found);
            problems = List.copyOf(found);
            for (String p : found) Camafy.LOGGER.warn("[Camafy] item stats: {}: {}", FILE, p);
            apply(server, read, false, false);
            Camafy.LOGGER.info("[Camafy] item stats: {} from {}", read, FILE);
            return true;
        } catch (IOException | RuntimeException e) {
            problems = List.of(FILE + " can't be read (" + e + "); the rules in force are kept");
            Camafy.LOGGER.warn("[Camafy] item stats: {} can't be read, the rules in force are kept: {}", FILE, e.toString());
            return false;
        }
    }

    private static synchronized void writeFile(ItemStatRules rules) {
        Path file = path();
        if (JsonStore.standard().write(file, rules.toJson())) seenModified = lastModified(file);
    }

    private static void watchFile(MinecraftServer server) {
        FileTime now = lastModified(path());
        synchronized (ItemStats.class) {
            if (!fileLoaded || Objects.equals(now, seenModified)) return;
        }
        ItemStatRules before = current;
        if (loadFile(server)) {
            Camafy.LOGGER.info("[Camafy] item stats: the file changed on disk, {} in force", current);
            if (current.network && !current.toJsonText().equals(before.toJsonText())) pushShared(current);
        }
    }

    @Nullable
    private static FileTime lastModified(Path file) {
        try {
            return Files.exists(file) ? Files.getLastModifiedTime(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ the network's rules

    private static void pushShared(ItemStatRules rules) {
        if (!Storage.enabled()) return;
        JsonObject value = rules.toJson();
        Storage.put(NAMESPACE, RECORD, value, Storage.ANY_VERSION).thenAccept(result -> {
            if (!result.ok()) {
                Camafy.LOGGER.warn("[Camafy] item stats: the rules couldn't be written to the shared storage: {}", result.message());
                return;
            }
            if (ServerNetwork.connected()) ServerNetwork.notice(TOPIC, new JsonObject());
        });
    }

    /** Takes the stored rules when they differ from this server's; with none stored yet, stores this server's ({@code told}: another server said they changed). */
    private static void pullShared(MinecraftServer server, boolean told) {
        if (!Storage.enabled()) return;
        Storage.get(NAMESPACE, RECORD).thenAccept(result -> server.execute(() -> {
            if (!result.ok() || !current.network) return;
            if (result.record() == null || !result.record().exists()) {
                if (!told && !current.isEmpty()) pushShared(current);
                return;
            }
            List<String> found = new ArrayList<>();
            ItemStatRules stored;
            try {
                stored = ItemStatRules.fromJson(result.record().value(), found).withNetwork(true);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] item stats: the stored rules can't be read: {}", e.toString());
                return;
            }
            if (stored.toJsonText().equals(current.toJsonText())) return;
            problems = List.copyOf(found);
            apply(server, stored, true, false);
            Camafy.LOGGER.info("[Camafy] item stats: {} taken from the network's shared storage", stored);
        }));
    }

    /** Turns sharing with the network on or off for this server (kept in its file). On: the stored rules are taken, or this server's stored when there are none. */
    public static void setNetwork(MinecraftServer server, boolean on) {
        apply(server, current.withNetwork(on), true, false);
        if (on) pullShared(server, false);
    }

    // ------------------------------------------------------------------ the client's copy

    /** The rules a server sent (client thread; never in single player, where the client shares the server's own). */
    public static void setClientRules(ItemStatRules rules) {
        put(rules);
    }

    /** What the rules come to for an item (for {@code /itemstats info} and tests). */
    public static Resolved resolved(Item item) {
        return current.resolve(item);
    }
}
